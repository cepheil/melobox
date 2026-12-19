package playlists

import (
	"strings"
	"testing"
	"time"

	"golang.org/x/text/encoding/charmap"

	"melobox.app/desktop/internal/collection"
)

func TestDecode(t *testing.T) {
	cp, _ := charmap.Windows1251.NewEncoder().String("Кино — Кукушка")
	for name, b := range map[string][]byte{
		"utf8":     []byte("Кино — Кукушка"),
		"utf8 bom": append([]byte{0xEF, 0xBB, 0xBF}, "Кино — Кукушка"...),
		"utf16le":  {0xFF, 0xFE, 0x1A, 0x04, 0x38, 0x04, 0x3D, 0x04, 0x3E, 0x04, ' ', 0, 0x14, 0x20, ' ', 0, 0x1A, 0x04, 0x43, 0x04, 0x3A, 0x04, 0x43, 0x04, 0x48, 0x04, 0x3A, 0x04, 0x30, 0x04},
		"cp1251":   []byte(cp),
	} {
		if got := Decode(b); got != "Кино — Кукушка" {
			t.Errorf("%s: %q", name, got)
		}
	}
}

func TestArtistTitleAndLines(t *testing.T) {
	lines := Lines("1. Radiohead — Paranoid Android\r\n\r\n02) Portishead - Glory Box (5:06)\n• Кино–Кукушка\n311 - Amber\nExplicit\n- Air - La femme d'argent 7:11\n")
	if len(lines) != 6 || lines[0] != "Radiohead — Paranoid Android" || lines[3] != "311 - Amber" {
		t.Fatalf("%q", lines)
	}
	want := []Entry{
		{Artist: "Radiohead", Title: "Paranoid Android"},
		{Artist: "Portishead", Title: "Glory Box", DurationMs: 306000},
		{Artist: "Кино", Title: "Кукушка"},
		{Artist: "311", Title: "Amber"},
		{},
		{Artist: "Air", Title: "La femme d'argent", DurationMs: 431000},
	}
	for i, l := range lines {
		e, ok := ArtistTitle(l)
		if ok != (want[i].Title != "") || e != want[i] {
			t.Errorf("%q → %+v %v", l, e, ok)
		}
	}
	if Duration("1:02:03") != 3723000 || Duration("252") != 252000 || Duration("4:75") != 0 || Duration("x") != 0 {
		t.Error("duration")
	}
}

func TestParseText(t *testing.T) {
	p := ParseText("Paranoid Android — Radiohead\nне песня\n", "Мой", true)
	e := p.Playlists[0].Entries
	if len(e) != 1 || e[0].Artist != "Radiohead" || len(p.Skipped) != 1 || p.Lines != 2 {
		t.Fatalf("%+v", p)
	}
}

func collectionForPaths() []collection.Track {
	a := track("p:1", "Pixies", "Where Is My Mind?", "Surfer Rosa", collection.PCOnly)
	a.PC = &collection.PCFile{Path: `D:\Music\Pixies\Surfer Rosa\07 Where Is My Mind.flac`, Key: "Music/Pixies/Surfer Rosa/07 Where Is My Mind.flac"}
	b := track("c:2", "Nirvana", "Come As You Are", "Nevermind", collection.CloudOnly)
	b.Cloud.Key = "Music/Nirvana/Nevermind/03 Come As You Are.flac"
	return []collection.Track{a, b}
}

func TestParseM3UFindsFilesByPath(t *testing.T) {
	m3u := "#EXTM3U\r\n#PLAYLIST:Rock 90s\r\n" +
		"#EXTINF:230,Pixies - Where Is My Mind?\r\nD:\\Music\\Pixies\\Surfer Rosa\\07 Where Is My Mind.flac\r\n" +
		// another computer: other drive, same folders
		"#EXTINF:219,Nirvana - Come As You Are\r\nE:\\Музыка\\Nirvana\\Nevermind\\03 Come As You Are.flac\r\n" +
		"F:\\Other\\05 Soundgarden - Black Hole Sun.mp3\r\n" +
		"http://radio.example/stream\r\n" +
		"# not on this computer: Pearl Jam - Black\r\n"
	p := ParseM3U(m3u, "file")
	p.Resolve(NewIndex(collectionForPaths()))
	e := p.Playlists[0].Entries
	if p.Playlists[0].Name != "Rock 90s" || len(e) != 4 || len(p.Skipped) != 1 {
		t.Fatalf("%+v", p)
	}
	if e[0].File != "Music/Pixies/Surfer Rosa/07 Where Is My Mind.flac" || e[1].File != "Music/Nirvana/Nevermind/03 Come As You Are.flac" {
		t.Errorf("paths: %+v %+v", e[0], e[1])
	}
	if e[2].File != "" || e[2].Artist != "Soundgarden" || e[2].Title != "Black Hole Sun" {
		t.Errorf("unknown file: %+v", e[2])
	}
	if e[3].Artist != "Pearl Jam" || e[3].Title != "Black" {
		t.Errorf("comment: %+v", e[3])
	}
}

func TestParseCSV(t *testing.T) {
	exportify := "Track URI,Track Name,Artist Name(s),Album Name,Duration (ms)\n" +
		"spotify:track:1,Teardrop,Massive Attack,Mezzanine,330000\n" +
		"spotify:track:2,\"Glory Box, live\",Portishead,Dummy,306000\n,,,,\n"
	p := ParseCSV(exportify, "night", nil)
	e := p.Playlists[0].Entries
	if p.From != "Exportify" || len(e) != 2 || e[1].Title != "Glory Box, live" || e[0].Artist != "Massive Attack" || e[0].DurationMs != 330000 {
		t.Fatalf("%+v", p)
	}
	// One file with several playlists, ";" and minutes.
	tmm := "Playlist name;Track name;Artist name;Album;Duration\nA;Хочешь?;Земфира;ПММЛ;3:31\nB;Кукушка;Кино;Чёрный альбом;6:38\nA;Black;Pearl Jam;Ten;5:43\n"
	p = ParseCSV(tmm, "x", nil)
	if len(p.Playlists) != 2 || p.Playlists[0].Name != "A" || len(p.Playlists[0].Entries) != 2 || p.Playlists[0].Entries[0].DurationMs != 211000 {
		t.Fatalf("%+v", p)
	}
	// Columns picked by the user; a first line that isn't a header is a song.
	p = ParseCSV("Kino,Kukushka,x\nZemfira,Hochesh,y\n", "x", &Columns{Artist: 1, Title: 0, Album: -1, Duration: -1, File: -1, Playlist: -1})
	if e := p.Playlists[0].Entries; len(e) != 2 || e[0].Artist != "Kukushka" || p.Header[0] != "#1" {
		t.Fatalf("%+v", p)
	}
}

func TestOwnCSVComesBack(t *testing.T) {
	tracks := collectionForPaths()
	tracks[0].DurationMs = 230000
	text := Decode(CSV(tracks))
	if !strings.HasPrefix(text, "Artist,") || !strings.Contains(text, "\r\n") {
		t.Fatalf("%q", text)
	}
	p := ParseCSV(text, "x", nil)
	p.Resolve(NewIndex(tracks))
	e := p.Playlists[0].Entries
	if len(e) != 2 || e[0].File != tracks[0].PC.Key || e[0].DurationMs != 230000 || e[1].Title != "Come As You Are" {
		t.Fatalf("%+v", e)
	}
}

func TestPreviewsCountLikeApply(t *testing.T) {
	coll := remastered()
	ix := NewIndex(coll.Tracks)
	pls := []Playlist{{Name: "x", Entries: []Entry{paranoid, {Artist: "Nobody", Title: "Nothing"}, {Artist: "Radiohead", Title: "Paranoid Android (Live)"}}}}
	v := Previews(ix, pls, nil, 2)
	if v[0].Total != 3 || v[0].Unsure != 1 || v[0].None != 1 || v[0].Found != 1 || len(v[0].Rows) != 2 || v[0].Rows[0].State != "unsure" {
		t.Fatalf("%+v", v)
	}
	v = Previews(ix, pls, []collection.Choice{{Song: ChoiceKey(paranoid), File: coll.Tracks[0].Cloud.Key}}, 2)
	if v[0].Found != 2 || v[0].Unsure != 0 {
		t.Fatalf("answers: %+v", v)
	}
	_ = time.Now
}

func TestFreeName(t *testing.T) {
	have := map[string]bool{"Rock": true, "Rock (2)": true}
	if n := FreeName("Rock", func(s string) bool { return have[s] }); n != "Rock (3)" {
		t.Fatal(n)
	}
}
