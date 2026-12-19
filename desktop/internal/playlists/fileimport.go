package playlists

import (
	"path"
	"regexp"
	"strconv"
	"strings"

	"melobox.app/desktop/internal/collection"
)

// Import from a file another program made (M3U, CSV) or a pasted list of songs.

// Columns says which CSV column holds what (-1: none).
type Columns struct {
	Artist   int `json:"artist"`
	Title    int `json:"title"`
	Album    int `json:"album"`
	Duration int `json:"duration"`
	File     int `json:"file"`     // a path, as in our own CSV export
	Playlist int `json:"playlist"` // one file with several playlists (TuneMyMusic, Soundiiz)
}

// Parsed is a file or a pasted list read into playlists, before matching.
type Parsed struct {
	Kind      string     `json:"kind"` // "m3u", "csv", "text"
	From      string     `json:"from,omitempty"`
	Lines     int        `json:"lines"`
	Header    []string   `json:"header,omitempty"` // CSV
	Columns   *Columns   `json:"columns,omitempty"`
	Playlists []Playlist `json:"playlists"`
	Skipped   []string   `json:"skipped"`
}

// ParseText reads one "Artist — Title" per line; titleFirst for "Title — Artist" lists.
func ParseText(text, name string, titleFirst bool) Parsed {
	p := Parsed{Kind: "text", Skipped: []string{}}
	pl := Playlist{Name: name}
	for _, l := range Lines(text) {
		p.Lines++
		e, ok := ArtistTitle(l)
		if !ok {
			p.Skipped = append(p.Skipped, l)
			continue
		}
		if titleFirst {
			e.Artist, e.Title = e.Title, e.Artist
		}
		pl.Entries = append(pl.Entries, e)
	}
	p.Playlists = []Playlist{pl}
	return p
}

var extinf = regexp.MustCompile(`^#EXTINF:\s*(-?\d+)[^,]*,(.*)$`)

// ParseM3U reads an M3U / M3U8 playlist: file paths with #EXTINF titles. The comments our own export
// writes for songs not on the computer come back as songs.
func ParseM3U(text, name string) Parsed {
	p := Parsed{Kind: "m3u", Skipped: []string{}}
	pl := Playlist{Name: name}
	var info Entry
	for _, l := range strings.Split(strings.ReplaceAll(text, "\r\n", "\n"), "\n") {
		l = strings.TrimSpace(strings.TrimPrefix(l, "\ufeff"))
		switch {
		case l == "" || l == "#EXTM3U":
		case strings.HasPrefix(l, "#PLAYLIST:"):
			if n := strings.TrimSpace(l[len("#PLAYLIST:"):]); n != "" {
				pl.Name = n
			}
		case strings.HasPrefix(l, "#EXTINF:"):
			info = Entry{}
			if m := extinf.FindStringSubmatch(l); m != nil {
				if s, _ := strconv.Atoi(m[1]); s > 0 {
					info.DurationMs = int64(s) * 1000
				}
				if e, ok := ArtistTitle(m[2]); ok {
					info.Artist, info.Title = e.Artist, e.Title
				} else {
					info.Title = strings.TrimSpace(m[2])
				}
			}
		case strings.HasPrefix(l, "# not on this computer:"):
			p.Lines++
			if e, ok := ArtistTitle(strings.TrimPrefix(l, "# not on this computer:")); ok {
				pl.Entries = append(pl.Entries, e)
			}
		case strings.HasPrefix(l, "#"):
		default:
			p.Lines++
			if strings.Contains(l, "://") && !strings.HasPrefix(strings.ToLower(l), "file://") {
				p.Skipped = append(p.Skipped, l) // a stream or a web link: not a file of ours
				info = Entry{}
				continue
			}
			e := info
			e.File = l // Resolve finds it in the collection
			pl.Entries = append(pl.Entries, e)
			info = Entry{}
		}
	}
	p.Playlists = []Playlist{pl}
	return p
}

var trackNo = regexp.MustCompile(`^\d{1,3}[\s.\-_]+`)

// fileTitle makes "Artist - Title" of "D:\Music\…\01 Artist - Title.flac".
func fileTitle(p string) string {
	base := path.Base(strings.ReplaceAll(p, `\`, "/"))
	base = strings.TrimSuffix(base, path.Ext(base))
	return strings.TrimSpace(trackNo.ReplaceAllString(base, ""))
}

// Header words, most specific first. Exportify: "Track Name", "Artist Name(s)", "Album Name",
// "Duration (ms)"; TuneMyMusic / Soundiiz: "Track name", "Artist name", "Album", "Playlist name";
// our own export: "Artist", "Title", "Album", "Duration", "File on this computer".
var headerWords = map[string][]string{
	"artist":   {"artist name(s)", "artist name", "artists", "artist", "исполнители", "исполнитель", "creator", "band"},
	"title":    {"track name", "song name", "title", "track", "song", "name", "название трека", "название", "трек", "песня"},
	"album":    {"album name", "album", "release", "альбом"},
	"duration": {"duration (ms)", "duration_ms", "duration", "length", "time", "длительность", "длина", "время"},
	"file":     {"file on this computer", "file path", "path", "location", "file", "путь", "файл"},
	"playlist": {"playlist name", "playlist", "плейлист"},
}

// GuessColumns finds the columns by the header; ok is false when it isn't a header (no title).
func GuessColumns(header []string) (Columns, bool) {
	c := Columns{Artist: -1, Title: -1, Album: -1, Duration: -1, File: -1, Playlist: -1}
	used := map[int]bool{}
	find := func(kind string) int {
		for _, w := range headerWords[kind] {
			for i, h := range header {
				if !used[i] && strings.EqualFold(strings.TrimSpace(h), w) {
					used[i] = true
					return i
				}
			}
		}
		return -1
	}
	// Playlist and artist before title: "Playlist name" and "Artist name" must not be taken as "name".
	c.Playlist, c.Artist = find("playlist"), find("artist")
	c.Title, c.Album, c.Duration, c.File = find("title"), find("album"), find("duration"), find("file")
	return c, c.Title >= 0
}

// ParseCSV reads a table; cols nil guesses them from the header (no header: artist, title, album).
func ParseCSV(text, name string, cols *Columns) Parsed {
	rows, _ := ReadCSV(text, 0)
	p := Parsed{Kind: "csv", Skipped: []string{}}
	if len(rows) == 0 {
		p.Playlists = []Playlist{{Name: name}}
		return p
	}
	guess, header := GuessColumns(rows[0])
	if header {
		p.Header, rows = rows[0], rows[1:]
	} else {
		guess = Columns{Artist: 0, Title: 1, Album: 2, Duration: -1, File: -1, Playlist: -1}
		for i := range rows[0] {
			p.Header = append(p.Header, "#"+strconv.Itoa(i+1))
		}
	}
	if cols == nil {
		cols = &guess
	}
	p.Columns = cols
	if header && len(p.Header) > 0 && strings.EqualFold(p.Header[0], "Track URI") {
		p.From = "Exportify"
	}
	msCol := cols.Duration >= 0 && cols.Duration < len(p.Header) && strings.Contains(strings.ToLower(p.Header[cols.Duration]), "ms")
	at := func(row []string, i int) string {
		if i < 0 || i >= len(row) {
			return ""
		}
		return strings.TrimSpace(row[i])
	}
	var order []string
	byName := map[string]*Playlist{}
	for _, row := range rows {
		p.Lines++
		e := Entry{Artist: at(row, cols.Artist), Title: at(row, cols.Title), Album: at(row, cols.Album)}
		if d := at(row, cols.Duration); d != "" {
			if n, err := strconv.ParseInt(d, 10, 64); err == nil && (msCol || n > 36000) {
				e.DurationMs = n
			} else {
				e.DurationMs = Duration(d)
			}
		}
		file := at(row, cols.File)
		if e.Title == "" && file == "" {
			p.Skipped = append(p.Skipped, strings.Join(row, ", "))
			continue
		}
		e.File = file
		pn := at(row, cols.Playlist)
		if pn == "" {
			pn = name
		}
		pl, ok := byName[pn]
		if !ok {
			pl = &Playlist{Name: pn}
			byName[pn] = pl
			order = append(order, pn)
		}
		pl.Entries = append(pl.Entries, e)
	}
	for _, n := range order {
		p.Playlists = append(p.Playlists, *byName[n])
	}
	if len(p.Playlists) == 0 {
		p.Playlists = []Playlist{{Name: name}}
	}
	return p
}

// ByPath finds a track by a path from another player: the full path on this computer, else the
// same last folders and file name (only when that names one file).
func (ix *Index) ByPath(p string) (collection.Track, bool) {
	p = strings.TrimPrefix(p, "file:///")
	key := strings.ToLower(strings.ReplaceAll(p, `\`, "/"))
	if i, ok := ix.byPath[key]; ok {
		return ix.tracks[i], true
	}
	parts := strings.Split(key, "/")
	for n := 3; n >= 1; n-- {
		if len(parts) < n {
			continue
		}
		if l := ix.byTail[strings.Join(parts[len(parts)-n:], "/")]; len(l) == 1 {
			return ix.tracks[l[0]], true
		}
	}
	return collection.Track{}, false
}

// Resolve puts the files of an M3U, a CSV or a plugin's result to the collection: a found file
// becomes an exact file (like a playlist made from the collection: the bucket key); for the others
// the path goes and the artist and title stay, or come from the file name.
func (p *Parsed) Resolve(ix *Index) {
	for i := range p.Playlists {
		for j := range p.Playlists[i].Entries {
			e := &p.Playlists[i].Entries[j]
			if e.File == "" {
				continue
			}
			t, ok := ix.ByFile(e.File)
			if !ok {
				t, ok = ix.ByPath(e.File)
			}
			if ok {
				*e = Entry{Artist: t.Artist, Title: t.Title, Album: t.Album, DurationMs: t.DurationMs, File: FileKey(t)}
				continue
			}
			if e.Artist == "" || e.Title == "" {
				if g, ok := ArtistTitle(fileTitle(e.File)); ok && e.Artist == "" {
					e.Artist, e.Title = g.Artist, g.Title
				} else if e.Title == "" {
					e.Title = fileTitle(e.File)
				}
			}
			e.File = ""
		}
	}
}

// Row is one song of a preview with how it matched: "ok", "unsure" or "none".
type Row struct {
	Entry
	State string `json:"state"`
}

// Preview is a playlist about to be added: the first rows and the counts.
type Preview struct {
	Name   string `json:"name"`
	Total  int    `json:"total"`
	Found  int    `json:"found"`
	Unsure int    `json:"unsure"`
	None   int    `json:"none"`
	Rows   []Row  `json:"rows"`
}

// Previews matches every entry the way Apply will (answers included) and keeps the first rows.
func Previews(ix *Index, pls []Playlist, choices []collection.Choice, rows int) []Preview {
	chosen := make(map[string]collection.Choice, len(choices))
	for _, x := range choices {
		chosen[x.Song] = x
	}
	out := make([]Preview, 0, len(pls))
	for _, p := range pls {
		v := Preview{Name: p.Name, Total: len(p.Entries), Rows: []Row{}}
		for _, e := range p.Entries {
			st := "none"
			if m := ix.Resolve(e, chosen); m.TrackID != "" {
				st = "ok"
				if m.How == Loose {
					st = "unsure"
				}
			}
			switch st {
			case "ok":
				v.Found++
			case "unsure":
				v.Unsure++
			default:
				v.None++
			}
			if len(v.Rows) < rows {
				v.Rows = append(v.Rows, Row{Entry: e, State: st})
			}
		}
		out = append(out, v)
	}
	return out
}

// SameEntries tells whether two playlists hold the same songs in the same order.
func SameEntries(a, b []Entry) bool {
	if len(a) != len(b) {
		return false
	}
	for i := range a {
		if a[i] != b[i] {
			return false
		}
	}
	return true
}

// FreeName gives "Name (2)", "Name (3)"… when the name is taken.
func FreeName(name string, taken func(string) bool) string {
	if !taken(name) {
		return name
	}
	for i := 2; ; i++ {
		if n := name + " (" + strconv.Itoa(i) + ")"; !taken(n) {
			return n
		}
	}
}
