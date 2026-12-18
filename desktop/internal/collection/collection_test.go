package collection

import (
	"context"
	"errors"
	"os"
	"path/filepath"
	"sync"
	"testing"

	"melobox.app/desktop/internal/s3"
	"melobox.app/desktop/internal/tags"
)

// fakeReader returns tags by path or key and counts what was read where.
type fakeReader struct {
	mu        sync.Mutex
	pc, cloud map[string]tags.Tags
	pcReads   []string
	cloudRead []string
}

func (f *fakeReader) PC(path string) (*tags.Tags, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.pcReads = append(f.pcReads, path)
	if t, ok := f.pc[path]; ok {
		return &t, nil
	}
	return nil, errors.New("unreadable")
}

func (f *fakeReader) Cloud(_ context.Context, _, key string, _ int64) (*tags.Tags, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.cloudRead = append(f.cloudRead, key)
	if t, ok := f.cloud[key]; ok {
		return &t, nil
	}
	return nil, errors.New("unreadable")
}

func one(store string, objects []s3.Object) []Cloud { return []Cloud{{Store: store, Objects: objects}} }

func byState(c Collection) map[State][]Track {
	m := map[State][]Track{}
	for _, t := range c.Tracks {
		m[t.State] = append(m[t.State], t)
	}
	return m
}

func TestStatesAndMerging(t *testing.T) {
	root := `D:\Music`
	pc := []PCFile{
		{Path: `D:\Music\Radiohead\OK Computer\01 Airbag.flac`, Size: 100, Key: "Music/Radiohead/OK Computer/01 Airbag.flac"},
		{Path: `D:\Music\Portishead\Dummy\01 Mysterons.flac`, Size: 200, Key: "Music/Portishead/Dummy/01 Mysterons.flac"},
		{Path: `D:\Music\Кино\Группа крови\01.mp3`, Size: 50, Key: "Music/Кино/Группа крови/01.mp3"},
		{Path: `D:\Music\The xx\xx\01 Intro.flac`, Size: 70, Key: "Music/The xx/xx/01 Intro.flac"},
	}
	objects := []s3.Object{
		{Key: "Music/Radiohead/OK Computer/01 Airbag.flac", Size: 100, ETag: "a"},
		{Key: "Music/The xx/xx/01 Intro.flac", Size: 71, ETag: "x"},  // same path, retagged
		{Key: "Старое/Kino - Gruppa krovi.mp3", Size: 50, ETag: "k"}, // same song, another path
		{Key: "M83/Hurry Up/01 Intro.flac", Size: 10, ETag: "m"},     // only in the cloud
		{Key: "M83/Hurry Up/cover.jpg", Size: 5, ETag: "c"},          // not audio
		{Key: ".melobox-write-check", Size: 2},
	}
	r := &fakeReader{
		pc: map[string]tags.Tags{
			pc[0].Path: {Title: "Airbag", Artist: "Radiohead", Album: "OK Computer", Track: 1},
			pc[1].Path: {Title: "Mysterons", Artist: "Portishead", Album: "Dummy", Track: 1},
			pc[2].Path: {Title: "Группа крови", Artist: "Кино", Album: "Группа крови", DurationMs: 285000},
			pc[3].Path: {Title: "Intro", Artist: "The xx", Album: "xx"},
		},
		cloud: map[string]tags.Tags{
			"Старое/Kino - Gruppa krovi.mp3": {Title: "ГРУППА КРОВИ!", Artist: "кино", Album: "Группа Крови", DurationMs: 286500},
			"M83/Hurry Up/01 Intro.flac":     {Title: "Intro", Artist: "M83", Album: "Hurry Up, We're Dreaming"},
		},
	}
	c, err := Build(context.Background(), root, pc, one("music", objects), r, LoadCache(""), nil)
	if err != nil {
		t.Fatal(err)
	}
	s := byState(c)
	if len(s[Both]) != 3 || len(s[PCOnly]) != 1 || len(s[CloudOnly]) != 1 {
		t.Fatalf("both %d, pc %d, cloud %d: %+v", len(s[Both]), len(s[PCOnly]), len(s[CloudOnly]), c.Tracks)
	}
	if s[PCOnly][0].Title != "Mysterons" || s[CloudOnly][0].Artist != "M83" {
		t.Errorf("wrong tracks: %+v %+v", s[PCOnly][0], s[CloudOnly][0])
	}
	for _, tr := range s[Both] {
		switch tr.Title {
		case "Intro":
			if !tr.Differs {
				t.Error("a different size on the same path should be flagged")
			}
		case "Группа крови":
			if tr.Cloud.Key != "Старое/Kino - Gruppa krovi.mp3" {
				t.Errorf("merged with %s", tr.Cloud.Key)
			}
		}
	}
	// Files present in both places under the same path are never read from the cloud.
	for _, k := range r.cloudRead {
		if k == "Music/Radiohead/OK Computer/01 Airbag.flac" || k == "Music/The xx/xx/01 Intro.flac" {
			t.Errorf("read %s from the cloud", k)
		}
	}
	if c.PCFiles != 4 || c.CloudFiles != 4 {
		t.Errorf("files: pc %d cloud %d", c.PCFiles, c.CloudFiles)
	}
	// Sorted by artist: Portishead, Radiohead, The xx, Кино, M83 (latin before cyrillic).
	if c.Tracks[0].Artist != "M83" {
		t.Errorf("first track %s", c.Tracks[0].Artist)
	}
}

func TestLengthKeepsDifferentRecordingsApart(t *testing.T) {
	pc := []PCFile{{Path: `D:\M\a.flac`, Size: 1, Key: "M/a.flac"}}
	objects := []s3.Object{{Key: "x/live.flac", Size: 1}}
	r := &fakeReader{
		pc:    map[string]tags.Tags{pc[0].Path: {Title: "Song", Artist: "A", Album: "B", DurationMs: 200000}},
		cloud: map[string]tags.Tags{"x/live.flac": {Title: "Song", Artist: "A", Album: "B", DurationMs: 260000}},
	}
	c, _ := Build(context.Background(), `D:\M`, pc, one("b", objects), r, LoadCache(""), nil)
	if len(c.Tracks) != 2 {
		t.Errorf("a 1-minute longer version is another track: %+v", c.Tracks)
	}
}

func TestUnreadableFilesGetNamesFromThePath(t *testing.T) {
	objects := []s3.Object{{Key: "Кино/Группа крови/02 - Закрой за мной дверь.mp3", Size: 9}}
	c, _ := Build(context.Background(), `D:\M`, nil, one("b", objects), &fakeReader{}, LoadCache(""), nil)
	tr := c.Tracks[0]
	if tr.Title != "Закрой за мной дверь" || tr.Artist != "Кино" || tr.Track != 2 || c.Unreadable != 1 {
		t.Errorf("%+v, unreadable %d", tr, c.Unreadable)
	}
	// On the computer the names come from the path inside the music folder, not the drive.
	pc := []PCFile{{Path: `D:\Music\A\B\03 Song.flac`, Size: 1, Key: "Music/A/B/03 Song.flac"}}
	c, _ = Build(context.Background(), `D:\Music`, pc, one("b", nil), &fakeReader{}, LoadCache(""), nil)
	if tr := c.Tracks[0]; tr.Artist != "A" || tr.Album != "B" || tr.Title != "Song" {
		t.Errorf("%+v, unreadable %d", tr, c.Unreadable)
	}
}

func TestCacheSkipsUnchangedFiles(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "tags.json")
	pc := []PCFile{{Path: `D:\M\a.flac`, Size: 1, ModTime: 5, Key: "M/a.flac"}}
	objects := []s3.Object{{Key: "c/b.flac", Size: 2, ETag: "e"}}
	r := &fakeReader{
		pc:    map[string]tags.Tags{pc[0].Path: {Title: "A"}},
		cloud: map[string]tags.Tags{"c/b.flac": {Title: "B"}},
	}
	cache := LoadCache(path)
	if _, err := Build(context.Background(), `D:\M`, pc, one("b", objects), r, cache, nil); err != nil {
		t.Fatal(err)
	}
	if err := cache.Save(); err != nil {
		t.Fatal(err)
	}
	r2 := &fakeReader{}
	var totals []int
	c, _ := Build(context.Background(), `D:\M`, pc, one("b", objects), r2, LoadCache(path), func(done, total int) { totals = append(totals, total) })
	titles := map[string]string{}
	for _, tr := range c.Tracks {
		titles[tr.ID] = tr.Title
	}
	if len(r2.pcReads)+len(r2.cloudRead) != 0 || titles["p:"+pc[0].Path] != "A" || titles["c:b:c/b.flac"] != "B" {
		t.Errorf("reread: %v %v; %+v", r2.pcReads, r2.cloudRead, c.Tracks)
	}
	if len(totals) == 0 || totals[0] != 0 {
		t.Errorf("progress totals %v", totals)
	}
	// A changed file (new ETag) is read again.
	objects[0].ETag = "e2"
	r3 := &fakeReader{cloud: map[string]tags.Tags{"c/b.flac": {Title: "B2"}}}
	c, _ = Build(context.Background(), `D:\M`, pc, one("b", objects), r3, LoadCache(path), nil)
	if len(r3.cloudRead) != 1 {
		t.Errorf("changed file not reread: %v", r3.cloudRead)
	}
}

func TestListPCSkipsHiddenAndNonAudio(t *testing.T) {
	root := filepath.Join(t.TempDir(), "Music")
	write := func(rel string, n int) {
		p := filepath.Join(root, rel)
		os.MkdirAll(filepath.Dir(p), 0o755)
		os.WriteFile(p, make([]byte, n), 0o644)
	}
	write("A/B/01.flac", 3)
	write("A/B/cover.jpg", 3)
	write("A/B/empty.mp3", 0)
	write(".trash/x.mp3", 3)
	files, err := ListPC(root)
	if err != nil || len(files) != 1 || files[0].Key != "Music/A/B/01.flac" {
		t.Fatalf("%+v %v", files, err)
	}
}

func TestNorm(t *testing.T) {
	for _, c := range [][2]string{
		{"Ёлка", "елка"}, {"  Beyoncé — Halo!! ", "beyonce halo"}, {"AC/DC", "ac dc"}, {"КИНО", "кино"},
	} {
		if got := Norm(c[0]); got != c[1] {
			t.Errorf("Norm(%q) = %q, want %q", c[0], got, c[1])
		}
	}
}

func TestSeveralStorages(t *testing.T) {
	pc := []PCFile{{Path: `D:\Music\A\B\01 X.flac`, Size: 10, Key: "Music/A/B/01 X.flac"}}
	r2 := []s3.Object{{Key: "Music/A/B/01 X.flac", Size: 10}, {Key: "Music/C/D/01 Y.flac", Size: 20}}
	b2 := []s3.Object{{Key: "Music/A/B/01 X.flac", Size: 10}, {Key: "Other/Y.flac", Size: 21}, {Key: "Music/E/F/01 Z.flac", Size: 5}}
	r := &fakeReader{
		pc: map[string]tags.Tags{pc[0].Path: {Title: "X", Artist: "A", Album: "B"}},
		cloud: map[string]tags.Tags{
			"Music/C/D/01 Y.flac": {Title: "Y", Artist: "C", Album: "D"},
			"Other/Y.flac":        {Title: "Y", Artist: "C", Album: "D"},
			"Music/E/F/01 Z.flac": {Title: "Z", Artist: "E", Album: "F"},
		},
	}
	c, err := Build(context.Background(), `D:\Music`, pc, []Cloud{{Store: "r2", Objects: r2}, {Store: "b2", Objects: b2}}, r, LoadCache(""), nil)
	if err != nil {
		t.Fatal(err)
	}
	by := map[string]Track{}
	for _, tr := range c.Tracks {
		by[tr.Title] = tr
	}
	// The same path in two storages: one track, the main storage's file first.
	if x := by["X"]; x.State != Both || x.Cloud.Store != "r2" || len(x.Copies) != 1 || x.Copies[0].Store != "b2" {
		t.Errorf("X: %+v", x)
	}
	// The same tags under another path in another storage: one track with a copy.
	if y := by["Y"]; y.State != CloudOnly || y.Cloud.Store != "r2" || len(y.Copies) != 1 || y.Copies[0].Key != "Other/Y.flac" {
		t.Errorf("Y: %+v", y)
	}
	if z := by["Z"]; z.Cloud.Store != "b2" || len(z.Copies) != 0 {
		t.Errorf("Z: %+v", z)
	}
	if len(c.Tracks) != 3 || c.Copies != 2 || c.CopiesBytes != 31 || c.CloudFiles != 5 || len(c.Clouds) != 2 || c.Clouds[1].Files != 3 {
		t.Errorf("%d tracks, copies %d (%d bytes), cloud files %d, %+v", len(c.Tracks), c.Copies, c.CopiesBytes, c.CloudFiles, c.Clouds)
	}
	if !c.CloudKeys["b2"]["Other/Y.flac"] || c.CloudKeys["r2"]["Other/Y.flac"] {
		t.Error("CloudKeys per storage")
	}
}
