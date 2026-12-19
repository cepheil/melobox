package main

import (
	"bytes"
	"context"
	"encoding/base64"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	qrcode "github.com/skip2/go-qrcode"
	"github.com/wailsapp/wails/v2/pkg/runtime"

	"melobox.app/desktop/internal/collection"
	"melobox.app/desktop/internal/library"
	"melobox.app/desktop/internal/playlists"
	"melobox.app/desktop/internal/s3"
	"melobox.app/desktop/internal/settings"
	"melobox.app/desktop/internal/upload"
	"melobox.app/desktop/internal/yadisk"
)

// App holds the methods the window calls (bound by Wails, see frontend/wailsjs).
type App struct {
	ctx context.Context

	mu       sync.Mutex
	cols     settings.Storages  // the collection's storages (with keys that can write)
	clients  map[string]Storage // one client per storage
	upTo     string             // the storage of the last comparison and of the upload
	plan     *library.Plan
	session  *upload.Session
	cancel   context.CancelFunc
	running  bool
	stopped  bool
	last     upload.Progress
	only     []string // keys of an unfinished selection upload (Journal.Only)…
	onlyRoot string   // …of this folder

	base          *collection.Collection // files only, as built
	coll          *collection.Collection // base + playlists: what the window shows
	pls           []playlists.Playlist
	choices       []collection.Choice // answers about songs the matching wasn't sure of
	plsRead       bool                // pls came from collection.json: an import may replace part of them
	pending       *playlists.Parsed   // the last import preview: what AddImport adds
	pendingSource string              // its playlists' source: "m3u", "csv", "text", "plugin:<id>"

	scanCancel context.CancelFunc // a comparison reading the cloud's list
	checked    []string           // the other storages the last comparison read
	failed     []StoreError       // …and the ones it couldn't

	plog    []PluginLog        // the plugins' log (developer mode shows it)
	pcancel context.CancelFunc // a plugin run in progress

	ycode    *yadisk.Code // Yandex sign-in in progress
	ycancel  context.CancelFunc
	gcancel  context.CancelFunc      // Google or Microsoft sign-in in progress
	phoneYd  map[string]yadisk.Token // read-only Yandex tokens for the phone's QR, by storage
	building bool
}

func NewApp() *App { return &App{clients: map[string]Storage{}, phoneYd: map[string]yadisk.Token{}} }

type Dropped struct {
	Path string `json:"path"`
	Dir  bool   `json:"dir"`
}

func (a *App) startup(ctx context.Context) {
	a.ctx = ctx
	cols, err := settings.LoadStorages()
	if err != nil {
		cols = settings.Storages{CollectionID: settings.NewID()}
	}
	a.cols = cols
	go a.renewYandex()
	// Something dropped on the window: the window decides (a music folder to upload, a
	// playlist export on the playlist screen).
	runtime.OnFileDrop(ctx, func(_, _ int, paths []string) {
		if len(paths) == 0 {
			return
		}
		st, err := os.Stat(paths[0])
		runtime.EventsEmit(ctx, "drop", Dropped{Path: paths[0], Dir: err == nil && st.IsDir()})
	})
}

// Invite is what the window shows: the string itself and the QR as a data: URL.
type Invite struct {
	Text string `json:"text"`
	QR   string `json:"qr"`
}

// qrInvite draws the QR. Long ones (several storages, Microsoft's 1–2 KB token) use the lowest
// error correction, so the code stays readable from a screen.
func qrInvite(text string) (Invite, error) {
	level := qrcode.Medium
	if len(text) > 900 {
		level = qrcode.Low
	}
	png, err := qrcode.Encode(text, level, 760)
	if err != nil {
		return Invite{}, err
	}
	return Invite{Text: text, QR: "data:image/png;base64," + base64.StdEncoding.EncodeToString(png)}, nil
}

// ---------- Upload ----------

func journalPath() string {
	p, _ := settings.Path("upload.json")
	return p
}

// Left is an upload left unfinished last time: the folder and the storage it went to.
type Left struct {
	Root  string `json:"root"`
	Store string `json:"store"`
}

// Unfinished returns the upload left unfinished last time (Root "" when none).
func (a *App) Unfinished() Left {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.running || a.session != nil {
		return Left{}
	}
	if j, ok := upload.ReadJournal(journalPath()); ok {
		store := j.Store
		if store == "" || a.cols.Find(store) == nil { // before several storages: the main one
			if m := a.cols.MainStorage(); m != nil {
				store = m.ID
			}
		}
		a.only, a.onlyRoot = j.Only, j.Root
		return Left{Root: j.Root, Store: store}
	}
	return Left{}
}

// DiscardUnfinished forgets last time's upload (aborting its parts in the bucket).
func (a *App) DiscardUnfinished() {
	a.mu.Lock()
	a.only, a.onlyRoot = nil, ""
	a.mu.Unlock()
	j, ok := upload.ReadJournal(journalPath())
	if !ok {
		return
	}
	if c, err := a.client(j.Store); err == nil {
		a.newSession(c, j.Store, j.Root, nil).Abandon(a.ctx)
	} else if m, store, err := a.mainClient(); err == nil && j.Store == "" {
		a.newSession(m, store, j.Root, nil).Abandon(a.ctx)
	} else {
		_ = os.Remove(journalPath())
	}
}

// ChooseFolder opens the Windows folder picker; "" if cancelled.
func (a *App) ChooseFolder() (string, error) {
	return runtime.OpenDirectoryDialog(a.ctx, runtime.OpenDialogOptions{})
}

// PlanView is the comparison as the window shows it.
type PlanView struct {
	Root     string         `json:"root"`
	Example  string         `json:"example"` // key of the first file: "Music/Artist/Album/01.flac"
	Items    []library.Item `json:"items"`
	New      int            `json:"new"`
	Changed  int            `json:"changed"`
	InCloud  int            `json:"inCloud"`
	Others   int            `json:"others"`      // already in another storage, not uploaded
	OthersB  int64          `json:"othersBytes"` // …their size
	Copy     bool           `json:"copy"`        // the user uploads those here too
	Checked  []string       `json:"checked"`     // the other storages compared (ids)
	Failed   []StoreError   `json:"failed"`      // the other storages that couldn't be read
	AllBytes int64          `json:"allBytes"`
	UpBytes  int64          `json:"upBytes"`
	UpFiles  int            `json:"upFiles"`
}

// StoreError is a storage that couldn't be read while comparing.
type StoreError struct {
	ID    string `json:"id"`
	Error string `json:"error"`
}

// Scan compares folder with the storage it is to go to and with the collection's other storages
// (read at the same time): a file already in another one isn't uploaded a second time by default.
func (a *App) Scan(folder, store string) (PlanView, error) {
	a.mu.Lock()
	busy := a.running
	a.mu.Unlock()
	if busy {
		return PlanView{}, errors.New("an upload is running")
	}
	// The folder first: an empty one (or one without music) needs no cloud listing.
	local, err := library.Scan(folder, nil)
	if err != nil {
		return PlanView{}, err
	}
	if len(local.Items) == 0 {
		return PlanView{}, errors.New("no music")
	}
	c, err := a.client(store)
	if err != nil {
		return PlanView{}, err
	}
	a.mu.Lock()
	var others []string
	for _, st := range a.cols.List {
		if st.ID != store {
			others = append(others, st.ID)
		}
	}
	a.mu.Unlock()
	ctx, cancel := context.WithCancel(a.ctx)
	a.mu.Lock()
	if a.scanCancel != nil {
		a.scanCancel()
	}
	a.scanCancel = cancel
	a.mu.Unlock()
	defer cancel()
	type listing struct {
		objs []s3.Object
		err  error
	}
	lists := make([]listing, len(others))
	var wg sync.WaitGroup
	for i, id := range others {
		wg.Add(1)
		go func() {
			defer wg.Done()
			oc, err := a.client(id)
			if err == nil {
				lists[i].objs, err = oc.List(ctx)
			}
			lists[i].err = err
		}()
	}
	objs, err := c.List(ctx)
	wg.Wait()
	if ctx.Err() != nil {
		return PlanView{}, errors.New("cancelled")
	}
	if err != nil {
		return PlanView{}, err
	}
	plan, err := library.Scan(folder, objs)
	if err != nil {
		return PlanView{}, err
	}
	checked, failed := []string{}, []StoreError{}
	for i, id := range others {
		if lists[i].err != nil {
			failed = append(failed, StoreError{ID: id, Error: lists[i].err.Error()})
			continue
		}
		plan.MarkOthers(id, lists[i].objs)
		checked = append(checked, id)
	}
	a.mu.Lock()
	a.plan, a.session, a.upTo = &plan, nil, store
	a.checked, a.failed = checked, failed
	a.mu.Unlock()
	return a.planView(plan, false), nil
}

// CopyOthers uploads the files already in another storage here too (copy) or leaves them (the
// default), for the last comparison.
func (a *App) CopyOthers(copy bool) (PlanView, error) {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.plan == nil || a.running {
		return PlanView{}, errors.New("no folder")
	}
	a.plan.CopyOthers(copy)
	a.session = nil
	return a.planViewLocked(*a.plan, copy), nil
}

func (a *App) planView(plan library.Plan, copy bool) PlanView {
	a.mu.Lock()
	defer a.mu.Unlock()
	return a.planViewLocked(plan, copy)
}

// planViewLocked counts a plan for the window (a.mu held).
func (a *App) planViewLocked(plan library.Plan, copy bool) PlanView {
	v := PlanView{Root: plan.Root, Items: plan.Items, Copy: copy, Checked: a.checked, Failed: a.failed}
	if len(plan.Items) > 0 {
		v.Example = plan.Items[0].Key
	}
	for _, it := range plan.Items {
		v.AllBytes += it.Size
		if len(it.Others) > 0 && it.Status != library.InCloud && it.Status != library.Changed {
			v.Others++
			v.OthersB += it.Size
		}
		switch it.Status {
		case library.New:
			v.New++
		case library.Changed:
			v.Changed++
		case library.InCloud:
			v.InCloud++
		}
		if it.Status == library.New || it.Status == library.Changed {
			v.UpBytes += it.Size
			v.UpFiles++
		}
	}
	return v
}

// CancelScan stops a comparison that is reading the cloud's file list.
func (a *App) CancelScan() {
	a.mu.Lock()
	if a.scanCancel != nil {
		a.scanCancel()
		a.scanCancel = nil
	}
	a.mu.Unlock()
}

// Start uploads the new and changed files of the last comparison.
func (a *App) Start() error {
	a.mu.Lock()
	store := a.upTo
	a.mu.Unlock()
	c, err := a.client(store)
	if err != nil {
		return err
	}
	a.mu.Lock()
	if a.running {
		a.mu.Unlock()
		return nil
	}
	if a.session == nil {
		if a.plan == nil {
			a.mu.Unlock()
			return errors.New("no folder")
		}
		var only []string
		if a.onlyRoot == a.plan.Root {
			only = a.only
		}
		a.session = a.newSession(c, store, a.plan.Root, upload.Selected(a.plan.ToUpload(), only))
		a.session.SetOnly(only)
		a.only, a.onlyRoot = nil, ""
	}
	a.mu.Unlock()
	a.run()
	return nil
}

func (a *App) run() {
	ctx, cancel := context.WithCancel(a.ctx)
	a.mu.Lock()
	s := a.session
	a.cancel, a.running, a.stopped = cancel, true, false
	a.mu.Unlock()
	go func() {
		p := s.Run(ctx, a.emit)
		a.mu.Lock()
		a.running = false
		stopped := a.stopped
		a.mu.Unlock()
		if stopped {
			s.Abandon(context.Background())
			p.State = "stopped"
			a.mu.Lock()
			a.session = nil
			a.mu.Unlock()
			a.emit(p)
		}
	}()
}

func (a *App) emit(p upload.Progress) {
	a.mu.Lock()
	a.last = p
	a.mu.Unlock()
	runtime.EventsEmit(a.ctx, "progress", p)
}

// Progress is the last state (the window asks after a reload).
func (a *App) Progress() upload.Progress {
	a.mu.Lock()
	defer a.mu.Unlock()
	return a.last
}

// Pause keeps finished parts; Resume continues.
func (a *App) Pause() {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.cancel != nil {
		a.cancel()
	}
}

func (a *App) Resume() error {
	a.mu.Lock()
	ok := a.session != nil && !a.running
	a.mu.Unlock()
	if !ok {
		return errors.New("nothing to resume")
	}
	a.run()
	return nil
}

// Stop ends the upload; unfinished parts are dropped from the bucket.
func (a *App) Stop() {
	a.mu.Lock()
	running := a.running
	a.stopped = true
	if a.cancel != nil {
		a.cancel()
	}
	s := a.session
	if !running {
		a.session = nil
	}
	a.mu.Unlock()
	if !running && s != nil {
		s.Abandon(context.Background())
	}
}

// RetryFailed sends the failed files again.
func (a *App) RetryFailed() error {
	a.mu.Lock()
	s := a.session
	ok := s != nil && !a.running
	a.mu.Unlock()
	if !ok {
		return errors.New("nothing to retry")
	}
	s.RetryFailed()
	a.run()
	return nil
}

// ---------- Collection ----------

// Sources is what the collection is built from.
type Sources struct {
	MusicFolder string `json:"musicFolder"`
	Clouds      int    `json:"clouds"` // storages connected
}

func (a *App) Sources() Sources {
	a.mu.Lock()
	defer a.mu.Unlock()
	return Sources{MusicFolder: settings.LoadPrefs().MusicFolder, Clouds: len(a.cols.List)}
}

// ChooseMusicFolder asks for the music folder and remembers it; "" if cancelled.
func (a *App) ChooseMusicFolder() (string, error) {
	dir, err := runtime.OpenDirectoryDialog(a.ctx, runtime.OpenDialogOptions{DefaultDirectory: settings.LoadPrefs().MusicFolder})
	if err != nil || dir == "" {
		return "", err
	}
	p := settings.LoadPrefs()
	p.MusicFolder = dir
	if err := settings.SavePrefs(p); err != nil {
		return "", err
	}
	a.mu.Lock()
	a.coll, a.base = nil, nil
	a.mu.Unlock()
	return dir, nil
}

// BuildProgress goes to the window as the "collection" event.
type BuildProgress struct {
	Phase string `json:"phase"` // list, tags
	Done  int    `json:"done"`
	Total int    `json:"total"`
}

// BuildCollection lists the music folder and the bucket and reads the tags it doesn't know yet.
func (a *App) BuildCollection() (collection.Collection, error) {
	a.mu.Lock()
	if a.building {
		a.mu.Unlock()
		return collection.Collection{}, errors.New("already building")
	}
	a.building = true
	a.mu.Unlock()
	defer func() {
		a.mu.Lock()
		a.building = false
		a.mu.Unlock()
	}()
	emit := func(p BuildProgress) { runtime.EventsEmit(a.ctx, "collection", p) }
	emit(BuildProgress{Phase: "list"})

	root := settings.LoadPrefs().MusicFolder
	var pc []collection.PCFile
	if root != "" {
		var err error
		if pc, err = collection.ListPC(root); err != nil {
			return collection.Collection{}, err
		}
	}
	reader := collection.Files{Storages: map[string]collection.Ranged{}}
	var clouds []collection.Cloud
	for _, st := range a.ordered() {
		c, err := a.client(st.ID)
		if err != nil {
			return collection.Collection{}, storageError(st, err)
		}
		objs, err := c.List(a.ctx)
		if err != nil {
			return collection.Collection{}, storageError(st, err)
		}
		reader.Storages[st.ID] = c
		clouds = append(clouds, collection.Cloud{Store: st.ID, Objects: objs})
	}
	if root == "" && len(clouds) == 0 {
		return collection.Collection{}, errors.New("no sources")
	}
	cachePath, _ := settings.Path("tags-cache.json")
	cache := collection.LoadCache(cachePath)
	coll, err := collection.Build(a.ctx, root, pc, clouds, reader, cache, func(done, total int) {
		emit(BuildProgress{Phase: "tags", Done: done, Total: total})
	})
	_ = cache.Save() // what was read is kept even if the build was interrupted
	if err != nil {
		return collection.Collection{}, err
	}
	doc := a.loadPlaylists()
	a.mu.Lock()
	a.base, a.pls, a.choices, a.plsRead = &coll, doc.Playlists, doc.Choices, true
	a.mu.Unlock()
	return a.applyPlaylists(), nil
}

// storageError names the storage in an error: "B2: Access Denied".
func storageError(st settings.Storage, err error) error {
	name := st.Name
	if name == "" {
		name = st.Bucket
	}
	return errors.New(name + ": " + err.Error())
}

// UploadTracks uploads the chosen computer-only tracks (and their folder covers that aren't in
// the storage yet) to the storage store, keeping the folder structure. The window then shows
// the Upload screen.
func (a *App) UploadTracks(ids []string, store string) (PlanView, error) {
	c, err := a.client(store)
	if err != nil {
		return PlanView{}, err
	}
	a.mu.Lock()
	coll, busy := a.coll, a.running
	a.mu.Unlock()
	if busy {
		return PlanView{}, errors.New("an upload is running")
	}
	if coll == nil {
		return PlanView{}, errors.New("no collection")
	}
	want := make(map[string]bool, len(ids))
	for _, id := range ids {
		want[id] = true
	}
	prefix := library.PrefixOf(coll.Root)
	seen := map[string]bool{}
	var items []library.Item
	add := func(path, key string, size int64) {
		if seen[key] || coll.CloudKeys[store][key] {
			return
		}
		seen[key] = true
		items = append(items, library.Item{Path: path, Key: key, Size: size, Status: library.New, ContentType: library.TypeOf(filepath.Base(path))})
	}
	dirs := map[string]bool{}
	for _, t := range coll.Tracks {
		if !want[t.ID] || t.PC == nil || t.Cloud != nil {
			continue
		}
		add(t.PC.Path, t.PC.Key, t.PC.Size)
		dirs[filepath.Dir(t.PC.Path)] = true
	}
	for dir := range dirs {
		entries, _ := os.ReadDir(dir)
		for _, e := range entries {
			if e.IsDir() || !strings.HasPrefix(library.TypeOf(e.Name()), "image/") {
				continue
			}
			p := filepath.Join(dir, e.Name())
			if info, err := e.Info(); err == nil && info.Size() > 0 {
				if key, err := library.KeyOf(coll.Root, prefix, p); err == nil {
					add(p, key, info.Size())
				}
			}
		}
	}
	if len(items) == 0 {
		return PlanView{}, errors.New("nothing to upload")
	}
	plan := library.Plan{Root: coll.Root, Prefix: prefix, Items: items}
	keys := make([]string, len(items))
	v := PlanView{Root: plan.Root, Items: items, Example: items[0].Key}
	for i, it := range items {
		keys[i] = it.Key
		v.New++
		v.AllBytes += it.Size
		v.UpBytes += it.Size
		v.UpFiles++
	}
	a.mu.Lock()
	a.plan, a.upTo = &plan, store
	a.session = a.newSession(c, store, plan.Root, items)
	a.session.SetOnly(keys)
	a.mu.Unlock()
	a.run()
	return v, nil
}

// ForgetCollection makes the next visit rebuild it (after an upload; the tag cache keeps it fast).
func (a *App) ForgetCollection() {
	a.mu.Lock()
	a.coll, a.base = nil, nil
	a.mu.Unlock()
}

// ---------- Playlists on top of the collection ----------

func localPlaylists() string {
	p, _ := settings.Path("collection.json")
	return p
}

// loadPlaylists reads collection.json from the main storage (another computer may have changed
// it), or the copy on this computer when no storage is connected or it has none yet.
func (a *App) loadPlaylists() playlists.Doc {
	if c, _, err := a.mainClient(); err == nil {
		b, err := c.Get(a.ctx, playlists.CloudKey, 64<<20)
		if err == nil {
			if d, err := playlists.ParseDoc(b); err == nil {
				return d
			}
		} else if !s3.IsNotFound(err) {
			return playlists.LoadLocal(localPlaylists()) // offline: what this computer saw last
		}
	}
	return playlists.LoadLocal(localPlaylists())
}

// readPlaylists makes sure the saved playlists are known before they are changed.
func (a *App) readPlaylists() {
	a.mu.Lock()
	done := a.plsRead
	a.mu.Unlock()
	if !done {
		doc := a.loadPlaylists()
		a.mu.Lock()
		a.pls, a.choices, a.plsRead = doc.Playlists, doc.Choices, true
		a.mu.Unlock()
	}
}

// applyPlaylists puts the playlists on top of the built files and saves collection.json.
func (a *App) applyPlaylists() collection.Collection {
	a.mu.Lock()
	base, pls, choices := a.base, a.pls, a.choices
	a.mu.Unlock()
	var coll collection.Collection
	if base != nil {
		coll = *base
		coll.Tracks = append([]collection.Track(nil), base.Tracks...)
	}
	f := playlists.Apply(&coll, pls, choices, time.Now())
	coll.SaveError = a.savePlaylists(f)
	a.mu.Lock()
	if base != nil {
		a.coll = &coll
	}
	a.mu.Unlock()
	return coll
}

// savePlaylists keeps collection.json on this computer and in the main storage (only when
// something but the time changed). Returns the cloud error for the window, "" when saved.
func (a *App) savePlaylists(f playlists.File) string {
	if len(f.Playlists) == 0 && len(f.Choices) == 0 && len(playlists.LoadLocal(localPlaylists()).Playlists) == 0 {
		return "" // nothing was ever added: no file anywhere
	}
	_ = playlists.SaveLocal(localPlaylists(), f)
	c, _, err := a.mainClient()
	if err != nil {
		return ""
	}
	if old, err := c.Get(a.ctx, playlists.CloudKey, 64<<20); err == nil && playlists.SameContent(old, f) {
		return ""
	}
	b := playlists.Encode(f)
	if err := c.Put(a.ctx, playlists.CloudKey, bytes.NewReader(b), int64(len(b)), "application/json"); err != nil {
		return err.Error()
	}
	return ""
}

// ImportSpotify adds the playlists of a Spotify data export (the zip, its folder or a JSON file;
// "" opens a file dialog). They replace the earlier Spotify import.
func (a *App) ImportSpotify(path string) (collection.Collection, error) {
	if path == "" {
		var err error
		path, err = runtime.OpenFileDialog(a.ctx, runtime.OpenDialogOptions{
			Filters: []runtime.FileFilter{{DisplayName: "Spotify (*.zip, *.json)", Pattern: "*.zip;*.json"}},
		})
		if err != nil || path == "" {
			return collection.Collection{}, err
		}
	}
	fresh, err := playlists.ReadSpotify(path)
	if err != nil {
		return collection.Collection{}, err
	}
	a.readPlaylists()
	a.mu.Lock()
	playlists.KeepCreated(a.pls, fresh, time.Now())
	a.pls = playlists.Replace(a.pls, fresh, "spotify")
	a.mu.Unlock()
	return a.applyPlaylists(), nil
}

// CreatePlaylist makes a playlist of collection tracks (in the given order), e.g. an album, an
// artist, the whole collection or the ticked tracks.
func (a *App) CreatePlaylist(name string, ids []string) (collection.Collection, error) {
	name = strings.TrimSpace(name)
	if name == "" {
		return collection.Collection{}, errors.New("no name")
	}
	a.readPlaylists()
	a.mu.Lock()
	if a.base == nil {
		a.mu.Unlock()
		return collection.Collection{}, errors.New("no collection")
	}
	byID := make(map[string]collection.Track, len(a.base.Tracks))
	for _, t := range a.base.Tracks {
		byID[t.ID] = t
	}
	var tracks []collection.Track
	for _, id := range ids {
		if t, ok := byID[id]; ok {
			tracks = append(tracks, t)
		}
	}
	if len(tracks) == 0 {
		a.mu.Unlock()
		return collection.Collection{}, errors.New("no tracks")
	}
	a.pls = append(a.pls, playlists.FromTracks(name, tracks, time.Now()))
	a.mu.Unlock()
	return a.applyPlaylists(), nil
}

// RenamePlaylist renames a playlist made in Melobox (an imported one takes its name from the service).
func (a *App) RenamePlaylist(id, name string) (collection.Collection, error) {
	name = strings.TrimSpace(name)
	if name == "" {
		return collection.Collection{}, errors.New("no name")
	}
	a.readPlaylists()
	a.mu.Lock()
	for i := range a.pls {
		if a.pls[i].ID == id {
			a.pls[i].Name = name
		}
	}
	a.mu.Unlock()
	return a.applyPlaylists(), nil
}

// Exported is what the window reports after ExportM3U8.
type Exported struct {
	Path  string `json:"path"`
	Found int    `json:"found"` // songs written with a file
	Total int    `json:"total"`
}

// ExportM3U8 saves a playlist as an .m3u8 file for players on this computer ("" path: cancelled).
func (a *App) ExportM3U8(id string) (Exported, error) { return a.export(id, "m3u8") }

// ExportCSV saves a playlist as a table (spreadsheets, other services; Melobox reads it back).
func (a *App) ExportCSV(id string) (Exported, error) { return a.export(id, "csv") }

func (a *App) export(id, format string) (Exported, error) {
	a.mu.Lock()
	coll := a.coll
	a.mu.Unlock()
	if coll == nil {
		return Exported{}, errors.New("no collection")
	}
	byID := make(map[string]collection.Track, len(coll.Tracks))
	for _, t := range coll.Tracks {
		byID[t.ID] = t
	}
	for _, p := range coll.Playlists {
		if p.ID != id {
			continue
		}
		name := p.Name
		if p.Kind == "liked" {
			name = "Liked Songs"
		}
		path, err := runtime.SaveFileDialog(a.ctx, runtime.SaveDialogOptions{
			DefaultFilename:  safeName(name) + "." + format,
			DefaultDirectory: settings.LoadPrefs().MusicFolder,
			Filters:          []runtime.FileFilter{{DisplayName: strings.ToUpper(format), Pattern: "*." + format}},
		})
		if err != nil || path == "" {
			return Exported{}, err
		}
		if !strings.EqualFold(filepath.Ext(path), "."+format) {
			path += "." + format
		}
		tracks := make([]collection.Track, 0, len(p.Tracks))
		for _, tid := range p.Tracks {
			tracks = append(tracks, byID[tid])
		}
		var data []byte
		found := len(tracks)
		if format == "csv" {
			data = playlists.CSV(tracks)
		} else {
			var text string
			text, found = playlists.M3U8(name, tracks)
			data = []byte(text)
		}
		if err := os.WriteFile(path, data, 0o644); err != nil {
			return Exported{}, err
		}
		return Exported{Path: path, Found: found, Total: len(tracks)}, nil
	}
	return Exported{}, errors.New("no such playlist")
}

// safeName turns a playlist name into a file name Windows accepts.
func safeName(s string) string {
	s = strings.Map(func(r rune) rune {
		if strings.ContainsRune(`<>:"/\|?*`, r) || r < 32 {
			return '_'
		}
		return r
	}, s)
	s = strings.TrimRight(strings.TrimSpace(s), ". ")
	if s == "" {
		return "playlist"
	}
	return s
}

// Decide stores the user's answers about unsure songs (file "": "I don't have it") and applies
// them: the songs stop being unsure, and the answers travel with collection.json.
func (a *App) Decide(answers []collection.Choice) collection.Collection {
	a.readPlaylists()
	a.mu.Lock()
	for _, c := range answers {
		if c.Song != "" {
			a.choices = playlists.Choose(a.choices, c)
		}
	}
	a.mu.Unlock()
	return a.applyPlaylists()
}

// Undecide forgets an answer: the song is matched (and maybe asked about) again.
func (a *App) Undecide(song string) collection.Collection {
	a.readPlaylists()
	a.mu.Lock()
	a.choices = playlists.Unchoose(a.choices, song)
	a.mu.Unlock()
	return a.applyPlaylists()
}

// RemovePlaylist takes one playlist off the collection (and out of the cloud file).
func (a *App) RemovePlaylist(id string) collection.Collection {
	a.readPlaylists()
	a.mu.Lock()
	kept := a.pls[:0:0]
	for _, p := range a.pls {
		if p.ID != id {
			kept = append(kept, p)
		}
	}
	a.pls = kept
	a.mu.Unlock()
	return a.applyPlaylists()
}
