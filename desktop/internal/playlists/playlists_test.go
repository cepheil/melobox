package playlists

import (
	"archive/zip"
	"bytes"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"melobox.app/desktop/internal/collection"
)

const playlist1 = `{"playlists":[
 {"name":"Лето 2025","lastModifiedDate":"2025-08-01","items":[
  {"track":{"trackName":"Paranoid Android - Remastered","artistName":"Radiohead","albumName":"OK Computer","trackUri":"spotify:track:1"},"episode":null,"localTrack":null,"audiobook":null,"addedDate":"2025-06-01"},
  {"track":{"trackName":"Glory Box","artistName":"Portishead","albumName":"Dummy","trackUri":"spotify:track:2"},"episode":null,"localTrack":null},
  {"track":null,"episode":{"episodeName":"Podcast"},"localTrack":null},
  {"track":null,"episode":null,"localTrack":{"uri":"spotify:local:Local+Artist:Tapes:Demo+%26+Song:187"}}
 ]},
 {"name":"Empty","items":[]}
]}`

const library = `{"tracks":[{"artist":"Кино","album":"Группа крови","track":"Группа крови","uri":"spotify:track:3"}],"albums":[],"shows":[]}`

func writeZip(t *testing.T, files map[string]string) string {
	var buf bytes.Buffer
	z := zip.NewWriter(&buf)
	for name, body := range files {
		w, _ := z.Create(name)
		w.Write([]byte(body))
	}
	z.Close()
	p := filepath.Join(t.TempDir(), "my_spotify_data.zip")
	os.WriteFile(p, buf.Bytes(), 0o600)
	return p
}

func TestReadSpotifyZip(t *testing.T) {
	p := writeZip(t, map[string]string{
		"Spotify Account Data/Playlist1.json":    playlist1,
		"Spotify Account Data/YourLibrary.json":  library,
		"Spotify Account Data/Userdata.json":     `{"username":"x"}`,
		"Spotify Account Data/Read Me First.pdf": "%PDF",
	})
	pls, err := ReadSpotify(p)
	if err != nil {
		t.Fatal(err)
	}
	if len(pls) != 2 || pls[0].Name != "Лето 2025" || pls[1].Kind != "liked" {
		t.Fatalf("%+v", pls)
	}
	e := pls[0].Entries
	if len(e) != 3 { // the episode is skipped
		t.Fatalf("%+v", e)
	}
	if e[2] != (Entry{Artist: "Local Artist", Title: "Demo & Song", Album: "Tapes", DurationMs: 187000}) {
		t.Errorf("local track %+v", e[2])
	}
	if pls[1].Entries[0] != (Entry{Artist: "Кино", Title: "Группа крови", Album: "Группа крови"}) {
		t.Errorf("liked %+v", pls[1].Entries)
	}
	if pls[0].Source != "spotify" || pls[0].ID != "spotify::Лето 2025" {
		t.Errorf("id %q", pls[0].ID)
	}
}

func TestReadSpotifyFolderAndWrongFile(t *testing.T) {
	dir := t.TempDir()
	os.WriteFile(filepath.Join(dir, "Playlist1.json"), []byte(playlist1), 0o600)
	if pls, err := ReadSpotify(dir); err != nil || len(pls) != 1 {
		t.Fatal(pls, err)
	}
	other := writeZip(t, map[string]string{"photos/a.jpg": "x", "Playlist1.json": `{"something":"else"}`})
	if _, err := ReadSpotify(other); !errors.Is(err, ErrNoPlaylists) {
		t.Errorf("wrong archive: %v", err)
	}
}

func track(id, artist, title, album string, state collection.State) collection.Track {
	t := collection.Track{ID: id, State: state}
	t.Artist, t.Title, t.Album = artist, title, album
	if state != collection.PCOnly {
		t.Cloud = &collection.CloudFile{Key: "Music/" + artist + "/" + album + "/" + title + ".flac"}
	}
	return t
}

func TestMatching(t *testing.T) {
	ix := NewIndex([]collection.Track{
		track("a", "Radiohead", "Paranoid Android", "OK Computer", collection.Both),
		track("b", "Radiohead", "Paranoid Android", "OKNOTOK", collection.Both),
		track("c", "Daft Punk feat. Pharrell Williams", "Get Lucky", "RAM", collection.CloudOnly),
		track("d", "Кино", "Звезда по имени Солнце", "Звезда", collection.PCOnly),
		track("e", "Other", "Creep", "X", collection.Both),
	})
	cases := []struct {
		e   Entry
		id  string
		how string
	}{
		{Entry{Artist: "Radiohead", Title: "Paranoid Android", Album: "OK Computer"}, "a", Sure},
		{Entry{Artist: "Radiohead", Title: "Paranoid Android", Album: "OKNOTOK 1997 2017"}, "a", Sure},
		{Entry{Artist: "radiohead", Title: "Paranoid Android - Remastered 2017", Album: "OKNOTOK"}, "b", Loose},
		{Entry{Artist: "Daft Punk", Title: "Get Lucky (feat. Pharrell Williams)"}, "c", Loose},
		{Entry{Artist: "Pharrell Williams", Title: "Get Lucky"}, "c", Sure},
		{Entry{Artist: "КИНО", Title: "Звезда по имени солнце"}, "d", Sure},
		{Entry{Artist: "Radiohead", Title: "Creep"}, "", ""}, // same title, other artist
		{Entry{Title: "Creep"}, "e", Sure},                   // a text line without an artist
	}
	for _, c := range cases {
		m := ix.Find(c.e)
		if m.TrackID != c.id || m.How != c.how {
			t.Errorf("%+v: got %+v, want %s %s", c.e, m, c.id, c.how)
		}
	}
}

func TestApplyAndTheSharedFormat(t *testing.T) {
	coll := collection.Collection{Tracks: []collection.Track{
		track("p:1", "Radiohead", "Paranoid Android", "OK Computer", collection.Both),
		track("c:2", "Кино", "Группа крови", "Группа крови", collection.CloudOnly),
	}}
	coll.Tracks[0].Cloud.Key = "Music/Radiohead/OK Computer/02 Paranoid Android.mp3"
	coll.Tracks[1].Cloud.Key = "Music/Кино/Группа крови/01 Группа крови.flac"
	coll.Tracks[0].Cloud.Store, coll.Tracks[1].Cloud.Store = "b2second", "r2main01"
	pls, err := ReadSpotify(writeZip(t, map[string]string{"a/Playlist1.json": playlist1, "a/YourLibrary.json": library}))
	if err != nil {
		t.Fatal(err)
	}
	// Liked Songs first, like in the vector.
	pls[0], pls[1] = pls[1], pls[0]
	f := Apply(&coll, pls, nil, time.Date(2026, 12, 16, 12, 0, 0, 0, time.UTC))

	want, err := os.ReadFile("../../../testdata/collection-v1.json")
	if err != nil {
		t.Fatal(err)
	}
	want = bytes.ReplaceAll(want, []byte("\r\n"), []byte("\n"))
	if got := Encode(f); !bytes.Equal(got, want) {
		t.Fatalf("collection.json differs from testdata:\n%s", got)
	}
	if !SameContent(want, f) {
		t.Error("SameContent")
	}
	again, err := Parse(want)
	if err != nil || len(again) != 2 || again[1].Entries[2].DurationMs != 187000 {
		t.Fatal(again, err)
	}

	if len(coll.Tracks) != 4 || coll.Tracks[2].State != collection.NoFile || coll.Tracks[2].Title != "Glory Box" {
		t.Fatalf("no-file tracks: %+v", coll.Tracks)
	}
	if !coll.Tracks[0].Unsure || coll.Tracks[1].Unsure {
		t.Error("unsure marks")
	}
	if len(coll.Playlists) != 2 || strings.Join(coll.Playlists[1].Tracks, ",") != "p:1,"+coll.Tracks[2].ID+","+coll.Tracks[3].ID {
		t.Errorf("playlist view %+v", coll.Playlists)
	}
	if len(coll.Tracks[1].Playlists) != 1 || coll.Tracks[1].Playlists[0] != 0 {
		t.Errorf("track playlists %+v", coll.Tracks[1].Playlists)
	}
}

func TestOneSongMissingFromTwoPlaylistsIsOneTrack(t *testing.T) {
	var coll collection.Collection
	e := Entry{Artist: "Portishead", Title: "Glory Box"}
	Apply(&coll, []Playlist{{ID: "1", Entries: []Entry{e}}, {ID: "2", Entries: []Entry{e, {Artist: "Portishead", Title: "Glory Box - 2014 Remaster"}}}}, nil, time.Now())
	if len(coll.Tracks) != 1 || len(coll.Tracks[0].Playlists) != 2 {
		t.Fatalf("%+v", coll.Tracks)
	}
}

func TestNoPlaylistsIsAnEmptyListNotNull(t *testing.T) {
	coll := collection.Collection{Tracks: []collection.Track{track("a", "A", "B", "C", collection.Both)}}
	Apply(&coll, nil, nil, time.Now())
	b, _ := json.Marshal(coll)
	if !strings.Contains(string(b), `"playlists":[]`) {
		t.Fatalf("%s", b)
	}
}

func TestReplaceKeepsOtherServices(t *testing.T) {
	old := []Playlist{{ID: "s1", Source: "spotify"}, {ID: "m1", Source: "m3u"}}
	got := Replace(old, []Playlist{{ID: "s2", Source: "spotify"}}, "spotify")
	if len(got) != 2 || got[0].ID != "m1" || got[1].ID != "s2" {
		t.Fatal(got)
	}
}

func TestNewerFormatIsNotMisread(t *testing.T) {
	if _, err := Parse([]byte(`{"format":2,"playlists":[]}`)); !errors.Is(err, ErrNewerFormat) {
		t.Fatal(err)
	}
}

func TestOwnPlaylistPointsAtTheExactFile(t *testing.T) {
	// Two files with the same tags: the playlist keeps the one that was chosen.
	a := track("p:a", "Кино", "Кукушка", "Чёрный альбом", collection.PCOnly)
	a.PC = &collection.PCFile{Key: "Music/Кино/1990/Кукушка.flac"}
	b := track("c:b", "Кино", "Кукушка", "Чёрный альбом", collection.CloudOnly)
	now := time.Date(2026, 12, 16, 0, 0, 0, 0, time.UTC)
	p := FromTracks("Мой", []collection.Track{a}, now)
	if p.Source != Own || p.Created != "2026-12-16T00:00:00Z" || p.Entries[0].File != "Music/Кино/1990/Кукушка.flac" {
		t.Fatalf("%+v", p)
	}
	coll := collection.Collection{Tracks: []collection.Track{b, a}}
	f := Apply(&coll, []Playlist{p}, nil, now)
	if coll.Playlists[0].Tracks[0] != "p:a" || f.Playlists[0].Tracks[0].Key != "" || f.Playlists[0].Created != p.Created {
		t.Fatalf("before upload: %+v %+v", coll.Playlists, f.Playlists)
	}
	// Uploaded: the same key is now in the cloud, the phone gets it.
	a.State, a.Cloud = collection.Both, &collection.CloudFile{Key: a.PC.Key}
	coll = collection.Collection{Tracks: []collection.Track{b, a}}
	f = Apply(&coll, []Playlist{p}, nil, now)
	if f.Playlists[0].Tracks[0].Key != a.PC.Key {
		t.Fatalf("after upload: %+v", f.Playlists[0].Tracks[0])
	}
	// Round trip through collection.json keeps the file and the date.
	again, _ := Parse(Encode(f))
	if again[0].Entries[0].File != a.PC.Key || again[0].Created != p.Created {
		t.Fatalf("%+v", again[0])
	}
}

func TestReimportKeepsTheFirstDate(t *testing.T) {
	old := []Playlist{{ID: "spotify::A", Created: "2026-01-01T00:00:00Z"}}
	fresh := []Playlist{{ID: "spotify::A"}, {ID: "spotify::B"}}
	KeepCreated(old, fresh, time.Date(2026, 12, 16, 0, 0, 0, 0, time.UTC))
	if fresh[0].Created != "2026-01-01T00:00:00Z" || fresh[1].Created != "2026-12-16T00:00:00Z" {
		t.Fatal(fresh)
	}
}

func TestM3U8(t *testing.T) {
	a := track("p:a", "Кино", "Кукушка", "Чёрный альбом", collection.Both)
	a.PC = &collection.PCFile{Path: `D:\Music\Кино\Кукушка.flac`}
	a.DurationMs = 400400
	b := track("n:b", "Portishead", "Glory Box", "", collection.NoFile)
	text, found := M3U8("Мой\nплейлист", []collection.Track{a, b})
	want := "#EXTM3U\n#PLAYLIST:Мой плейлист\n#EXTINF:400,Кино - Кукушка\nD:\\Music\\Кино\\Кукушка.flac\n# not on this computer: Portishead - Glory Box\n"
	if text != want || found != 1 {
		t.Fatalf("%q %d", text, found)
	}
}
