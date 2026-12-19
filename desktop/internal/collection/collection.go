// Package collection builds one list of all music files: the folder on this computer and every
// storage of the collection. The same file in several places is one track, so every track has
// exactly one state: in the cloud and on the computer, only in the cloud, or only on the computer.
package collection

import (
	"context"
	"io/fs"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"sync"
	"unicode"

	"golang.org/x/text/unicode/norm"

	"melobox.app/desktop/internal/library"
	"melobox.app/desktop/internal/s3"
	"melobox.app/desktop/internal/tags"
)

type State string

const (
	Both      State = "both"
	CloudOnly State = "cloud"
	PCOnly    State = "pc"
	// NoFile: a song of a playlist that is neither on this computer nor in the cloud.
	NoFile State = "none"
)

type PCFile struct {
	Path    string `json:"path"`
	Size    int64  `json:"size"`
	ModTime int64  `json:"-"`
	// Key is where the file goes when uploaded (same rule as the Upload tab).
	Key string `json:"key"`
}

type CloudFile struct {
	Store string `json:"store"` // the storage's code
	Key   string `json:"key"`
	Size  int64  `json:"size"`
	ETag  string `json:"-"`
}

type Track struct {
	ID string `json:"id"`
	tags.Tags
	State State      `json:"state"`
	PC    *PCFile    `json:"pc,omitempty"`
	Cloud *CloudFile `json:"cloud,omitempty"`
	// Copies: the same track in other storages too. It takes their space for nothing; the
	// phone plays Cloud.
	Copies []CloudFile `json:"copies,omitempty"`
	// Differs: same path in both places but a different size (retagged on one side).
	Differs bool `json:"differs,omitempty"`
	// Playlists holds indexes into Collection.Playlists; Unsure marks a match on the title
	// without version words ("Remastered", "Radio Edit"…): it may be another version.
	Playlists []int  `json:"playlists,omitempty"`
	Unsure    bool   `json:"unsure,omitempty"`
	Wanted    string `json:"wanted,omitempty"` // the playlist's "Artist — Title" of an unsure match
}

// Playlist is a playlist added on top of the collection, its songs as track IDs in order.
type Playlist struct {
	ID      string   `json:"id"`
	Name    string   `json:"name"`
	Source  string   `json:"source"`
	Kind    string   `json:"kind,omitempty"`
	Created string   `json:"created,omitempty"`
	Tracks  []string `json:"tracks"`
}

// Cloud is one storage's listing, in the order the storages are tried (the main one first).
type Cloud struct {
	Store   string
	Objects []s3.Object
}

// CloudCount is how many audio files a storage holds.
type CloudCount struct {
	Store string `json:"store"`
	Files int    `json:"files"`
}

type Collection struct {
	Root       string       `json:"root"`
	Clouds     []CloudCount `json:"clouds"`
	PCFiles    int          `json:"pcFiles"`
	CloudFiles int          `json:"cloudFiles"`
	Tracks     []Track      `json:"tracks"`
	Unreadable int          `json:"unreadable"` // files whose tags couldn't be read (names come from the path)
	Playlists  []Playlist   `json:"playlists"`
	SaveError  string       `json:"saveError,omitempty"` // collection.json couldn't be written to the cloud
	// Copies: tracks found in more than one storage, and the bytes their extra copies take.
	Copies      int   `json:"copies"`
	CopiesBytes int64 `json:"copiesBytes"`
	// Unsure: playlist songs paired with a file only loosely (another version?), for the user
	// to check; Choices: the answers already given (kept in collection.json).
	Unsure  []Unsure `json:"unsure"`
	Choices []Choice `json:"choices"`
	// CloudKeys is every object of every storage (store → key), to know which folder covers are
	// already there.
	CloudKeys map[string]map[string]bool `json:"-"`
}

// Choice is the user's answer about a playlist song the program wasn't sure of: it is this file
// (its bucket key, the one it has or gets when uploaded), or there is no file ("").
type Choice struct {
	Song   string `json:"song"` // playlists.ChoiceKey of the song
	Artist string `json:"artist"`
	Title  string `json:"title"`
	File   string `json:"file,omitempty"`
}

// Unsure is a playlist song paired with a file only loosely (the titles differ in version words).
type Unsure struct {
	Song       string `json:"song"` // playlists.ChoiceKey: what an answer is stored under
	Artist     string `json:"artist"`
	Title      string `json:"title"`
	Album      string `json:"album,omitempty"`
	DurationMs int64  `json:"durationMs,omitempty"`
	Playlists  []int  `json:"playlists"` // indexes into Collection.Playlists
	TrackID    string `json:"trackId"`   // the file it was paired with
	// FileKey is that file's bucket key, the value of a "that's it" answer.
	FileKey string `json:"fileKey"`
	// Others: other tracks of the same artist with a close title (other versions).
	Others []string `json:"others"`
}

// Reader reads tags; the real one opens files and makes ranged requests, tests fake it.
type Reader interface {
	PC(path string) (*tags.Tags, error)
	Cloud(ctx context.Context, store, key string, size int64) (*tags.Tags, error)
}

// Progress reports how many files have been read out of how many need reading.
type Progress func(done, total int)

// IsAudio is the phone's list of audio extensions (TagReader.AUDIO_EXTENSIONS).
func IsAudio(name string) bool {
	t := library.TypeOf(name)
	return strings.HasPrefix(t, "audio/")
}

// ListPC walks root for audio files (hidden folders skipped, like the Upload tab).
func ListPC(root string) ([]PCFile, error) {
	prefix := library.PrefixOf(root)
	var out []PCFile
	err := filepath.WalkDir(root, func(path string, d fs.DirEntry, err error) error {
		if err != nil {
			if d != nil && d.IsDir() && path != root {
				return fs.SkipDir
			}
			return err
		}
		if path != root && strings.HasPrefix(d.Name(), ".") {
			if d.IsDir() {
				return fs.SkipDir
			}
			return nil
		}
		if d.IsDir() || !IsAudio(d.Name()) {
			return nil
		}
		info, err := d.Info()
		if err != nil || info.Size() == 0 {
			return nil
		}
		key, err := library.KeyOf(root, prefix, path)
		if err != nil {
			return nil
		}
		out = append(out, PCFile{Path: path, Size: info.Size(), ModTime: info.ModTime().UnixNano(), Key: key})
		return nil
	})
	return out, err
}

// Build merges the computer's files and the storages' objects. Tags come from the cache when the
// file hasn't changed; a file present on the computer is read there, never downloaded.
func Build(ctx context.Context, root string, pc []PCFile, clouds []Cloud, r Reader, cache *Cache, progress Progress) (Collection, error) {
	c := Collection{Root: root, Clouds: []CloudCount{}, CloudKeys: map[string]map[string]bool{}}
	cloud := map[string][]CloudFile{} // key → the file in each storage that has it, in storage order
	for _, cl := range clouds {
		keys := map[string]bool{}
		n := 0
		for _, o := range cl.Objects {
			keys[o.Key] = true
			if IsAudio(o.Key) && !strings.HasPrefix(o.Key, ".melobox") && !strings.HasPrefix(o.Key, "Melobox/") {
				cloud[o.Key] = append(cloud[o.Key], CloudFile{Store: cl.Store, Key: o.Key, Size: o.Size, ETag: o.ETag})
				n++
			}
		}
		c.CloudKeys[cl.Store] = keys
		c.Clouds = append(c.Clouds, CloudCount{Store: cl.Store, Files: n})
		c.CloudFiles += n
	}
	c.PCFiles = len(pc)
	withCopies := func(t *Track, files []CloudFile) {
		first := files[0]
		t.Cloud = &first
		t.Copies = append([]CloudFile(nil), files[1:]...)
	}

	// 1. Same path: the file the Upload tab already put there.
	var tracks []Track
	var pcRest []PCFile
	for _, f := range pc {
		f := f
		if files, ok := cloud[f.Key]; ok {
			t := Track{ID: "p:" + f.Path, State: Both, PC: &f, Differs: files[0].Size != f.Size}
			withCopies(&t, files)
			tracks = append(tracks, t)
			delete(cloud, f.Key)
		} else {
			pcRest = append(pcRest, f)
		}
	}
	for _, f := range pcRest {
		f := f
		tracks = append(tracks, Track{ID: "p:" + f.Path, State: PCOnly, PC: &f})
	}
	keys := make([]string, 0, len(cloud))
	for k := range cloud {
		keys = append(keys, k)
	}
	sort.Strings(keys)
	for _, k := range keys {
		files := cloud[k]
		t := Track{ID: "c:" + files[0].Store + ":" + k, State: CloudOnly}
		withCopies(&t, files)
		tracks = append(tracks, t)
	}

	// 2. Tags for everything (the computer's copy when there is one).
	if err := readAll(ctx, tracks, r, cache, progress, &c.Unreadable); err != nil {
		return c, err
	}

	// 3. The same song under another path (uploaded elsewhere, renamed): one track, by tags.
	tracks = mergeByTags(tracks)
	sort.SliceStable(tracks, func(i, j int) bool { return less(tracks[i], tracks[j]) })
	for _, t := range tracks {
		if len(t.Copies) > 0 {
			c.Copies++
			for _, x := range t.Copies {
				c.CopiesBytes += x.Size
			}
		}
	}
	c.Tracks = tracks
	return c, nil
}

func readAll(ctx context.Context, tracks []Track, r Reader, cache *Cache, progress Progress, unreadable *int) error {
	var todo []int
	for i := range tracks {
		if t, ok := cache.Get(cacheKey(tracks[i])); ok {
			tracks[i].Tags = t
		} else {
			todo = append(todo, i)
		}
	}
	total := len(todo)
	if progress != nil {
		progress(0, total)
	}
	if total == 0 {
		return nil
	}
	jobs := make(chan int)
	var mu sync.Mutex
	var firstErr error
	done := 0
	var wg sync.WaitGroup
	for w := 0; w < 8; w++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for i := range jobs {
				t := &tracks[i]
				var tg *tags.Tags
				var err error
				name := ""
				if t.PC != nil {
					name = t.PC.Key // relative: "Music/Artist/Album/01.flac", no drive letter
					tg, err = r.PC(t.PC.Path)
				} else {
					name = t.Cloud.Key
					tg, err = r.Cloud(ctx, t.Cloud.Store, t.Cloud.Key, t.Cloud.Size)
				}
				mu.Lock()
				if err != nil && ctx.Err() != nil {
					if firstErr == nil {
						firstErr = ctx.Err()
					}
				}
				ok := tg != nil && err == nil
				if !ok {
					*unreadable++
					tg = &tags.Tags{}
				}
				tg.Fill(name)
				t.Tags = *tg
				if ok {
					cache.Put(cacheKey(*t), *tg)
				}
				done++
				if progress != nil && (done%20 == 0 || done == total) {
					progress(done, total)
				}
				mu.Unlock()
			}
		}()
	}
	for _, i := range todo {
		if ctx.Err() != nil {
			break
		}
		jobs <- i
	}
	close(jobs)
	wg.Wait()
	if firstErr == nil && ctx.Err() != nil {
		firstErr = ctx.Err()
	}
	return firstErr
}

func cacheKey(t Track) string {
	if t.PC != nil {
		return "pc|" + t.PC.Path + "|" + strconv.FormatInt(t.PC.Size, 10) + "|" + strconv.FormatInt(t.PC.ModTime, 10)
	}
	return "cloud|" + t.Cloud.Key + "|" + strconv.FormatInt(t.Cloud.Size, 10) + "|" + t.Cloud.ETag
}

// mergeByTags pairs a computer-only track with a cloud-only track that has the same artist,
// album, title (and, when both are known, about the same length), one to one. Then cloud-only
// tracks with the same tags in different storages become one track with copies.
func mergeByTags(tracks []Track) []Track {
	cloudBy := map[string][]int{}
	for i, t := range tracks {
		if t.State == CloudOnly {
			k := Identity(t.Tags)
			cloudBy[k] = append(cloudBy[k], i)
		}
	}
	gone := map[int]bool{}
	for i := range tracks {
		t := &tracks[i]
		if t.State != PCOnly {
			continue
		}
		cands := cloudBy[Identity(t.Tags)]
		for n, j := range cands {
			if gone[j] || !closeLength(t.DurationMs, tracks[j].DurationMs) {
				continue
			}
			cl := *tracks[j].Cloud
			t.Cloud, t.Copies, t.State = &cl, tracks[j].Copies, Both
			gone[j] = true
			cloudBy[Identity(t.Tags)] = append(cands[:n:n], cands[n+1:]...)
			break
		}
	}
	for _, cands := range cloudBy {
		for x, i := range cands {
			if gone[i] {
				continue
			}
			t := &tracks[i]
			for _, j := range cands[x+1:] {
				if gone[j] || !closeLength(t.DurationMs, tracks[j].DurationMs) || hasStore(*t, tracks[j].Cloud.Store) {
					continue
				}
				t.Copies = append(t.Copies, *tracks[j].Cloud)
				t.Copies = append(t.Copies, tracks[j].Copies...)
				gone[j] = true
			}
		}
	}
	out := tracks[:0]
	for i, t := range tracks {
		if !gone[i] {
			out = append(out, t)
		}
	}
	return out
}

// hasStore tells whether the track already has a file in the storage.
func hasStore(t Track, store string) bool {
	if t.Cloud != nil && t.Cloud.Store == store {
		return true
	}
	for _, c := range t.Copies {
		if c.Store == store {
			return true
		}
	}
	return false
}

func closeLength(a, b int64) bool {
	if a == 0 || b == 0 {
		return true
	}
	d := a - b
	return d > -3000 && d < 3000
}

// Identity is a track's comparison key: artist (album artist first), album, title, normalized.
func Identity(t tags.Tags) string {
	artist := t.AlbumArtist
	if artist == "" {
		artist = t.Artist
	}
	return Norm(artist) + "\x00" + Norm(t.Album) + "\x00" + Norm(t.Title)
}

// Norm folds case, ё→е, accents and punctuation, so "Kino", "КИНО" and "Кино!" compare equal.
func Norm(s string) string {
	s = norm.NFKD.String(strings.ToLower(s))
	var b strings.Builder
	space := false
	for _, r := range s {
		switch {
		case r == 'ё':
			r = 'е'
		case unicode.Is(unicode.Mn, r):
			continue
		}
		if unicode.IsLetter(r) || unicode.IsDigit(r) {
			if space && b.Len() > 0 {
				b.WriteByte(' ')
			}
			space = false
			b.WriteRune(r)
		} else {
			space = true
		}
	}
	return b.String()
}

func less(a, b Track) bool {
	aa, ba := sortArtist(a), sortArtist(b)
	if aa != ba {
		return aa < ba
	}
	if x, y := Norm(a.Album), Norm(b.Album); x != y {
		return x < y
	}
	if a.Disc != b.Disc {
		return a.Disc < b.Disc
	}
	if a.Track != b.Track {
		return a.Track < b.Track
	}
	return Norm(a.Title) < Norm(b.Title)
}

func sortArtist(t Track) string {
	if t.AlbumArtist != "" {
		return Norm(t.AlbumArtist)
	}
	return Norm(t.Artist)
}
