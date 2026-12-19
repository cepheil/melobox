package playlists

import (
	"encoding/csv"
	"regexp"
	"strconv"
	"strings"
	"unicode/utf16"
	"unicode/utf8"

	"golang.org/x/text/encoding/charmap"
)

// The text helpers of the list, M3U and CSV import. Plugins get the same ones (mb.text), so a plugin
// reads a list exactly like the built-in import.

// Decode turns a file's bytes into text: UTF-8 (with or without BOM), UTF-16 with a BOM, otherwise
// Windows-1251 (old Russian players and Windows Notepad).
func Decode(b []byte) string {
	switch {
	case len(b) >= 3 && b[0] == 0xEF && b[1] == 0xBB && b[2] == 0xBF:
		return string(b[3:])
	case len(b) >= 2 && (b[0] == 0xFF && b[1] == 0xFE || b[0] == 0xFE && b[1] == 0xFF):
		le := b[0] == 0xFF
		u := make([]uint16, 0, len(b)/2)
		for i := 2; i+1 < len(b); i += 2 {
			if le {
				u = append(u, uint16(b[i])|uint16(b[i+1])<<8)
			} else {
				u = append(u, uint16(b[i])<<8|uint16(b[i+1]))
			}
		}
		return string(utf16.Decode(u))
	case utf8.Valid(b):
		return string(b)
	}
	s, err := charmap.Windows1251.NewDecoder().Bytes(b)
	if err != nil {
		return string(b)
	}
	return string(s)
}

var (
	// "1. ", "01) ", "• ", "* ", "- " at the start of a line ("12 - " is not taken: "311 - Amber").
	numbering = regexp.MustCompile(`^\s*(\d{1,4}[.)]\s+|[•*·▪►-]\s+)`)
	// A length at the end: "4:12", "(4:12)", "1:02:03".
	tailLength = regexp.MustCompile(`\s*[(\[]?\b(\d{1,2}:\d{2}(?::\d{2})?)[)\]]?\s*$`)
	lengthRe   = regexp.MustCompile(`^(?:(\d{1,2}):)?(\d{1,3}):(\d{2})$`)
)

// Lines splits text into lines without blanks, numbering, bullets and surrounding spaces.
func Lines(text string) []string {
	var out []string
	for _, l := range strings.Split(strings.ReplaceAll(text, "\r\n", "\n"), "\n") {
		l = strings.TrimSpace(strings.ReplaceAll(l, "\u00a0", " "))
		l = strings.TrimSpace(numbering.ReplaceAllString(l, ""))
		if l != "" {
			out = append(out, l)
		}
	}
	return out
}

// Duration reads "4:12", "1:02:03" or plain seconds ("252") as milliseconds; 0 when it isn't one.
func Duration(s string) int64 {
	s = strings.TrimSpace(s)
	if m := lengthRe.FindStringSubmatch(s); m != nil {
		h, _ := strconv.Atoi(m[1])
		mi, _ := strconv.Atoi(m[2])
		se, _ := strconv.Atoi(m[3])
		if se >= 60 {
			return 0
		}
		return int64(h*3600+mi*60+se) * 1000
	}
	if n, err := strconv.ParseFloat(s, 64); err == nil && n > 0 && n < 100000 {
		return int64(n * 1000)
	}
	return 0
}

// The separators of "Artist — Title", strongest first: a long or short dash (with or without
// spaces), then a hyphen with spaces around it.
var separators = []string{" — ", " – ", "—", "–", " -- ", " - "}

// ArtistTitle reads "Artist — Title" (a trailing length is taken off); ok is false for a line that
// isn't a song.
func ArtistTitle(line string) (e Entry, ok bool) {
	line = strings.TrimSpace(line)
	if m := tailLength.FindStringSubmatchIndex(line); m != nil {
		if ms := Duration(line[m[2]:m[3]]); ms > 0 && m[0] > 0 {
			e.DurationMs = ms
			line = strings.TrimSpace(line[:m[0]])
		}
	}
	for _, sep := range separators {
		if i := strings.Index(line, sep); i > 0 {
			a, t := strings.TrimSpace(line[:i]), strings.TrimSpace(line[i+len(sep):])
			if a != "" && t != "" {
				e.Artist, e.Title = a, t
				return e, true
			}
		}
	}
	return Entry{}, false
}

// ReadCSV reads rows; delim 0 guesses it from the first line (",", ";" or tab).
func ReadCSV(text string, delim rune) ([][]string, rune) {
	text = strings.TrimPrefix(text, "\ufeff")
	if delim == 0 {
		first, _, _ := strings.Cut(text, "\n")
		delim = ','
		best := strings.Count(first, ",")
		for _, d := range []rune{';', '\t'} {
			if n := strings.Count(first, string(d)); n > best {
				delim, best = d, n
			}
		}
	}
	r := csv.NewReader(strings.NewReader(text))
	r.Comma, r.LazyQuotes, r.FieldsPerRecord = delim, true, -1
	var rows [][]string
	for {
		row, err := r.Read()
		if err != nil {
			if row == nil {
				break
			}
		}
		empty := true
		for _, c := range row {
			if strings.TrimSpace(c) != "" {
				empty = false
				break
			}
		}
		if !empty {
			rows = append(rows, row)
		}
	}
	return rows, delim
}
