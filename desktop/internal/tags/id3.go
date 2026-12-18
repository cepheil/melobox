package tags

import (
	"regexp"
	"strings"
	"unicode"
	"unicode/utf16"
)

const maxTag = 8 << 20

// id3Size is the size of the ID3v2 tag at off including header (and footer), or 0.
func id3Size(src Source, off int64) (int64, error) {
	h, err := src.Read(off, 10)
	if err != nil || len(h) < 10 || string(h[:3]) != "ID3" {
		return 0, err
	}
	footer := int64(0)
	if h[3] == 4 && h[5]&0x10 != 0 {
		footer = 10
	}
	return 10 + int64(syncsafe(h, 6)) + footer, nil
}

func readID3(src Source) (*Tags, error) {
	size, err := id3Size(src, 0)
	if err != nil {
		return nil, err
	}
	t := &Tags{Format: "mp3"}
	if size > 0 {
		if err := readID3Frames(src, size, t); err != nil {
			return nil, err
		}
	}
	d, err := mpegDuration(src, size)
	if err != nil {
		return nil, err
	}
	t.DurationMs = d
	return t, nil
}

// readID3Frames walks the frames by their headers and reads only text frames: a cover picture
// (APIC) is skipped without being read, which matters for files in the cloud.
func readID3Frames(src Source, size int64, t *Tags) error {
	h, err := src.Read(0, 10)
	if err != nil {
		return err
	}
	major, flags := h[3], h[5]
	if size > maxTag {
		size = maxTag
	}
	// ID3v2.3 whole-tag unsynchronisation: frame offsets refer to the decoded bytes, so read it all.
	if major <= 3 && flags&0x80 != 0 {
		tag, err := src.Read(0, int(size))
		if err != nil {
			return err
		}
		body := deunsync(tag[10:])
		return walkFrames(Bytes(body), 0, int64(len(body)), major, flags, t)
	}
	return walkFrames(src, 10, size, major, flags, t)
}

func walkFrames(src Source, p, end int64, major, flags byte, t *Tags) error {
	if flags&0x40 != 0 && major >= 3 { // extended header
		e, err := src.Read(p, 4)
		if err != nil || len(e) < 4 {
			return err
		}
		if major == 4 {
			p += int64(syncsafe(e, 0))
		} else {
			p += u32be(e, 0) + 4
		}
	}
	idLen, headerLen := 4, int64(10)
	if major == 2 {
		idLen, headerLen = 3, 6
	}
	frames := map[string]string{}
	for p+headerLen <= end {
		h, err := src.Read(p, int(headerLen))
		if err != nil {
			return err
		}
		if int64(len(h)) < headerLen {
			break
		}
		id := string(h[:idLen])
		if !validID(id) {
			break
		}
		var size int64
		switch major {
		case 2:
			size = int64(u24be(h, 3))
		case 4:
			size = int64(syncsafe(h, 4))
		default:
			size = u32be(h, 4)
		}
		fflags := 0
		if major >= 3 {
			fflags = u16be(h, 8)
		}
		start := p + headerLen
		if size <= 0 || start+size > end {
			break
		}
		p = start + size
		if !strings.HasPrefix(id, "T") || id == "TXXX" || id == "TXX" {
			continue // pictures, comments, user text: not needed for the collection
		}
		data, err := src.Read(start, int(size))
		if err != nil {
			return err
		}
		if major == 4 {
			if fflags&0x0001 != 0 && len(data) >= 4 {
				data = data[4:]
			}
			if fflags&0x0002 != 0 {
				data = deunsync(data)
			}
		}
		if _, seen := frames[id]; !seen {
			if s, ok := decodeText(data); ok {
				frames[id] = s
			}
		}
	}
	f := func(ids ...string) string {
		for _, id := range ids {
			if v, ok := frames[id]; ok {
				return v
			}
		}
		return ""
	}
	t.Title = clean(f("TIT2", "TT2"))
	t.Artist = clean(f("TPE1", "TP1"))
	t.AlbumArtist = clean(f("TPE2", "TP2"))
	t.Album = clean(f("TALB", "TAL"))
	t.Track = leadingInt(f("TRCK", "TRK"))
	t.Disc = leadingInt(f("TPOS", "TPA"))
	t.Year = year(f("TDRC", "TYER", "TYE", "TDOR", "TORY"))
	t.Genre = genre(f("TCON", "TCO"))
	return nil
}

func validID(id string) bool {
	if id == "" || id[0] == 0 {
		return false
	}
	for _, r := range id {
		if !unicode.IsLetter(r) && !unicode.IsDigit(r) {
			return false
		}
	}
	return true
}

var genreIndex = regexp.MustCompile(`^\(\d+\)`)

// genre: "(17)Rock" → "Rock"; a bare "(17)" or "17" (ID3v1 index) is dropped.
func genre(s string) string {
	t := strings.TrimSpace(genreIndex.ReplaceAllString(clean(s), ""))
	if t == "" || strings.Trim(t, "0123456789") == "" {
		return ""
	}
	return t
}

func deunsync(b []byte) []byte {
	out := make([]byte, 0, len(b))
	for i := 0; i < len(b); i++ {
		out = append(out, b[i])
		if b[i] == 0xFF && i+1 < len(b) && b[i+1] == 0 {
			i++
		}
	}
	return out
}

// decodeText: encoding byte + text; ID3v2.4 may list several values separated by NUL.
func decodeText(d []byte) (string, bool) {
	if len(d) == 0 {
		return "", false
	}
	s := decodeString(d[0], d[1:])
	if i := strings.IndexByte(s, 0); i >= 0 {
		s = s[:i]
	}
	return s, true
}

func decodeString(enc byte, b []byte) string {
	switch enc {
	case 1: // UTF-16 with BOM
		if len(b) >= 2 {
			if b[0] == 0xFE && b[1] == 0xFF {
				return utf16String(b[2:], true)
			}
			if b[0] == 0xFF && b[1] == 0xFE {
				return utf16String(b[2:], false)
			}
		}
		return utf16String(b, false)
	case 2:
		return utf16String(b, true)
	case 3:
		return utf8String(b)
	}
	return latin1OrCp1251(b)
}

func utf16String(b []byte, bigEndian bool) string {
	u := make([]uint16, len(b)/2)
	for i := range u {
		if bigEndian {
			u[i] = uint16(b[2*i])<<8 | uint16(b[2*i+1])
		} else {
			u[i] = uint16(b[2*i+1])<<8 | uint16(b[2*i])
		}
	}
	return string(utf16.Decode(u))
}

// ---- MP3 duration from the first MPEG frame: Xing/Info or VBRI frame count, else CBR ----

var bitratesV1 = []int64{0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320}
var bitratesV2 = []int64{0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160}

func mpegDuration(src Source, audioStart int64) (int64, error) {
	buf, err := src.Read(audioStart, 16<<10)
	if err != nil {
		return 0, err
	}
	for i := 0; i+4 <= len(buf); i++ {
		if buf[i] == 0xFF && buf[i+1]&0xE0 == 0xE0 {
			if d := mpegFrame(buf, i, src.Size()-audioStart-int64(i)); d > 0 {
				return d, nil
			}
		}
	}
	return 0, nil
}

func mpegFrame(b []byte, i int, audioBytes int64) int64 {
	h1, h2, h3 := b[i+1], b[i+2], b[i+3]
	version := (h1 >> 3) & 3 // 3 = MPEG1, 2 = MPEG2, 0 = MPEG2.5
	layer := (h1 >> 1) & 3   // 1 = Layer III
	if version == 1 || layer != 1 {
		return 0
	}
	bitrateIdx, rateIdx := (h2>>4)&0xF, (h2>>2)&3
	if bitrateIdx == 0 || bitrateIdx == 15 || rateIdx == 3 {
		return 0
	}
	mpeg1 := version == 3
	rates := map[byte][3]int64{3: {44100, 48000, 32000}, 2: {22050, 24000, 16000}, 0: {11025, 12000, 8000}}
	sampleRate := rates[version][rateIdx]
	samples := int64(576)
	if mpeg1 {
		samples = 1152
	}
	mono := (h3>>6)&3 == 3
	side := 17
	switch {
	case mpeg1 && !mono:
		side = 32
	case !mpeg1 && mono:
		side = 9
	}
	if x := i + 4 + side; x+12 <= len(b) {
		if tag := string(b[x : x+4]); tag == "Xing" || tag == "Info" {
			if u32be(b, x+4)&1 != 0 {
				if frames := u32be(b, x+8); frames > 0 {
					return frames * samples * 1000 / sampleRate
				}
			}
		}
	}
	if v := i + 4 + 32; v+18 <= len(b) && string(b[v:v+4]) == "VBRI" {
		if frames := u32be(b, v+14); frames > 0 {
			return frames * samples * 1000 / sampleRate
		}
	}
	kbps := bitratesV2[bitrateIdx]
	if mpeg1 {
		kbps = bitratesV1[bitrateIdx]
	}
	if audioBytes > 0 {
		return audioBytes * 8 / kbps
	}
	return 0
}
