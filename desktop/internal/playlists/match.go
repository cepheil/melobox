package playlists

import (
	"regexp"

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
	tracks  []collection.Track
}

func NewIndex(tracks []collection.Track) *Index {
	ix := &Index{byTitle: map[string][]int{}, byFile: map[string]int{}, tracks: tracks}
	for i, t := range tracks {
		if t.PC != nil {
			ix.byFile[t.PC.Key] = i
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
		if len(want) == 0 {
			return true // a line of a text playlist may have no artist
		}
		for _, a := range append(artists(t.Artist), artists(t.AlbumArtist)...) {
			for _, w := range want {
				if a == w {
					return true
				}
			}
		}
		return false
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
