// Package playlists adds playlists from other services on top of the collection: it reads them,
// matches every entry with a file of the collection and writes Melobox/collection.json, which the
// phone reads. Entries without a file stay in the collection as "no file".
package playlists

import (
	"archive/zip"
	"encoding/json"
	"errors"
	"io"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
)

// Entry is one line of a playlist as the service knows it.
type Entry struct {
	Artist     string `json:"artist"`
	Title      string `json:"title"`
	Album      string `json:"album,omitempty"`
	DurationMs int64  `json:"durationMs,omitempty"`
	// File is the bucket key of the exact file (for playlists made from the collection); matching
	// by tags is only the fallback when that file is gone.
	File string `json:"file,omitempty"`
}

type Playlist struct {
	ID      string  `json:"id"`
	Name    string  `json:"name"`
	Source  string  `json:"source"`            // spotify, m3u, …
	Kind    string  `json:"kind,omitempty"`    // "liked": the service's favourites
	Created string  `json:"created,omitempty"` // RFC 3339: made or first imported
	Entries []Entry `json:"entries"`
}

// ErrNoPlaylists: the file is readable but holds nothing we know (wrong archive, other export).
var ErrNoPlaylists = errors.New("no playlists found")

// ReadSpotify reads Spotify's "Account data" export: the zip as it arrives, the unpacked folder or
// one of its JSON files. Only Playlist*.json and YourLibrary.json are opened.
func ReadSpotify(path string) ([]Playlist, error) {
	st, err := os.Stat(path)
	if err != nil {
		return nil, err
	}
	files := map[string][]byte{}
	switch {
	case st.IsDir():
		err = filepath.WalkDir(path, func(p string, d os.DirEntry, err error) error {
			if err == nil && !d.IsDir() && wanted(d.Name()) {
				b, err := os.ReadFile(p)
				if err != nil {
					return err
				}
				files[p] = b
			}
			return nil
		})
	case strings.EqualFold(filepath.Ext(path), ".zip"):
		err = readZip(path, files)
	default:
		var b []byte
		if b, err = os.ReadFile(path); err == nil {
			files[path] = b
		}
	}
	if err != nil {
		return nil, err
	}
	names := make([]string, 0, len(files))
	for n := range files {
		names = append(names, n)
	}
	sort.Strings(names) // Playlist1.json before Playlist2.json, the same order every time
	var out []Playlist
	for _, n := range names {
		pl, err := parseSpotifyJSON(files[n])
		if err != nil {
			continue // a file of another kind
		}
		out = append(out, pl...)
	}
	if len(out) == 0 {
		return nil, ErrNoPlaylists
	}
	for i := range out {
		out[i].Source = "spotify"
		out[i].ID = "spotify:" + out[i].Kind + ":" + out[i].Name
	}
	return out, nil
}

var playlistFile = regexp.MustCompile(`(?i)^(playlist\d*|yourlibrary)\.json$`)

func wanted(name string) bool { return playlistFile.MatchString(name) }

func readZip(path string, files map[string][]byte) error {
	z, err := zip.OpenReader(path)
	if err != nil {
		return err
	}
	defer z.Close()
	for _, f := range z.File {
		if f.FileInfo().IsDir() || !wanted(filepath.Base(f.Name)) || f.UncompressedSize64 > 512<<20 {
			continue
		}
		rc, err := f.Open()
		if err != nil {
			return err
		}
		b, err := io.ReadAll(rc)
		rc.Close()
		if err != nil {
			return err
		}
		files[f.Name] = b
	}
	return nil
}

// first returns the first non-empty string among keys: the export's field names have changed over
// the years (trackName / track / name …), so several spellings are accepted.
func first(m map[string]any, keys ...string) string {
	for _, k := range keys {
		if s, ok := m[k].(string); ok && strings.TrimSpace(s) != "" {
			return strings.TrimSpace(s)
		}
	}
	return ""
}

func parseSpotifyJSON(b []byte) ([]Playlist, error) {
	var doc map[string]any
	if err := json.Unmarshal(b, &doc); err != nil {
		return nil, err
	}
	var out []Playlist
	// Playlist1.json: {"playlists": [{"name", "items": [{"track": {...}} | {"localTrack": {...}}]}]}
	if pls, ok := doc["playlists"].([]any); ok {
		for _, p := range pls {
			pm, ok := p.(map[string]any)
			if !ok {
				continue
			}
			pl := Playlist{Name: first(pm, "name")}
			items, _ := pm["items"].([]any)
			for _, it := range items {
				im, ok := it.(map[string]any)
				if !ok {
					continue
				}
				if e, ok := spotifyEntry(im); ok {
					pl.Entries = append(pl.Entries, e)
				}
			}
			if pl.Name != "" && len(pl.Entries) > 0 {
				out = append(out, pl)
			}
		}
	}
	// YourLibrary.json: {"tracks": [{"artist", "album", "track", "uri"}]}: Liked Songs.
	if tracks, ok := doc["tracks"].([]any); ok {
		pl := Playlist{Name: "Liked Songs", Kind: "liked"}
		for _, t := range tracks {
			if tm, ok := t.(map[string]any); ok {
				if e, ok := trackEntry(tm); ok {
					pl.Entries = append(pl.Entries, e)
				}
			}
		}
		if len(pl.Entries) > 0 {
			out = append(out, pl)
		}
	}
	if len(out) == 0 {
		return nil, ErrNoPlaylists
	}
	return out, nil
}

func spotifyEntry(item map[string]any) (Entry, bool) {
	if t, ok := item["track"].(map[string]any); ok {
		return trackEntry(t)
	}
	// A file the user added to Spotify from their own computer: "spotify:local:Artist:Album:Title:Seconds".
	if l, ok := item["localTrack"].(map[string]any); ok {
		return localEntry(first(l, "uri"))
	}
	return Entry{}, false // podcast episode, audiobook
}

func trackEntry(t map[string]any) (Entry, bool) {
	e := Entry{
		Artist: first(t, "artistName", "artist"),
		Title:  first(t, "trackName", "track", "name"),
		Album:  first(t, "albumName", "album"),
	}
	return e, e.Title != ""
}

func localEntry(uri string) (Entry, bool) {
	parts := strings.Split(uri, ":")
	if len(parts) < 6 || parts[1] != "local" {
		return Entry{}, false
	}
	dec := func(s string) string { return strings.TrimSpace(strings.ReplaceAll(unescape(s), "+", " ")) }
	e := Entry{Artist: dec(parts[2]), Album: dec(parts[3]), Title: dec(parts[4])}
	var sec int64
	for _, c := range parts[5] {
		if c < '0' || c > '9' {
			sec = 0
			break
		}
		sec = sec*10 + int64(c-'0')
	}
	e.DurationMs = sec * 1000
	return e, e.Title != ""
}

// unescape decodes %XX (the local URIs are URL-encoded, with + for spaces).
func unescape(s string) string {
	var b strings.Builder
	for i := 0; i < len(s); i++ {
		if s[i] == '%' && i+2 < len(s) {
			if v, ok := hex(s[i+1]); ok {
				if w, ok := hex(s[i+2]); ok {
					b.WriteByte(v<<4 | w)
					i += 2
					continue
				}
			}
		}
		b.WriteByte(s[i])
	}
	return b.String()
}

func hex(c byte) (byte, bool) {
	switch {
	case c >= '0' && c <= '9':
		return c - '0', true
	case c >= 'a' && c <= 'f':
		return c - 'a' + 10, true
	case c >= 'A' && c <= 'F':
		return c - 'A' + 10, true
	}
	return 0, false
}
