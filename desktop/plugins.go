package main

import (
	"context"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"slices"
	"strings"
	"time"

	"github.com/wailsapp/wails/v2/pkg/runtime"

	"melobox.app/desktop/internal/collection"
	"melobox.app/desktop/internal/playlists"
	"melobox.app/desktop/internal/plugins"
	"melobox.app/desktop/internal/settings"
)

// ---------- Plugins (desktop/plugins/README.md) ----------

// The built-in importers: listed with the plugins and turned off the same way.
var builtIn = []string{"spotify", "file"}

// PluginLog is a line of the plugins' log.
type PluginLog struct {
	Time   string `json:"time"`
	Plugin string `json:"plugin"`
	Text   string `json:"text"`
	Error  bool   `json:"error,omitempty"`
}

// PluginsView is the Plugins screen.
type PluginsView struct {
	Root    string         `json:"root"`
	Dev     bool           `json:"dev"`
	Off     []string       `json:"off"`
	Plugins []plugins.Info `json:"plugins"`
	Log     []PluginLog    `json:"log"`
}

func pluginsRoot() (string, error) {
	d, err := settings.Dir()
	if err != nil {
		return "", err
	}
	return filepath.Join(d, "plugins"), nil
}

func (a *App) manager() (plugins.Manager, settings.Prefs, error) {
	root, err := pluginsRoot()
	p := settings.LoadPrefs()
	return plugins.Manager{Root: root, Linked: p.PluginDirs, Dev: p.PluginDev}, p, err
}

func (a *App) logPlugin(id, text string, isErr bool) {
	l := PluginLog{Time: time.Now().Format("15:04:05"), Plugin: id, Text: text, Error: isErr}
	a.mu.Lock()
	a.plog = append(a.plog, l)
	if len(a.plog) > 300 {
		a.plog = a.plog[len(a.plog)-300:]
	}
	a.mu.Unlock()
	if a.ctx != nil {
		runtime.EventsEmit(a.ctx, "pluginlog", l)
	}
}

// Plugins lists the plugins for the Plugins screen and the "Add playlists" tiles.
func (a *App) Plugins(lang string) (PluginsView, error) {
	g, p, err := a.manager()
	if err != nil {
		return PluginsView{}, err
	}
	a.mu.Lock()
	log := append([]PluginLog{}, a.plog...)
	a.mu.Unlock()
	off := p.PluginsOff
	if off == nil {
		off = []string{}
	}
	return PluginsView{Root: g.Root, Dev: p.PluginDev, Off: off, Plugins: g.Find(lang), Log: log}, nil
}

// SetPluginOn turns a plugin (or a built-in importer) on or off.
func (a *App) SetPluginOn(id string, on bool) error {
	p := settings.LoadPrefs()
	p.PluginsOff = slices.DeleteFunc(p.PluginsOff, func(x string) bool { return x == id })
	if !on {
		p.PluginsOff = append(p.PluginsOff, id)
	}
	return settings.SavePrefs(p)
}

// SetPluginDev turns developer mode on or off.
func (a *App) SetPluginDev(on bool) error {
	p := settings.LoadPrefs()
	p.PluginDev = on
	return settings.SavePrefs(p)
}

// RemovePlugin deletes an installed plugin with its stored values; a linked folder of the user's
// own is only forgotten (the folder stays).
func (a *App) RemovePlugin(id string) error {
	g, p, err := a.manager()
	if err != nil {
		return err
	}
	for _, x := range g.Find("en") {
		if x.ID != id || !x.Linked {
			continue
		}
		p.PluginDirs = slices.DeleteFunc(p.PluginDirs, func(d string) bool { return strings.EqualFold(d, x.Dir) })
		return settings.SavePrefs(p)
	}
	if err := g.Remove(id); err != nil {
		return err
	}
	_ = os.Remove(filepath.Join(filepath.Dir(g.Root), "plugin-data", id+".json"))
	p.PluginsOff = slices.DeleteFunc(p.PluginsOff, func(x string) bool { return x == id })
	return settings.SavePrefs(p)
}

// OpenPluginsFolder shows the plugins folder in Explorer.
func (a *App) OpenPluginsFolder() error {
	root, err := pluginsRoot()
	if err != nil {
		return err
	}
	if err := os.MkdirAll(root, 0o755); err != nil {
		return err
	}
	return exec.Command("explorer", root).Start()
}

// ChoosePluginPackage opens a file dialog for a .melobox-plugin ("" when cancelled).
func (a *App) ChoosePluginPackage() (string, error) {
	return runtime.OpenFileDialog(a.ctx, runtime.OpenDialogOptions{
		Filters: []runtime.FileFilter{{DisplayName: "Melobox plugin", Pattern: "*.melobox-plugin"}},
	})
}

// InspectPlugin reads a package for the "Install this plugin?" question.
func (a *App) InspectPlugin(path, lang string) (plugins.Info, error) {
	g, _, err := a.manager()
	if err != nil {
		return plugins.Info{}, err
	}
	return g.Inspect(path, lang)
}

// InstallPlugin installs a package (after the user saw what it may do).
func (a *App) InstallPlugin(path string) error {
	g, p, err := a.manager()
	if err != nil {
		return err
	}
	m, err := g.Install(path)
	if err != nil {
		return err
	}
	a.logPlugin(m.ID, "installed "+m.Version, false)
	p.PluginsOff = slices.DeleteFunc(p.PluginsOff, func(x string) bool { return x == m.ID })
	return settings.SavePrefs(p)
}

// LinkPluginFolder adds a folder of the user's own plugin (dropped onto the Plugins screen): it runs
// from where it is, so edits apply at once; developer mode turns on.
func (a *App) LinkPluginFolder(dir string) error {
	if _, err := os.Stat(filepath.Join(dir, "plugin.json")); err != nil {
		return errors.New("no plugin.json in the folder")
	}
	root, err := pluginsRoot()
	if err != nil {
		return err
	}
	p := settings.LoadPrefs()
	p.PluginDev = true
	in := strings.EqualFold(filepath.Dir(filepath.Clean(dir)), filepath.Clean(root))
	if !in && !slices.ContainsFunc(p.PluginDirs, func(d string) bool { return strings.EqualFold(d, dir) }) {
		p.PluginDirs = append(p.PluginDirs, dir)
	}
	return settings.SavePrefs(p)
}

// ChoosePluginFile opens a file dialog with the plugin's file types ("" when cancelled).
func (a *App) ChoosePluginFile(id string) (string, error) {
	g, _, err := a.manager()
	if err != nil {
		return "", err
	}
	m, _, err := g.Get(id)
	if err != nil {
		return "", err
	}
	pat := make([]string, len(m.Files))
	for i, e := range m.Files {
		pat[i] = "*." + e
	}
	return runtime.OpenFileDialog(a.ctx, runtime.OpenDialogOptions{
		Filters: []runtime.FileFilter{{DisplayName: m.Name.For("en"), Pattern: strings.Join(pat, ";")}},
	})
}

// PluginRequest is a run: the input of an importer (Kind file, text or url), nothing for a generator.
type PluginRequest struct {
	ID   string `json:"id"`
	Kind string `json:"kind"`
	Path string `json:"path"`
	Text string `json:"text"`
	URL  string `json:"url"`
	Lang string `json:"lang"`
}

// RunPlugin runs a plugin and shows its playlists as a preview, matched with the collection;
// AddImport adds them. Progress comes as "pluginprogress" events; StopPlugin stops it.
func (a *App) RunPlugin(r PluginRequest) (ImportView, error) {
	g, prefs, err := a.manager()
	if err != nil {
		return ImportView{}, err
	}
	if slices.Contains(prefs.PluginsOff, r.ID) {
		return ImportView{}, errors.New("the plugin is turned off")
	}
	m, src, err := g.Get(r.ID)
	if err != nil {
		return ImportView{}, err
	}
	var in *plugins.Input
	what := ""
	if m.Kind == "importer" {
		in = &plugins.Input{Kind: r.Kind, Path: r.Path, Text: r.Text, URL: r.URL}
		switch r.Kind {
		case "file":
			st, err := os.Stat(r.Path)
			if err != nil {
				return ImportView{}, err
			}
			if st.Size() > plugins.MaxInput {
				return ImportView{}, errors.New("the file is over 50 MB")
			}
			if in.Data, err = os.ReadFile(r.Path); err != nil {
				return ImportView{}, err
			}
			what = filepath.Base(r.Path)
		case "url":
			what = r.URL
		default:
			what = fmt.Sprintf("%d characters of text", len([]rune(r.Text)))
		}
	}
	a.mu.Lock()
	if a.pcancel != nil {
		a.mu.Unlock()
		return ImportView{}, errors.New("a plugin is running already")
	}
	ctx, cancel := context.WithCancel(context.Background())
	a.pcancel = cancel
	var tracks []collection.Track
	if a.base != nil {
		tracks = a.base.Tracks
	}
	a.mu.Unlock()
	defer func() {
		cancel()
		a.mu.Lock()
		a.pcancel = nil
		a.mu.Unlock()
	}()
	dataDir := filepath.Join(filepath.Dir(g.Root), "plugin-data")
	env := plugins.Env{Lang: r.Lang, Version: version, Store: plugins.FileStore{Dir: dataDir},
		Tracks: func() []plugins.CollTrack { return plugins.CollTracks(tracks) },
		Log:    func(l string) { a.logPlugin(m.ID, l, false) },
		Progress: func(done, total int) {
			runtime.EventsEmit(a.ctx, "pluginprogress", map[string]int{"done": done, "total": total})
		},
	}
	fn := "generate()"
	if m.Kind == "importer" {
		fn = "importFrom(" + what + ")"
	}
	a.logPlugin(m.ID, m.Version+": "+fn, false)
	start := time.Now()
	res, err := plugins.Run(ctx, m, src, in, env)
	if err != nil {
		a.logPlugin(m.ID, err.Error(), true)
		var pe *plugins.Error
		if errors.As(err, &pe) {
			return ImportView{}, errors.New(pe.Msg)
		}
		return ImportView{}, err
	}
	p := res.Parsed()
	n := 0
	for _, pl := range p.Playlists {
		n += len(pl.Entries)
	}
	a.logPlugin(m.ID, fmt.Sprintf("→ %d playlists, %d tracks, %d skipped (%.1f s)", len(p.Playlists), n, len(p.Skipped), time.Since(start).Seconds()), false)
	p.Resolve(playlists.NewIndex(tracks))
	file := ""
	if r.Kind == "file" {
		file = filepath.Base(r.Path)
	}
	return a.preview(p, "plugin:"+m.ID, file), nil
}

// StopPlugin stops the running plugin.
func (a *App) StopPlugin() {
	a.mu.Lock()
	if a.pcancel != nil {
		a.pcancel()
	}
	a.mu.Unlock()
}
