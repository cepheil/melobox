package playlists

import (
	"regexp"
	"strings"

	"melobox.app/desktop/internal/collection"
)

// How sure a match is. Sure: the same artist and title. Loose: equal only once version words
// ("Remastered 2011", "Radio Edit", "feat. …") are dropped: the file may be another version.
const (
	Sure  = "sure"
	Loose = "loose"
)

// Match is one playlist entry paired with a track of the collection ("" when there is no file).
type Match struct {
	TrackID string `json:"trackId,omitempty"`
	How     string `json:"how,omitempty"`
}

var (
	// " - Remastered 2011", " - Radio Edit", " - Live at …", " - 2009 Remaster"
	dashTail = regexp.MustCompile(`(?i)\s+-\s+.*\b(remaster(ed)?|version|edit|mix|live|mono|stereo|acoustic|demo|bonus|deluxe|single|instrumental)\b.*$`)
	// "(feat. X)", "[Remastered]", "(Live)", "(2011 Remaster)"
	bracket = regexp.MustCompile(`(?i)\s*[(\[][^)\]]*\b(feat|ft|with|remaster(ed)?|version|edit|mix|live|mono|stereo|acoustic|demo|bonus|deluxe|single|instrumental)\b[^)\]]*[)\]]`)
	feat    = regexp.MustCompile(`(?i)\s+(feat\.?|ft\.?|featuring)\s+.*$`)
	// "A, B", "A & B", "A feat. B", "A x B", "A; B", "A / B"
	artistSep = regexp.MustCompile(`(?i)\s*(,|;|/|&|\bx\b|\band\b|\bи\b|\bfeat\.?|\bft\.?|\bfeaturing\b|\bvs\.?)\s*`)
)

// bare is a title without version words.
func bare(title string) string {
	t := dashTail.ReplaceAllString(title, "")
	t = bracket.ReplaceAllString(t, "")
	t = feat.ReplaceAllString(t, "")
	return collection.Norm(t)
}

// artists splits "A feat. B & C" into its names, normalized.
func artists(s string) []string {
	var out []string
	for _, a := range artistSep.Split(s, -1) {
		if n := collection.Norm(a); n != "" {
			out = append(out, n)
		}
	}
	if n := collection.Norm(s); n != "" {
		out = append(out, n)
	}
	return out
}

// Index finds collection tracks by title.
type Index struct {
	byTitle map[string][]int // Norm(title) and bare(title) → tracks
	byFile  map[string]int   // bucket key (in the cloud or the one a PC file gets) → track
	byPath  map[string]int   // lowercase PC path with "/" → track
	byTail  map[string][]int // the last 1–3 parts of the PC path or bucket key, lowercase → tracks
	byID    map[string]int
	tracks  []collection.Track
}

func NewIndex(tracks []collection.Track) *Index {
	ix := &Index{byTitle: map[string][]int{}, byFile: map[string]int{}, byPath: map[string]int{}, byTail: map[string][]int{}, byID: make(map[string]int, len(tracks)), tracks: tracks}
	tail := func(p string, i int) {
		parts := strings.Split(strings.ToLower(strings.ReplaceAll(p, `\`, "/")), "/")
		for n := 1; n <= 3 && n <= len(parts); n++ {
			k := strings.Join(parts[len(parts)-n:], "/")
			if l := ix.byTail[k]; len(l) == 0 || l[len(l)-1] != i {
				ix.byTail[k] = append(l, i)
			}
		}
	}
	for i, t := range tracks {
		ix.byID[t.ID] = i
		if t.PC != nil {
			ix.byFile[t.PC.Key] = i
			ix.byPath[strings.ToLower(strings.ReplaceAll(t.PC.Path, `\`, "/"))] = i
			tail(t.PC.Path, i)
		} else if t.Cloud != nil {
			tail(t.Cloud.Key, i)
		}
		if t.Cloud != nil {
			ix.byFile[t.Cloud.Key] = i
		}
		n, b := collection.Norm(t.Title), bare(t.Title)
		ix.byTitle[n] = append(ix.byTitle[n], i)
		if b != n {
			ix.byTitle[b] = append(ix.byTitle[b], i)
		}
	}
	return ix
}

// Find pairs an entry with the best track of the collection.
func (ix *Index) Find(e Entry) Match {
	if i, ok := ix.byFile[e.File]; ok && e.File != "" {
		return Match{TrackID: ix.tracks[i].ID, How: Sure}
	}
	if e.Title == "" {
		return Match{}
	}
	want := artists(e.Artist)
	same := func(t collection.Track) bool {
		return len(want) == 0 || sameArtist(want, t) // a line of a text playlist may have no artist
	}
	n, b := collection.Norm(e.Title), bare(e.Title)
	best, bestScore, how := -1, -1, ""
	seen := map[int]bool{}
	for _, key := range []string{n, b} {
		for _, i := range ix.byTitle[key] {
			if seen[i] {
				continue
			}
			seen[i] = true
			t := ix.tracks[i]
			if !same(t) {
				continue
			}
			h := Loose
			if collection.Norm(t.Title) == n {
				h = Sure
			} else if bare(t.Title) != b {
				continue
			}
			if s := score(t, e, h); s > bestScore {
				best, bestScore, how = i, s, h
			}
		}
	}
	if best < 0 {
		return Match{}
	}
	return Match{TrackID: ix.tracks[best].ID, How: how}
}

// score prefers an exact title, the same album, a close length and a file the phone can play.
func score(t collection.Track, e Entry, how string) int {
	s := 0
	if how == Sure {
		s += 8
	}
	if e.Album != "" && collection.Norm(t.Album) == collection.Norm(e.Album) {
		s += 4
	}
	if e.DurationMs > 0 && t.DurationMs > 0 {
		d := e.DurationMs - t.DurationMs
		if d < 0 {
			d = -d
		}
		if d <= 3000 {
			s += 2
		}
	}
	if t.Cloud != nil {
		s++
	}
	return s
}

// Key is how two entries of different playlists are told to be the same song (for "no file").
func Key(e Entry) string {
	a := artists(e.Artist)
	first := ""
	if len(a) > 0 {
		first = a[0]
	}
	return first + "\x00" + bare(e.Title)
}

// ChoiceKey is what the user's answer about a song is stored under: its first artist and its full
// title (so "Song" and "Song (Live)" are answered separately).
func ChoiceKey(e Entry) string {
	a := artists(e.Artist)
	first := ""
	if len(a) > 0 {
		first = a[0]
	}
	return first + "\x00" + collection.Norm(e.Title)
}

// "(Remastered 2011)", "[2009 Remaster]", " - Remastered", " - 2011 Remaster"
var (
	remasterBracket = regexp.MustCompile(`(?i)\s*[(\[][^)\]]*\bremaster(ed)?\b[^)\]]*[)\]]`)
	remasterTail    = regexp.MustCompile(`(?i)\s+-\s+[^-]*\bremaster(ed)?\b.*$`)
)

func noRemaster(s string) string {
	return collection.Norm(remasterTail.ReplaceAllString(remasterBracket.ReplaceAllString(s, ""), ""))
}

// SameRecording: a loose match that differs only in "Remastered", on the same album and within two
// seconds — almost always the same recording, so nobody is asked about it.
func SameRecording(t collection.Track, e Entry) bool {
	if e.Album == "" || e.DurationMs <= 0 || t.DurationMs <= 0 {
		return false
	}
	d := e.DurationMs - t.DurationMs
	if d < -2000 || d > 2000 {
		return false
	}
	return noRemaster(t.Title) == noRemaster(e.Title) && noRemaster(t.Album) == noRemaster(e.Album)
}

// Others lists the other tracks of the entry's artist whose title is the same without version
// words: the choice offered after "not it".
func (ix *Index) Others(e Entry, except string) []string {
	want := artists(e.Artist)
	out := []string{}
	seen := map[int]bool{}
	for _, key := range []string{collection.Norm(e.Title), bare(e.Title)} {
		for _, i := range ix.byTitle[key] {
			t := ix.tracks[i]
			if seen[i] || t.ID == except || bare(t.Title) != bare(e.Title) {
				continue
			}
			seen[i] = true
			if len(want) == 0 || sameArtist(want, t) {
				out = append(out, t.ID)
			}
		}
	}
	return out
}

func sameArtist(want []string, t collection.Track) bool {
	for _, a := range append(artists(t.Artist), artists(t.AlbumArtist)...) {
		for _, w := range want {
			if a == w {
				return true
			}
		}
	}
	return false
}

// FileKey is the bucket key that names a track: the cloud's, or the one a PC file gets when uploaded.
func FileKey(t collection.Track) string {
	if t.Cloud != nil {
		return t.Cloud.Key
	}
	if t.PC != nil {
		return t.PC.Key
	}
	return ""
}

// ByFile finds a track by its bucket key.
func (ix *Index) ByFile(key string) (collection.Track, bool) {
	if i, ok := ix.byFile[key]; ok && key != "" {
		return ix.tracks[i], true
	}
	return collection.Track{}, false
}

// Resolve matches an entry the way Apply does: the user's answer first, then the tags; a loose
// match that differs only in "Remastered" on the same album and length counts as sure.
func (ix *Index) Resolve(e Entry, chosen map[string]collection.Choice) Match {
	m := ix.Find(e)
	if x, ok := chosen[ChoiceKey(e)]; ok && e.File == "" {
		if x.File == "" {
			return Match{} // "I don't have it"
		}
		if t, ok := ix.ByFile(x.File); ok {
			return Match{TrackID: t.ID, How: Sure}
		}
		return m // the chosen file is gone: the matching decides again
	}
	if m.How == Loose && SameRecording(ix.tracks[ix.byID[m.TrackID]], e) {
		m.How = Sure
	}
	return m
}
