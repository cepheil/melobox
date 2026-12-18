package tags

import (
	"encoding/binary"
	"regexp"
	"strconv"
	"strings"
	"unicode/utf8"

	"golang.org/x/text/encoding/charmap"
)

// Tags is what we learn about an audio file. Everything may be missing.
type Tags struct {
	Format      string `json:"format,omitempty"`
	Title       string `json:"title,omitempty"`
	Artist      string `json:"artist,omitempty"`
	AlbumArtist string `json:"albumArtist,omitempty"`
	Album       string `json:"album,omitempty"`
	Track       int    `json:"track,omitempty"`
	Disc        int    `json:"disc,omitempty"`
	Year        int    `json:"year,omitempty"`
	Genre       string `json:"genre,omitempty"`
	DurationMs  int64  `json:"durationMs,omitempty"`
}

// Read picks the reader by the first bytes; nil, nil for files that aren't audio we know.
func Read(src Source) (*Tags, error) {
	head, err := src.Read(0, 12)
	if err != nil {
		return nil, err
	}
	if len(head) < 4 {
		return nil, nil
	}
	magic := string(head[:4])
	switch {
	case magic == "fLaC":
		return readFlac(src, 0)
	case strings.HasPrefix(magic, "ID3"):
		// FLAC files sometimes carry an ID3 tag in front.
		after, err := id3Size(src, 0)
		if err != nil {
			return nil, err
		}
		h, err := src.Read(after, 4)
		if err != nil {
			return nil, err
		}
		if string(h) == "fLaC" {
			return readFlac(src, after)
		}
		return readID3(src)
	case magic == "OggS":
		return readOgg(src)
	case len(head) >= 8 && string(head[4:8]) == "ftyp":
		return readMp4(src)
	case magic == "RIFF" && len(head) >= 12 && string(head[8:12]) == "WAVE":
		return readWav(src)
	case head[0] == 0xFF && head[1]&0xE0 == 0xE0: // MP3 without ID3
		return readID3(src)
	}
	return nil, nil
}

// ---- byte helpers ----

func u16be(b []byte, i int) int   { return int(binary.BigEndian.Uint16(b[i:])) }
func u24be(b []byte, i int) int   { return int(b[i])<<16 | u16be(b, i+1) }
func u32be(b []byte, i int) int64 { return int64(binary.BigEndian.Uint32(b[i:])) }
func u64be(b []byte, i int) int64 { return int64(binary.BigEndian.Uint64(b[i:])) }
func u16le(b []byte, i int) int64 { return int64(binary.LittleEndian.Uint16(b[i:])) }
func u32le(b []byte, i int) int64 { return int64(binary.LittleEndian.Uint32(b[i:])) }
func u64le(b []byte, i int) int64 { return int64(binary.LittleEndian.Uint64(b[i:])) }
func syncsafe(b []byte, i int) int {
	return int(b[i]&0x7F)<<21 | int(b[i+1]&0x7F)<<14 | int(b[i+2]&0x7F)<<7 | int(b[i+3]&0x7F)
}

// ---- text helpers ----

// latin1OrCp1251 decodes single-byte text that claims to be Latin-1. Old Russian taggers wrote
// Windows-1251 there ("Ãðóïïà"); if most high bytes are 1251 Cyrillic letters, decode as 1251.
func latin1OrCp1251(b []byte) string {
	high, cyr := 0, 0
	for _, c := range b {
		if c >= 0x80 {
			high++
			if c >= 0xC0 || c == 0xA8 || c == 0xB8 {
				cyr++
			}
		}
	}
	if high > 0 && cyr*10 >= high*8 {
		s, _ := charmap.Windows1251.NewDecoder().Bytes(b)
		return string(s)
	}
	r := make([]rune, len(b))
	for i, c := range b {
		r[i] = rune(c)
	}
	return string(r)
}

func clean(s string) string { return strings.TrimSpace(strings.ReplaceAll(s, "\x00", " ")) }

// leadingInt: "3/12" → 3.
func leadingInt(s string) int {
	s = strings.TrimSpace(s)
	i := 0
	for i < len(s) && s[i] >= '0' && s[i] <= '9' {
		i++
	}
	n, _ := strconv.Atoi(s[:i])
	if n < 0 {
		return 0
	}
	return n
}

// year: "2001-05-14" → 2001.
func year(s string) int {
	s = strings.TrimSpace(s)
	if len(s) < 4 {
		return 0
	}
	n, err := strconv.Atoi(s[:4])
	if err != nil || n < 1000 || n > 2999 {
		return 0
	}
	return n
}

func utf8String(b []byte) string {
	if utf8.Valid(b) {
		return string(b)
	}
	return strings.ToValidUTF8(string(b), "�")
}

// ---- Vorbis comments (FLAC, Ogg Vorbis, Opus) ----

// parseVorbisComments reads [vendor len][vendor][count][len][KEY=value]..., little-endian.
func parseVorbisComments(b []byte, p int) [][2]string {
	if p+4 > len(b) {
		return nil
	}
	p += 4 + int(u32le(b, p))
	if p+4 > len(b) || p < 0 {
		return nil
	}
	count := int(u32le(b, p))
	p += 4
	var out [][2]string
	for i := 0; i < count && i < 10000; i++ {
		if p+4 > len(b) {
			break
		}
		n := int(u32le(b, p))
		p += 4
		if n < 0 || p+n > len(b) {
			break
		}
		s := utf8String(b[p : p+n])
		p += n
		if eq := strings.IndexByte(s, '='); eq > 0 {
			out = append(out, [2]string{s[:eq], s[eq+1:]})
		}
	}
	return out
}

func applyVorbis(c [][2]string, t *Tags) {
	get := func(keys ...string) string {
		for _, k := range keys {
			for _, kv := range c {
				if strings.EqualFold(kv[0], k) {
					return kv[1]
				}
			}
		}
		return ""
	}
	t.Title = clean(get("TITLE"))
	t.Artist = clean(get("ARTIST"))
	t.AlbumArtist = clean(get("ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST"))
	t.Album = clean(get("ALBUM"))
	t.Track = leadingInt(get("TRACKNUMBER", "TRACK"))
	t.Disc = leadingInt(get("DISCNUMBER", "DISC"))
	t.Year = year(get("DATE", "YEAR", "ORIGINALDATE"))
	t.Genre = clean(get("GENRE"))
}

// ---- names from the path when tags are missing ----

var leadingNumber = regexp.MustCompile(`^(\d{1,3})\s*(?:[-._)]\s*|\s+)(.+)$`)

// FromPath guesses names from a key or path: Artist/Album/NN - Title.ext (the phone's PathNames).
func FromPath(key string) Tags {
	var parts []string
	for _, p := range strings.FieldsFunc(key, func(r rune) bool { return r == '/' || r == '\\' }) {
		if strings.TrimSpace(p) != "" {
			parts = append(parts, p)
		}
	}
	if len(parts) == 0 {
		return Tags{}
	}
	name := parts[len(parts)-1]
	base := name
	if i := strings.LastIndexByte(base, '.'); i > 0 {
		base = base[:i]
	}
	base = strings.TrimSpace(strings.ReplaceAll(base, "_", " "))
	t := Tags{Title: base}
	if t.Title == "" {
		t.Title = name
	}
	if m := leadingNumber.FindStringSubmatch(base); m != nil {
		if title := strings.TrimSpace(m[2]); title != "" {
			t.Title = title
		}
		t.Track, _ = strconv.Atoi(m[1])
	}
	if len(parts) >= 3 {
		t.Artist = parts[len(parts)-3]
	}
	if len(parts) >= 2 {
		t.Album = parts[len(parts)-2]
	}
	return t
}

// Fill takes missing names from the path, as the phone does.
func (t *Tags) Fill(key string) {
	p := FromPath(key)
	if t.Title == "" {
		t.Title = p.Title
	}
	if t.Artist == "" {
		t.Artist = p.Artist
	}
	if t.Album == "" {
		t.Album = p.Album
	}
	if t.Track == 0 {
		t.Track = p.Track
	}
}
