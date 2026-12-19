package plugins

import (
	"archive/zip"
	"bytes"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"slices"
	"sort"
	"strings"
)

// The plugins live in <program folder>\plugins\<id>; a package-installed one has this marker (the
// others are the user's own: shown only in developer mode).
const marker = ".installed"

// Info is a plugin as the window shows it.
type Info struct {
	ID          string   `json:"id"`
	Name        string   `json:"name"`
	Description string   `json:"description"`
	Icon        string   `json:"icon"`              // an emoji
	IconPNG     string   `json:"iconPng,omitempty"` // a data: URL of icon.png
	Version     string   `json:"version"`
	Kind        string   `json:"kind"`
	Input       []string `json:"input"`
	Files       []string `json:"files"`
	URLs        []string `json:"urls"`
	Net         []string `json:"net"`
	Collection  bool     `json:"collection"`
	Author      string   `json:"author,omitempty"`
	Homepage    string   `json:"homepage,omitempty"`
	Yours       bool     `json:"yours"` // the user's own: from the folder by hand or linked
	Linked      bool     `json:"linked,omitempty"`
	Dir         string   `json:"dir"`
	Error       string   `json:"error,omitempty"` // the plugin can't be used: why
	Installed   string   `json:"installed,omitempty"`
}

// InfoOf describes a manifest in the language.
func InfoOf(m Manifest, lang string) Info {
	icon := m.Icon
	if icon == "" {
		icon = "🧩"
	}
	nz := func(l []string) []string {
		if l == nil {
			return []string{}
		}
		return l
	}
	return Info{ID: m.ID, Name: m.Name.For(lang), Description: m.Description.For(lang), Icon: icon, Version: m.Version, Kind: m.Kind,
		Input: nz(m.Input), Files: nz(m.Files), URLs: nz(m.URLs), Net: nz(m.Permissions.Net), Collection: m.Permissions.Collection == "read",
		Author: m.Author, Homepage: m.Homepage}
}

func pngURL(dir string) string {
	b, err := os.ReadFile(filepath.Join(dir, "icon.png"))
	if err != nil || len(b) > 256<<10 || !bytes.HasPrefix(b, []byte("\x89PNG")) {
		return ""
	}
	return "data:image/png;base64," + base64.StdEncoding.EncodeToString(b)
}

// Manager finds, installs and removes plugins.
type Manager struct {
	Root   string   // the plugins folder
	Linked []string // the user's own plugin folders elsewhere
	Dev    bool     // developer mode: the user's own plugins are shown and run
}

// Find lists the plugins: the installed ones, and in developer mode the user's own. A broken one is
// listed with its error (by its folder name when even plugin.json can't be read).
func (g Manager) Find(lang string) []Info {
	out := []Info{}
	seen := map[string]bool{}
	add := func(dir string, yours, linked bool) {
		m, src, err := Load(dir, linked)
		var p Info
		if m.ID != "" {
			p = InfoOf(m, lang)
		} else {
			p = Info{ID: filepath.Base(dir), Name: filepath.Base(dir), Icon: "🧩", Input: []string{}, Files: []string{}, URLs: []string{}, Net: []string{}}
		}
		p.Yours, p.Linked, p.Dir, p.IconPNG = yours, linked, dir, pngURL(dir)
		if err == nil {
			err = Check(m, src)
		}
		if err == nil && seen[m.ID] {
			err = fmt.Errorf("another plugin has the id %q", m.ID)
		}
		if err != nil {
			p.Error = err.Error()
		}
		seen[p.ID] = true
		out = append(out, p)
	}
	if entries, err := os.ReadDir(g.Root); err == nil {
		for _, e := range entries {
			if !e.IsDir() || strings.HasPrefix(e.Name(), ".") {
				continue
			}
			dir := filepath.Join(g.Root, e.Name())
			_, err := os.Stat(filepath.Join(dir, marker))
			yours := err != nil
			if yours && !g.Dev {
				continue
			}
			add(dir, yours, false)
		}
	}
	if g.Dev {
		for _, dir := range g.Linked {
			add(dir, true, true)
		}
	}
	sort.SliceStable(out, func(i, j int) bool { return out[i].Yours != out[j].Yours && !out[i].Yours })
	return out
}

// Get finds a working plugin by id and reads it fresh from disk (a developer's edits apply at once).
func (g Manager) Get(id string) (Manifest, []byte, error) {
	for _, p := range g.Find("en") {
		if p.ID == id {
			if p.Error != "" {
				return Manifest{}, nil, errors.New(p.Error)
			}
			return Load(p.Dir, p.Linked)
		}
	}
	return Manifest{}, nil, fmt.Errorf("no plugin %q", id)
}

// readPackage opens a .melobox-plugin: a zip with plugin.json at its root and only the package files.
func readPackage(path string) (Manifest, map[string][]byte, error) {
	st, err := os.Stat(path)
	if err != nil {
		return Manifest{}, nil, err
	}
	if st.Size() > MaxSize {
		return Manifest{}, nil, errors.New("the package is over 5 MB")
	}
	z, err := zip.OpenReader(path)
	if err != nil {
		return Manifest{}, nil, errors.New("not a plugin package (it must be a zip)")
	}
	defer z.Close()
	files := map[string][]byte{}
	total := 0
	for _, f := range z.File {
		name := strings.TrimPrefix(f.Name, "./")
		if strings.HasSuffix(name, "/") {
			return Manifest{}, nil, fmt.Errorf("the package has a folder %q: plugin.json must be at the root of the zip", name)
		}
		if !slices.Contains(PackageFiles, name) {
			return Manifest{}, nil, fmt.Errorf("the package has %q: only %s may be in it", name, strings.Join(PackageFiles, ", "))
		}
		rc, err := f.Open()
		if err != nil {
			return Manifest{}, nil, err
		}
		b, err := io.ReadAll(io.LimitReader(rc, MaxSize+1))
		rc.Close()
		if err != nil {
			return Manifest{}, nil, err
		}
		if total += len(b); total > MaxSize {
			return Manifest{}, nil, errors.New("the package is over 5 MB unpacked")
		}
		files[name] = b
	}
	if files["plugin.json"] == nil {
		return Manifest{}, nil, errors.New("no plugin.json at the root of the package")
	}
	m, err := ParseManifest(files["plugin.json"])
	if err != nil {
		return m, nil, err
	}
	if m.MainFile() != "main.js" {
		return m, nil, errors.New(`in a package the script is main.js`)
	}
	if files["main.js"] == nil {
		return m, nil, errors.New("no main.js in the package")
	}
	if err := Check(m, files["main.js"]); err != nil {
		return m, nil, err
	}
	return m, files, nil
}

// Inspect reads a package for the "Install this plugin?" question; Installed is the version in
// place, if any.
func (g Manager) Inspect(path, lang string) (Info, error) {
	m, _, err := readPackage(path)
	if err != nil {
		return Info{}, err
	}
	in := InfoOf(m, lang)
	if old, _, err := Load(filepath.Join(g.Root, m.ID), false); err == nil {
		in.Installed = old.Version
	}
	return in, nil
}

// Install puts a package in the plugins folder, over an older version of it (a newer or the same
// version in place is left alone: the error says so).
func (g Manager) Install(path string) (Manifest, error) {
	m, files, err := readPackage(path)
	if err != nil {
		return m, err
	}
	dir := filepath.Join(g.Root, m.ID)
	if old, _, err := Load(dir, false); err == nil && !Newer(m.Version, old.Version) {
		if old.Version == m.Version {
			return m, fmt.Errorf("version %s is installed already", old.Version)
		}
		return m, fmt.Errorf("a newer version (%s) is installed", old.Version)
	}
	if err := os.MkdirAll(g.Root, 0o755); err != nil {
		return m, err
	}
	tmp, err := os.MkdirTemp(g.Root, ".new-")
	if err != nil {
		return m, err
	}
	defer os.RemoveAll(tmp)
	for name, b := range files {
		if err := os.WriteFile(filepath.Join(tmp, name), b, 0o644); err != nil {
			return m, err
		}
	}
	if err := os.WriteFile(filepath.Join(tmp, marker), []byte(m.Version+"\n"), 0o644); err != nil {
		return m, err
	}
	old := filepath.Join(g.Root, ".old-"+m.ID)
	_ = os.RemoveAll(old)
	if _, err := os.Stat(dir); err == nil {
		if err := os.Rename(dir, old); err != nil {
			return m, err
		}
	}
	if err := os.Rename(tmp, dir); err != nil {
		_ = os.Rename(old, dir)
		return m, err
	}
	_ = os.RemoveAll(old)
	return m, nil
}

// Remove deletes an installed plugin's folder (a linked folder is only forgotten, by the caller).
func (g Manager) Remove(id string) error {
	if !idRe.MatchString(id) {
		return fmt.Errorf("no plugin %q", id)
	}
	dir := filepath.Join(g.Root, id)
	if _, err := os.Stat(dir); err != nil {
		return fmt.Errorf("no plugin %q", id)
	}
	return os.RemoveAll(dir)
}

// Pack makes <id>-<version>.melobox-plugin next to the folder from the package files in it.
func Pack(dir string) (string, error) {
	m, src, err := Load(dir, true)
	if err != nil {
		return "", err
	}
	if m.MainFile() != "main.js" {
		return "", errors.New(`a package needs the script in main.js`)
	}
	if err := Check(m, src); err != nil {
		return "", err
	}
	out := filepath.Join(filepath.Dir(filepath.Clean(dir)), m.ID+"-"+m.Version+".melobox-plugin")
	var buf bytes.Buffer
	z := zip.NewWriter(&buf)
	for _, name := range PackageFiles {
		b, err := os.ReadFile(filepath.Join(dir, name))
		if errors.Is(err, os.ErrNotExist) {
			continue
		}
		if err != nil {
			return "", err
		}
		w, err := z.Create(name)
		if err != nil {
			return "", err
		}
		if _, err := w.Write(b); err != nil {
			return "", err
		}
	}
	if err := z.Close(); err != nil {
		return "", err
	}
	if buf.Len() > MaxSize {
		return "", errors.New("the package would be over 5 MB")
	}
	return out, os.WriteFile(out, buf.Bytes(), 0o644)
}

// FileStore keeps mb.store values in <dir>\<id>.json.
type FileStore struct{ Dir string }

func (s FileStore) file(id string) string { return filepath.Join(s.Dir, id+".json") }

func (s FileStore) Load(id string) map[string]json.RawMessage {
	out := map[string]json.RawMessage{}
	if b, err := os.ReadFile(s.file(id)); err == nil {
		_ = json.Unmarshal(b, &out)
	}
	return out
}

func (s FileStore) Save(id string, v map[string]json.RawMessage) error {
	if err := os.MkdirAll(s.Dir, 0o700); err != nil {
		return err
	}
	b, err := json.Marshal(v)
	if err != nil {
		return err
	}
	return os.WriteFile(s.file(id), b, 0o600)
}
