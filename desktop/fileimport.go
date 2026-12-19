package main

import (
	"errors"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"github.com/wailsapp/wails/v2/pkg/runtime"

	"melobox.app/desktop/internal/collection"
	"melobox.app/desktop/internal/playlists"
)

// ---------- Playlists from a file (M3U, CSV) or a pasted list ----------

// ImportRequest is what the window sends: a file, or pasted text with a name; how to read it.
type ImportRequest struct {
	Path       string             `json:"path"`
	Text       string             `json:"text"`
	Name       string             `json:"name"` // for pasted text
	TitleFirst bool               `json:"titleFirst"`
	Columns    *playlists.Columns `json:"columns"` // CSV; nil: guessed from the header
}

// ImportView is the preview: how the file was read and what matched.
type ImportView struct {
	Kind      string              `json:"kind"`
	File      string              `json:"file"`
	From      string              `json:"from"`
	Lines     int                 `json:"lines"`
	Header    []string            `json:"header"`
	Columns   *playlists.Columns  `json:"columns"`
	Skipped   []string            `json:"skipped"` // the first ones
	SkippedN  int                 `json:"skippedN"`
	Playlists []playlists.Preview `json:"playlists"`
}

// ImportDone tells what AddImport did: added (with the name it got) or left alone (the same songs).
type ImportDone struct {
	Coll  collection.Collection `json:"coll"`
	Added []string              `json:"added"`
	Same  []string              `json:"same"`
}

var importExts = map[string]bool{".m3u": true, ".m3u8": true, ".csv": true, ".txt": true, ".lst": true}

// ChooseImportFile opens a file dialog for a playlist file ("" when cancelled).
func (a *App) ChooseImportFile() (string, error) {
	return runtime.OpenFileDialog(a.ctx, runtime.OpenDialogOptions{
		Filters: []runtime.FileFilter{{DisplayName: "M3U, CSV, TXT", Pattern: "*.m3u;*.m3u8;*.csv;*.txt;*.lst"}},
	})
}

func (a *App) parseImport(r ImportRequest) (playlists.Parsed, string, error) {
	text, name, ext := r.Text, strings.TrimSpace(r.Name), ""
	if r.Path != "" {
		ext = strings.ToLower(filepath.Ext(r.Path))
		if !importExts[ext] {
			return playlists.Parsed{}, "", errors.New("not a playlist file")
		}
		st, err := os.Stat(r.Path)
		if err != nil {
			return playlists.Parsed{}, "", err
		}
		if st.Size() > 20<<20 {
			return playlists.Parsed{}, "", errors.New("the file is too big")
		}
		b, err := os.ReadFile(r.Path)
		if err != nil {
			return playlists.Parsed{}, "", err
		}
		text = playlists.Decode(b)
		name = strings.TrimSuffix(filepath.Base(r.Path), filepath.Ext(r.Path))
	}
	if name == "" {
		name = "Playlist"
	}
	var p playlists.Parsed
	switch {
	case ext == ".m3u" || ext == ".m3u8" || strings.HasPrefix(strings.TrimSpace(strings.TrimPrefix(text, "\ufeff")), "#EXTM3U"):
		p = playlists.ParseM3U(text, name)
	case ext == ".csv":
		p = playlists.ParseCSV(text, name, r.Columns)
	default:
		p = playlists.ParseText(text, name, r.TitleFirst)
	}
	a.mu.Lock()
	base := a.base
	a.mu.Unlock()
	if base == nil {
		return p, name, errors.New("no collection")
	}
	p.Resolve(playlists.NewIndex(base.Tracks))
	return p, name, nil
}

// PreviewImport reads the file or text and shows what Melobox would add (AddImport adds just that).
func (a *App) PreviewImport(r ImportRequest) (ImportView, error) {
	p, _, err := a.parseImport(r)
	if err != nil {
		return ImportView{}, err
	}
	file := ""
	if r.Path != "" {
		file = filepath.Base(r.Path)
	}
	return a.preview(p, p.Kind, file), nil
}

// preview keeps the read playlists for AddImport and matches them for the window.
func (a *App) preview(p playlists.Parsed, source, file string) ImportView {
	a.readPlaylists()
	a.mu.Lock()
	var tracks []collection.Track
	if a.base != nil {
		tracks = a.base.Tracks
	}
	ix, choices := playlists.NewIndex(tracks), a.choices
	a.pending, a.pendingSource = &p, source
	a.mu.Unlock()
	v := ImportView{Kind: p.Kind, File: file, From: p.From, Lines: p.Lines, Header: p.Header, Columns: p.Columns,
		SkippedN: len(p.Skipped), Skipped: p.Skipped, Playlists: playlists.Previews(ix, p.Playlists, choices, 8)}
	if v.Header == nil {
		v.Header = []string{}
	}
	if len(v.Skipped) > 20 {
		v.Skipped = v.Skipped[:20]
	}
	return v
}

// AddImport adds the playlists of the last preview. One with the name of an existing playlist and
// the same songs changes nothing; with other songs it is added as "Name (2)": nothing the user has
// is replaced. name renames a single playlist ("": as read).
func (a *App) AddImport(name string) (ImportDone, error) {
	a.mu.Lock()
	pending, source := a.pending, a.pendingSource
	a.pending = nil
	a.mu.Unlock()
	if pending == nil {
		return ImportDone{}, errors.New("nothing to add")
	}
	p := *pending
	if n := strings.TrimSpace(name); n != "" && len(p.Playlists) == 1 {
		p.Playlists[0].Name = n
	}
	a.readPlaylists()
	done := ImportDone{Added: []string{}, Same: []string{}}
	now := time.Now()
	a.mu.Lock()
	taken := func(n string) bool {
		for _, x := range a.pls {
			if strings.EqualFold(x.Name, n) {
				return true
			}
		}
		return false
	}
	for i, pl := range p.Playlists {
		if len(pl.Entries) == 0 {
			continue
		}
		same := false
		for _, x := range a.pls {
			if strings.EqualFold(x.Name, pl.Name) && playlists.SameEntries(x.Entries, pl.Entries) {
				same = true
				break
			}
		}
		if same {
			done.Same = append(done.Same, pl.Name)
			continue
		}
		pl.Name = playlists.FreeName(pl.Name, taken)
		pl.ID = source + ":" + strconv.FormatInt(now.UnixNano(), 36) + "-" + strconv.Itoa(i)
		pl.Source, pl.Created = source, now.UTC().Format(time.RFC3339)
		a.pls = append(a.pls, pl)
		done.Added = append(done.Added, pl.Name)
	}
	a.mu.Unlock()
	if len(done.Added) == 0 && len(done.Same) == 0 {
		return ImportDone{}, errors.New("no songs")
	}
	done.Coll = a.applyPlaylists()
	return done, nil
}
