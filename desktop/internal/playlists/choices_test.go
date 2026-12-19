package playlists

import (
	"testing"
	"time"

	"melobox.app/desktop/internal/collection"
)

func remastered() collection.Collection {
	a := track("r", "Radiohead", "Paranoid Android (Remastered)", "OK Computer OKNOTOK", collection.Both)
	a.DurationMs = 387000
	live := track("l", "Radiohead", "Paranoid Android (Live)", "Live", collection.CloudOnly)
	other := track("x", "Portishead", "Paranoid Android (Live)", "Cover", collection.CloudOnly)
	return collection.Collection{Tracks: []collection.Track{a, live, other}}
}

var paranoid = Entry{Artist: "Radiohead", Title: "Paranoid Android", Album: "OK Computer", DurationMs: 383000}

func TestUnsureSongIsListedWithOtherVersions(t *testing.T) {
	coll := remastered()
	Apply(&coll, []Playlist{{ID: "1", Entries: []Entry{paranoid}}, {ID: "2", Entries: []Entry{paranoid}}}, nil, time.Now())
	if len(coll.Unsure) != 1 {
		t.Fatalf("%+v", coll.Unsure)
	}
	u := coll.Unsure[0]
	if u.TrackID == "" || u.FileKey == "" || len(u.Playlists) != 2 || u.Song != ChoiceKey(paranoid) {
		t.Fatalf("%+v", u)
	}
	// Another version by the same artist is offered; the cover by someone else is not.
	if len(u.Others) != 1 || u.Others[0] == u.TrackID {
		t.Fatalf("others %+v", u.Others)
	}
}

func TestOnlyRemasteredOnTheSameAlbumIsNotAsked(t *testing.T) {
	a := track("r", "Radiohead", "Paranoid Android - 2017 Remaster", "OK Computer (Remastered)", collection.Both)
	a.DurationMs = 384000
	coll := collection.Collection{Tracks: []collection.Track{a}}
	Apply(&coll, []Playlist{{ID: "1", Entries: []Entry{paranoid}}}, nil, time.Now())
	if len(coll.Unsure) != 0 || coll.Tracks[0].Unsure || coll.Playlists[0].Tracks[0] != "r" {
		t.Fatalf("%+v %+v", coll.Unsure, coll.Tracks[0])
	}
	// The length is too far off: asked.
	coll.Tracks[0].DurationMs = 400000
	coll.Tracks[0].Unsure = false
	Apply(&coll, []Playlist{{ID: "1", Entries: []Entry{paranoid}}}, nil, time.Now())
	if len(coll.Unsure) != 1 {
		t.Fatal("a different length must be asked about")
	}
}

func TestAnswers(t *testing.T) {
	pls := []Playlist{{ID: "1", Entries: []Entry{paranoid}}}
	song := ChoiceKey(paranoid)

	// That's it.
	coll := remastered()
	f := Apply(&coll, pls, []collection.Choice{{Song: song, File: coll.Tracks[0].Cloud.Key}}, time.Now())
	if len(coll.Unsure) != 0 || coll.Tracks[0].Unsure || coll.Playlists[0].Tracks[0] != "r" || f.Playlists[0].Tracks[0].Key != coll.Tracks[0].Cloud.Key {
		t.Fatalf("yes: %+v", coll.Unsure)
	}
	// Another file.
	coll = remastered()
	Apply(&coll, pls, []collection.Choice{{Song: song, File: coll.Tracks[1].Cloud.Key}}, time.Now())
	if len(coll.Unsure) != 0 || coll.Playlists[0].Tracks[0] != "l" {
		t.Fatalf("other: %+v", coll.Playlists)
	}
	// I don't have it.
	coll = remastered()
	f = Apply(&coll, pls, []collection.Choice{{Song: song}}, time.Now())
	last := coll.Tracks[len(coll.Tracks)-1]
	if len(coll.Unsure) != 0 || last.State != collection.NoFile || coll.Playlists[0].Tracks[0] != last.ID || f.Playlists[0].Tracks[0].Key != "" {
		t.Fatalf("no file: %+v", coll.Tracks)
	}
	// The chosen file is gone: matched (and asked) again.
	coll = remastered()
	Apply(&coll, pls, []collection.Choice{{Song: song, File: "Music/gone.flac"}}, time.Now())
	if len(coll.Unsure) != 1 {
		t.Fatal("gone file")
	}
	// Answers travel with collection.json.
	coll = remastered()
	ch := Choose(nil, collection.Choice{Song: song, Artist: "Radiohead", Title: "Paranoid Android"})
	ch = Choose(ch, collection.Choice{Song: song, File: "x"})
	if len(ch) != 1 || ch[0].File != "x" {
		t.Fatalf("choose replaces: %+v", ch)
	}
	d, err := ParseDoc(Encode(Apply(&coll, pls, ch, time.Now())))
	if err != nil || len(d.Choices) != 1 || d.Choices[0].File != "x" || len(Unchoose(d.Choices, song)) != 0 {
		t.Fatalf("%+v %v", d, err)
	}
}
