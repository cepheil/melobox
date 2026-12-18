package main

import (
	"context"
	"encoding/json"
	"errors"
	"math"
	"strings"
	"time"

	"melobox.app/desktop/internal/gdrive"
	"melobox.app/desktop/internal/invite"
	"melobox.app/desktop/internal/library"
	"melobox.app/desktop/internal/oauth"
	"melobox.app/desktop/internal/onedrive"
	"melobox.app/desktop/internal/playlists"
	"melobox.app/desktop/internal/s3"
	"melobox.app/desktop/internal/settings"
	"melobox.app/desktop/internal/upload"
	"melobox.app/desktop/internal/yadisk"
)

// Storage is what the program needs from a storage: an S3-compatible bucket (s3.Client) or a
// drive. All answer with s3.Object and *s3.Error.
type Storage interface {
	upload.Bucket
	List(ctx context.Context) ([]s3.Object, error)
	Get(ctx context.Context, key string, limit int64) ([]byte, error)
	GetRange(ctx context.Context, key string, start, end int64) ([]byte, error)
	Delete(ctx context.Context, key string) error
}

var (
	_ Storage = (*s3.Client)(nil)
	_ Storage = (*yadisk.Client)(nil)
	_ Storage = (*gdrive.Client)(nil)
	_ Storage = (*onedrive.Client)(nil)
)

// open makes the client for a storage (a.mu held). Google's and Microsoft's access tokens live
// an hour: the client renews them and the fresh one is kept in place of the old.
func (a *App) open(st settings.Storage) (Storage, error) {
	c := st.Cloud
	switch c.Kind {
	case settings.GoogleDrive, settings.OneDrive:
		var t oauth.Token
		if err := json.Unmarshal([]byte(c.SecretKey), &t); err != nil || t.Refresh == "" {
			return nil, errors.New("the sign-in is damaged: sign in again")
		}
		id := st.ID
		keep := func(t oauth.Token) { // the renewed token replaces the old one
			b, _ := json.Marshal(t)
			a.mu.Lock()
			x := a.cols.Find(id)
			if x == nil {
				a.mu.Unlock()
				return
			}
			x.SecretKey = string(b)
			cols := a.copyCols()
			a.mu.Unlock()
			_ = settings.SaveStorages(cols)
		}
		if c.Kind == settings.OneDrive {
			d := onedrive.New(onedrive.Melobox, t)
			d.OnToken = keep
			return d, nil
		}
		d := gdrive.New(gdrive.Melobox, t)
		d.OnToken = keep
		return d, nil
	case settings.YandexDisk:
		var t yadisk.Token
		if err := json.Unmarshal([]byte(c.SecretKey), &t); err != nil || t.Access == "" {
			return nil, errors.New("the Yandex sign-in is damaged: sign in again")
		}
		return yadisk.New(t.Access), nil
	}
	return s3.New(c.Endpoint, c.Bucket, c.AccessKey, c.SecretKey), nil
}

// newSession is an upload to the storage store. Drives take every file in one request.
func (a *App) newSession(c Storage, store, root string, items []library.Item) *upload.Session {
	s := upload.NewSessionTo(c, store, root, items, journalPath())
	switch c.(type) {
	case *yadisk.Client, *gdrive.Client, *onedrive.Client: // they send each file their own way
		s.Threshold = math.MaxInt64
	}
	return s
}

// copyCols is a copy of the storages to save without holding a.mu (a.mu held).
func (a *App) copyCols() settings.Storages {
	c := a.cols
	c.List = append([]settings.Storage(nil), a.cols.List...)
	return c
}

// client returns the storage's client; one per storage (Drive keeps its file index).
func (a *App) client(id string) (Storage, error) {
	a.mu.Lock()
	defer a.mu.Unlock()
	st := a.cols.Find(id)
	if st == nil {
		return nil, errors.New("no such storage")
	}
	if c := a.clients[id]; c != nil {
		return c, nil
	}
	c, err := a.open(*st)
	if err != nil {
		return nil, err
	}
	a.clients[id] = c
	return c, nil
}

// mainClient is the storage that keeps the playlists, with its code.
func (a *App) mainClient() (Storage, string, error) {
	a.mu.Lock()
	m := a.cols.MainStorage()
	a.mu.Unlock()
	if m == nil {
		return nil, "", errors.New("not connected")
	}
	c, err := a.client(m.ID)
	return c, m.ID, err
}

// ordered is the storages, the main one first (its copy of a file is the one the phone plays).
func (a *App) ordered() []settings.Storage {
	a.mu.Lock()
	defer a.mu.Unlock()
	out := make([]settings.Storage, 0, len(a.cols.List))
	if m := a.cols.MainStorage(); m != nil {
		out = append(out, *m)
	}
	for _, s := range a.cols.List {
		if len(out) == 0 || s.ID != out[0].ID {
			out = append(out, s)
		}
	}
	return out
}

// ---------- The storages as the window sees them ----------

// StorageView is a storage as the window shows it; secrets never go back to the window.
type StorageView struct {
	ID        string  `json:"id"`
	Name      string  `json:"name"`
	Kind      string  `json:"kind"`  // "" (S3-compatible), "yadisk", "gdrive" or "onedrive"
	Where     string  `json:"where"` // the bucket or the account
	Endpoint  string  `json:"endpoint"`
	AccessKey string  `json:"accessKey"`
	Provider  string  `json:"provider"` // "Backblaze B2"…; "" when not known by its address
	Region    string  `json:"region"`   // what requests are signed for
	Main      bool    `json:"main"`
	Saved     bool    `json:"saved"`
	LimitGB   float64 `json:"limitGB"`
	PhoneKey  bool    `json:"phoneKey"` // the phone's read-only access is remembered (no need to type it)
}

// CollectionView is the owner's collection: its code and name, and its storages (main first).
type CollectionView struct {
	ID       string        `json:"id"`
	Name     string        `json:"name"`
	Storages []StorageView `json:"storages"`
}

func view(st settings.Storage, main string) StorageView {
	v := StorageView{ID: st.ID, Name: st.Name, Kind: st.Kind, Where: st.Bucket, Main: st.ID == main, Saved: st.Saved, LimitGB: st.LimitGB, PhoneKey: st.Phone != ""}
	if st.Kind == "" {
		v.Endpoint, v.AccessKey = st.Endpoint, st.AccessKey
		v.Provider, v.Region = s3.Provider(st.Endpoint), s3.RegionOf(st.Endpoint)
	}
	return v
}

func (a *App) Storages() CollectionView {
	list := a.ordered()
	a.mu.Lock()
	cv := CollectionView{ID: a.cols.CollectionID, Name: a.cols.Name, Storages: []StorageView{}}
	main := ""
	if m := a.cols.MainStorage(); m != nil {
		main = m.ID
	}
	a.mu.Unlock()
	for _, st := range list {
		cv.Storages = append(cv.Storages, view(st, main))
	}
	return cv
}

// Usage is what a storage holds now and how big it is (Quota 0: unknown).
type Usage struct {
	Objects int   `json:"objects"`
	Bytes   int64 `json:"bytes"`
	Quota   int64 `json:"quota"`
	Used    int64 `json:"used"` // the whole drive's used space (other files too); 0 for a bucket
}

// Usage lists the storage and asks a drive for its size.
func (a *App) Usage(id string) (Usage, error) {
	c, err := a.client(id)
	if err != nil {
		return Usage{}, err
	}
	ctx, cancel := context.WithTimeout(a.ctx, 2*time.Minute)
	defer cancel()
	objs, err := c.List(ctx)
	if err != nil {
		return Usage{}, err
	}
	u := Usage{}
	for _, o := range objs {
		if strings.HasPrefix(o.Key, ".melobox") {
			continue
		}
		u.Objects++
		u.Bytes += o.Size
	}
	switch d := c.(type) {
	case *yadisk.Client:
		if i, err := d.Info(ctx); err == nil {
			u.Quota, u.Used = i.Total, i.Used
		}
	case *gdrive.Client:
		if i, err := d.Info(ctx); err == nil {
			u.Quota, u.Used = i.Limit, i.Usage
		}
	case *onedrive.Client:
		if i, err := d.Info(ctx); err == nil {
			u.Quota, u.Used = i.Total, i.Used
		}
	default:
		a.mu.Lock()
		if st := a.cols.Find(id); st != nil && st.LimitGB > 0 {
			u.Quota = int64(st.LimitGB * 1e9)
		}
		a.mu.Unlock()
	}
	return u, nil
}

// addStorage keeps a new storage, or replaces the one with the same place (same bucket, same
// account), keeping its code and name. The first storage becomes the main one.
func (a *App) addStorage(st settings.Storage) (StorageView, error) {
	a.mu.Lock()
	found := -1
	for i, x := range a.cols.List {
		if (st.ID != "" && x.ID == st.ID) || (x.Kind == st.Kind && x.Endpoint == st.Endpoint && x.Bucket == st.Bucket) {
			found = i
			break
		}
	}
	if found >= 0 {
		x := a.cols.List[found]
		st.ID = x.ID
		if st.Name == "" {
			st.Name = x.Name
		}
		if st.LimitGB == 0 {
			st.LimitGB = x.LimitGB
		}
		a.cols.List[found] = st
		delete(a.clients, st.ID)
	} else {
		if st.ID == "" {
			st.ID = settings.NewID()
		}
		if st.Name == "" {
			st.Name = settings.DefaultName(st.Cloud)
		}
		if st.LimitGB == 0 && settings.IsFreeTier(st.Cloud) {
			st.LimitGB = 10
		}
		a.cols.List = append(a.cols.List, st)
	}
	if a.cols.Find(a.cols.Main) == nil {
		a.cols.Main = a.cols.List[0].ID
	}
	a.plsRead, a.coll, a.base = false, nil, nil
	cols, main := a.copyCols(), a.cols.Main
	a.mu.Unlock()
	if err := settings.SaveStorages(cols); err != nil {
		return StorageView{}, err
	}
	return view(st, main), nil
}

// save writes the storages after a change.
func (a *App) save() error {
	a.mu.Lock()
	cols := a.copyCols()
	a.mu.Unlock()
	return settings.SaveStorages(cols)
}

// Disconnect forgets a storage (its files stay where they are). The main one can't go while
// others are connected: first make another one main, so the playlists move with it.
func (a *App) Disconnect(id string) error {
	a.mu.Lock()
	if a.running && a.upTo == id {
		a.mu.Unlock()
		return errors.New("an upload is running")
	}
	if m := a.cols.MainStorage(); m != nil && m.ID == id && len(a.cols.List) > 1 {
		a.mu.Unlock()
		return errors.New("main")
	}
	kept := a.cols.List[:0:0]
	for _, x := range a.cols.List {
		if x.ID != id {
			kept = append(kept, x)
		}
	}
	a.cols.List = kept
	if a.cols.Main == id {
		a.cols.Main = ""
	}
	delete(a.clients, id)
	a.plsRead, a.coll, a.base = false, nil, nil
	a.mu.Unlock()
	return a.save()
}

// SetMain makes a storage the main one: uploads go there by default and the playlists move
// there (copied first, then removed from the old main storage).
func (a *App) SetMain(id string) error {
	a.mu.Lock()
	old := a.cols.MainStorage()
	if a.cols.Find(id) == nil {
		a.mu.Unlock()
		return errors.New("no such storage")
	}
	if old != nil && old.ID == id {
		a.mu.Unlock()
		return nil
	}
	oldID := ""
	if old != nil {
		oldID = old.ID
	}
	a.mu.Unlock()
	if oldID != "" {
		from, err := a.client(oldID)
		if err != nil {
			return err
		}
		to, err := a.client(id)
		if err != nil {
			return err
		}
		ctx, cancel := context.WithTimeout(a.ctx, time.Minute)
		defer cancel()
		b, err := from.Get(ctx, playlists.CloudKey, 64<<20)
		switch {
		case err == nil:
			if err := to.Put(ctx, playlists.CloudKey, strings.NewReader(string(b)), int64(len(b)), "application/json"); err != nil {
				return err
			}
			_ = from.Delete(ctx, playlists.CloudKey)
		case !s3.IsNotFound(err):
			return err
		}
	}
	a.mu.Lock()
	a.cols.Main = id
	a.plsRead = false
	a.mu.Unlock()
	return a.save()
}

// RenameStorage changes a storage's label.
func (a *App) RenameStorage(id, name string) error {
	a.mu.Lock()
	if st := a.cols.Find(id); st != nil {
		st.Name = strings.TrimSpace(name)
	}
	a.mu.Unlock()
	return a.save()
}

// SetLimit sets the size of an S3 storage in GB (0: none).
func (a *App) SetLimit(id string, gb float64) error {
	if gb < 0 || gb > 1e6 {
		return errors.New("limit")
	}
	a.mu.Lock()
	if st := a.cols.Find(id); st != nil {
		st.LimitGB = gb
	}
	a.mu.Unlock()
	return a.save()
}

// SetCollectionName sets the collection's name (the phone shows it).
func (a *App) SetCollectionName(name string) error {
	a.mu.Lock()
	a.cols.Name = strings.TrimSpace(name)
	a.mu.Unlock()
	return a.save()
}

// ErrReadOnly tells the window to explain which key to create.
const ErrReadOnly = "readonly"

// Connect checks a bucket key (lists the bucket, writes and deletes a tiny object) and keeps
// the storage. id is the storage being edited ("" for a new one); an empty secret means "keep
// the one already saved" (the window never sees it).
func (a *App) Connect(id, address, bucket, accessKey, secretKey, name string, remember bool) (StorageView, error) {
	endpoint, fromURL, err := invite.ParseEndpoint(address)
	if err != nil {
		return StorageView{}, err
	}
	if bucket == "" {
		bucket = fromURL
	}
	a.mu.Lock()
	limit := 0.0
	if x := a.cols.Find(id); x != nil {
		if secretKey == "" && x.AccessKey == accessKey {
			secretKey = x.SecretKey
		}
		limit = x.LimitGB
	}
	a.mu.Unlock()
	if err := (invite.Config{Endpoint: endpoint, Bucket: bucket, AccessKey: accessKey, SecretKey: secretKey}).Validate(); err != nil {
		return StorageView{}, err
	}
	c := s3.New(endpoint, bucket, accessKey, secretKey)
	ctx, cancel := context.WithTimeout(a.ctx, 60*time.Second)
	defer cancel()
	if _, err := c.List(ctx); err != nil {
		return StorageView{}, err
	}
	probe := ".melobox-write-check"
	if err := c.Put(ctx, probe, strings.NewReader("ok"), 2, "text/plain"); err != nil {
		if s3.IsAccessDenied(err) {
			return StorageView{}, errors.New(ErrReadOnly)
		}
		return StorageView{}, err
	}
	_ = c.Delete(ctx, probe)
	st := settings.Storage{Cloud: settings.Cloud{Endpoint: endpoint, Bucket: bucket, AccessKey: accessKey, SecretKey: secretKey},
		ID: id, Name: strings.TrimSpace(name), LimitGB: limit, Saved: remember}
	return a.addStorage(st)
}
