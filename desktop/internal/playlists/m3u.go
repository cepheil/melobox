package playlists

import (
	"fmt"
	"strings"

	"melobox.app/desktop/internal/collection"
)

// M3U8 writes a playlist for players on this computer: the files in the music folder, by full
// path. Songs that aren't on this computer stay as comments, so nothing is lost silently.
// Returns the text and how many songs got a file.
func M3U8(name string, tracks []collection.Track) (string, int) {
	var b strings.Builder
	b.WriteString("#EXTM3U\n")
	b.WriteString("#PLAYLIST:" + oneLine(name) + "\n")
	found := 0
	for _, t := range tracks {
		label := oneLine(strings.TrimPrefix(t.Artist+" - "+t.Title, " - "))
		if t.PC == nil {
			b.WriteString("# not on this computer: " + label + "\n")
			continue
		}
		secs := int64(-1)
		if t.DurationMs > 0 {
			secs = (t.DurationMs + 500) / 1000
		}
		fmt.Fprintf(&b, "#EXTINF:%d,%s\n%s\n", secs, label, t.PC.Path)
		found++
	}
	return b.String(), found
}

func oneLine(s string) string { return strings.Join(strings.Fields(s), " ") }
