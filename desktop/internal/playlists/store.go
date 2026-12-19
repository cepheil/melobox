package playlists

import (
	"bytes"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"melobox.app/desktop/internal/collection"
)

// CloudKey is where the collection lives in the bucket; the phone reads it.
const CloudKey = "Melobox/collection.json"

// Format of collection.json. A reader skips a file with a newer format instead of misreading it.
const Format = 1

// File is collection.json: the playlists, every song with the cloud file the phone plays and the
// storage it is in (none when the cloud has no file: the phone shows the song greyed out). It
// lives in the collection's main storage. Checked against
// ../testdata/collection-v1.json by the Go and Kotlin tests.
type File struct {
	Format    int     `json:"format"`
	Updated   string  `json:"updated"` // RFC 3339, UTC
	Playlists []Saved `json:"playlists"`
	// Choices: the user's answers about songs the program wasn't sure of (the phone ignores them).
	Choices []collection.Choice `json:"choices,omitempty"`
}

// Doc is what collection.json holds for the program: the playlists and the answers.
type Doc struct {
	Playlists []Playlist
	Choices   []collection.Choice
}

type Saved struct {
	ID      string `json:"id"`
	Name    string `json:"name"`
	Source  string `json:"source"`
	Kind    string `json:"kind,omitempty"`
	Created string `json:"created,omitempty"`
	Tracks  []Song `json:"tracks"`
}

type Song struct {
	Artist     string `json:"artist"`
	Title      string `json:"title"`
	Album      string `json:"album,omitempty"`
	DurationMs int64  `json:"durationMs,omitempty"`
	File       string `json:"file,omitempty"`  // a playlist made from the collection: the exact file (may be not uploaded yet)
	Key        string `json:"key,omitempty"`   // the cloud file the phone plays…
	Store      string `json:"store,omitempty"` // …in this storage of the collection (its code)
}

var ErrNewerFormat = errors.New("collection.json was written by a newer Melobox")

// Parse reads collection.json into playlists (the keys are found again on every build).
func Parse(b []byte) ([]Playlist, error) {
	d, err := ParseDoc(b)
	return d.Playlists, err
}

// ParseDoc reads collection.json: the playlists and the answers.
func ParseDoc(b []byte) (Doc, error) {
	var f File
	if err := json.Unmarshal(b, &f); err != nil {
		return Doc{}, err
	}
	if f.Format > Format {
		return Doc{}, ErrNewerFormat
	}
	out := make([]Playlist, 0, len(f.Playlists))
	for _, s := range f.Playlists {
		p := Playlist{ID: s.ID, Name: s.Name, Source: s.Source, Kind: s.Kind, Created: s.Created, Entries: make([]Entry, 0, len(s.Tracks))}
		for _, t := range s.Tracks {
			p.Entries = append(p.Entries, Entry{Artist: t.Artist, Title: t.Title, Album: t.Album, DurationMs: t.DurationMs, File: t.File})
		}
		out = append(out, p)
	}
	return Doc{Playlists: out, Choices: f.Choices}, nil
}

// Choose stores an answer, replacing an earlier one about the same song.
func Choose(choices []collection.Choice, c collection.Choice) []collection.Choice {
	return append(Unchoose(choices, c.Song), c)
}

// Unchoose forgets the answer about a song: it is asked about again.
func Unchoose(choices []collection.Choice, song string) []collection.Choice {
	out := make([]collection.Choice, 0, len(choices))
	for _, x := range choices {
		if x.Song != song {
			out = append(out, x)
		}
	}
	return out
}

// Encode writes collection.json. Two files with the same content differ only in Updated.
func Encode(f File) []byte {
	var b bytes.Buffer
	enc := json.NewEncoder(&b)
	enc.SetEscapeHTML(false) // "&" stays "&": the file is read by people too
	enc.SetIndent("", " ")
	_ = enc.Encode(f)
	return b.Bytes()
}

// SameContent tells whether saving f would change anything but the time.
func SameContent(old []byte, f File) bool {
	var o File
	if json.Unmarshal(old, &o) != nil {
		return false
	}
	o.Updated, f.Updated = "", ""
	return bytes.Equal(Encode(o), Encode(f))
}

// KeepCreated gives the fresh import of a playlist the date it was first imported.
func KeepCreated(old, fresh []Playlist, now time.Time) {
	was := map[string]string{}
	for _, p := range old {
		was[p.ID] = p.Created
	}
	for i := range fresh {
		if c := was[fresh[i].ID]; c != "" {
			fresh[i].Created = c
		} else {
			fresh[i].Created = now.UTC().Format(time.RFC3339)
		}
	}
}

// Own is the source of playlists made in Melobox from the collection.
const Own = "melobox"

// FromTracks makes a playlist of collection tracks: each entry points at its exact file.
func FromTracks(name string, tracks []collection.Track, now time.Time) Playlist {
	p := Playlist{ID: Own + ":" + strconv.FormatInt(now.UnixNano(), 36), Name: name, Source: Own,
		Created: now.UTC().Format(time.RFC3339), Entries: make([]Entry, 0, len(tracks))}
	for _, t := range tracks {
		e := Entry{Artist: t.Artist, Title: t.Title, Album: t.Album, DurationMs: t.DurationMs}
		if t.Cloud != nil {
			e.File = t.Cloud.Key
		} else if t.PC != nil {
			e.File = t.PC.Key // the key it gets when uploaded
		}
		p.Entries = append(p.Entries, e)
	}
	return p
}

// Replace puts a fresh import of one service in place of its earlier import: an export holds all
// of the account's playlists, so one deleted in the service disappears here too.
func Replace(old, fresh []Playlist, source string) []Playlist {
	out := make([]Playlist, 0, len(old)+len(fresh))
	for _, p := range old {
		if p.Source != source {
			out = append(out, p)
		}
	}
	return append(out, fresh...)
}

// Apply adds the playlists to the collection: every entry is matched with a track; a song
// with no file becomes a "no file" track (one per song, however many playlists hold it).
// The user's answers (choices) decide the songs the matching wasn't sure of; the songs still
// unsure are listed in c.Unsure. It returns collection.json with the cloud key of every song.
func Apply(c *collection.Collection, pls []Playlist, choices []collection.Choice, now time.Time) File {
	ix := NewIndex(c.Tracks)
	pos := make(map[string]int, len(c.Tracks))
	for i, t := range c.Tracks {
		pos[t.ID] = i
	}
	missing := map[string]int{} // Key(entry) → index of its "no file" track
	f := File{Format: Format, Updated: now.UTC().Format(time.RFC3339), Playlists: []Saved{}, Choices: choices}
	c.Playlists = []collection.Playlist{} // never null in JSON: the window reads .length
	c.Unsure, c.Choices = []collection.Unsure{}, choices
	if c.Choices == nil {
		c.Choices = []collection.Choice{}
	}
	chosen := make(map[string]collection.Choice, len(choices))
	for _, x := range choices {
		chosen[x.Song] = x
	}
	unsure := map[string]int{} // ChoiceKey → index in c.Unsure
	for pi, p := range pls {
		view := collection.Playlist{ID: p.ID, Name: p.Name, Source: p.Source, Kind: p.Kind, Created: p.Created, Tracks: make([]string, 0, len(p.Entries))}
		saved := Saved{ID: p.ID, Name: p.Name, Source: p.Source, Kind: p.Kind, Created: p.Created, Tracks: make([]Song, 0, len(p.Entries))}
		for _, e := range p.Entries {
			song := Song{Artist: e.Artist, Title: e.Title, Album: e.Album, DurationMs: e.DurationMs, File: e.File}
			var i int
			m := ix.Resolve(e, chosen)
			if m.TrackID != "" {
				i = pos[m.TrackID]
				if m.How == Loose {
					if !c.Tracks[i].Unsure {
						c.Tracks[i].Unsure = true
						c.Tracks[i].Wanted = strings.TrimPrefix(e.Artist+" — "+e.Title, " — ")
					}
					k := ChoiceKey(e)
					u, ok := unsure[k]
					if !ok {
						t := c.Tracks[i]
						c.Unsure = append(c.Unsure, collection.Unsure{Song: k, Artist: e.Artist, Title: e.Title, Album: e.Album,
							DurationMs: e.DurationMs, Playlists: []int{}, TrackID: t.ID, FileKey: FileKey(t), Others: ix.Others(e, t.ID)})
						u = len(c.Unsure) - 1
						unsure[k] = u
					}
					if ps := c.Unsure[u].Playlists; len(ps) == 0 || ps[len(ps)-1] != pi {
						c.Unsure[u].Playlists = append(ps, pi)
					}
				}
				if cl := c.Tracks[i].Cloud; cl != nil {
					song.Key, song.Store = cl.Key, cl.Store
				}
			} else {
				k := Key(e)
				var ok bool
				if i, ok = missing[k]; !ok {
					t := collection.Track{ID: "n:" + k, State: collection.NoFile}
					t.Artist, t.Title, t.Album, t.DurationMs = e.Artist, e.Title, e.Album, e.DurationMs
					c.Tracks = append(c.Tracks, t)
					i = len(c.Tracks) - 1
					missing[k] = i
				}
			}
			t := &c.Tracks[i]
			if n := len(t.Playlists); n == 0 || t.Playlists[n-1] != pi {
				t.Playlists = append(t.Playlists, pi)
			}
			view.Tracks = append(view.Tracks, t.ID)
			saved.Tracks = append(saved.Tracks, song)
		}
		c.Playlists = append(c.Playlists, view)
		f.Playlists = append(f.Playlists, saved)
	}
	return f
}

// Local is the copy kept on this computer: the playlists survive without the cloud.
func LoadLocal(path string) Doc {
	b, err := os.ReadFile(path)
	if err != nil {
		return Doc{}
	}
	d, _ := ParseDoc(b)
	return d
}

func SaveLocal(path string, f File) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return err
	}
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, Encode(f), 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}
