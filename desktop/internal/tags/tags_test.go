package tags

import (
	"bytes"
	"encoding/binary"
	"testing"
	"unicode/utf16"

	"golang.org/x/text/encoding/charmap"
)

// Synthetic files built byte by byte, the same ones as the phone's TagReaderTest.

type w struct{ bytes.Buffer }

func (b *w) u8(v int)         { b.WriteByte(byte(v)) }
func (b *w) be16(v int)       { b.u8(v >> 8); b.u8(v) }
func (b *w) be24(v int)       { b.u8(v >> 16); b.be16(v) }
func (b *w) be32(v int64)     { b.u8(int(v >> 24)); b.be24(int(v)) }
func (b *w) le32(v int64)     { binary.Write(&b.Buffer, binary.LittleEndian, uint32(v)) }
func (b *w) le64(v int64)     { binary.Write(&b.Buffer, binary.LittleEndian, uint64(v)) }
func (b *w) s(v string)       { b.WriteString(v) }
func (b *w) raw(v []byte)     { b.Write(v) }
func build(f func(*w)) []byte { var b w; f(&b); return b.Bytes() }

func syncsafeBytes(n int) []byte {
	return []byte{byte(n >> 21 & 0x7F), byte(n >> 14 & 0x7F), byte(n >> 7 & 0x7F), byte(n & 0x7F)}
}

func id3Frame(id string, data []byte) []byte {
	return build(func(b *w) { b.s(id); b.be32(int64(len(data))); b.be16(0); b.raw(data) })
}

func mp3(frames [][]byte, audio []byte) []byte {
	body := bytes.Join(frames, nil)
	return build(func(b *w) {
		b.s("ID3")
		b.u8(3)
		b.u8(0)
		b.u8(0)
		b.raw(syncsafeBytes(len(body)))
		b.raw(body)
		b.raw(audio)
	})
}

// One MPEG-1 Layer III 128 kbps 44.1 kHz stereo frame header, optionally with a Xing frame count.
func testFrame(xing int64) []byte {
	return build(func(b *w) {
		b.u8(0xFF)
		b.u8(0xFB)
		b.u8(0x90)
		b.u8(0)
		b.raw(make([]byte, 32))
		if xing > 0 {
			b.s("Xing")
			b.be32(1)
			b.be32(xing)
		}
		b.raw(make([]byte, 200))
	})
}

func utf16le(s string) []byte {
	var out []byte
	for _, u := range utf16.Encode([]rune(s)) {
		out = append(out, byte(u), byte(u>>8))
	}
	return out
}

func eq[T comparable](t *testing.T, name string, want, got T) {
	t.Helper()
	if want != got {
		t.Errorf("%s: want %v, got %v", name, want, got)
	}
}

func TestMp3Id3v23Utf16Cp1251AndXing(t *testing.T) {
	cp, _ := charmap.Windows1251.NewEncoder().Bytes([]byte("Кино"))
	file := mp3([][]byte{
		id3Frame("TIT2", build(func(b *w) { b.u8(1); b.u8(0xFF); b.u8(0xFE); b.raw(utf16le("Группа крови")) })),
		id3Frame("TPE1", append([]byte{0}, cp...)), // Latin-1 by the spec, really Windows-1251
		id3Frame("TALB", append([]byte{3}, []byte("Группа крови")...)),
		id3Frame("TRCK", []byte("\x003/11")),
		id3Frame("TYER", []byte("\x001988")),
		id3Frame("TCON", []byte("\x00(17)Rock")),
		id3Frame("APIC", build(func(b *w) {
			b.u8(0)
			b.s("image/jpeg")
			b.u8(0)
			b.u8(3)
			b.u8(0)
			b.raw([]byte{0xFF, 0xD8, 1, 2})
		})),
	}, testFrame(10000))
	tg, err := Read(Bytes(file))
	if err != nil || tg == nil {
		t.Fatal(err)
	}
	eq(t, "format", "mp3", tg.Format)
	eq(t, "title", "Группа крови", tg.Title)
	eq(t, "artist", "Кино", tg.Artist)
	eq(t, "album", "Группа крови", tg.Album)
	eq(t, "track", 3, tg.Track)
	eq(t, "year", 1988, tg.Year)
	eq(t, "genre", "Rock", tg.Genre)
	eq(t, "duration", int64(261224), tg.DurationMs) // 10000 * 1152 / 44100
}

func TestMp3WithoutXingUsesConstantBitrate(t *testing.T) {
	audio := append(testFrame(0), make([]byte, 160000-236)...)
	tg, _ := Read(Bytes(mp3(nil, audio)))
	eq(t, "duration", int64(10000), tg.DurationMs) // 160000 bytes at 128 kbps
}

// A big cover in front of the text frames is skipped, not downloaded.
func TestMp3CoverIsNotRead(t *testing.T) {
	big := make([]byte, 3<<20)
	file := mp3([][]byte{
		id3Frame("APIC", append([]byte{0, 'i', 'm', 'g', 0, 3, 0}, big...)),
		id3Frame("TIT2", []byte("\x00After the cover")),
	}, testFrame(100))
	fetched := 0
	src := NewCaching(int64(len(file)), func(s, e int64) ([]byte, error) { fetched += int(e - s + 1); return file[s : e+1], nil })
	tg, err := Read(src)
	if err != nil {
		t.Fatal(err)
	}
	eq(t, "title", "After the cover", tg.Title)
	if fetched > 600<<10 {
		t.Errorf("read %d of %d bytes", fetched, len(file))
	}
}

func flacBlock(typ int, last bool, body []byte) []byte {
	return build(func(b *w) {
		h := typ
		if last {
			h |= 0x80
		}
		b.u8(h)
		b.be24(len(body))
		b.raw(body)
	})
}

func vorbisComments(kv ...string) []byte {
	return build(func(b *w) {
		b.le32(3)
		b.s("vnd")
		b.le32(int64(len(kv)))
		for _, s := range kv {
			b.le32(int64(len(s)))
			b.s(s)
		}
	})
}

func TestFlacStreamInfoAndComments(t *testing.T) {
	si := make([]byte, 34)
	total := int64(44100 * 200)
	rate := 44100
	si[10], si[11], si[12] = byte(rate>>12), byte(rate>>4), byte((rate&0xF)<<4)
	si[13] = byte(total >> 32 & 0x0F)
	binary.BigEndian.PutUint32(si[14:], uint32(total))
	file := build(func(b *w) {
		b.s("fLaC")
		b.raw(flacBlock(0, false, si))
		b.raw(flacBlock(4, false, vorbisComments("TITLE=Тишина", "ARTIST=Сад камней", "ALBUMARTIST=Сад камней", "ALBUM=Тишина", "TRACKNUMBER=2", "DISCNUMBER=1", "DATE=2022-03-01")))
		b.raw(flacBlock(6, true, make([]byte, 100)))
		b.raw(make([]byte, 100))
	})
	tg, _ := Read(Bytes(file))
	eq(t, "format", "flac", tg.Format)
	eq(t, "title", "Тишина", tg.Title)
	eq(t, "albumArtist", "Сад камней", tg.AlbumArtist)
	eq(t, "track", 2, tg.Track)
	eq(t, "disc", 1, tg.Disc)
	eq(t, "year", 2022, tg.Year)
	eq(t, "duration", int64(200000), tg.DurationMs)
}

func oggPage(serial, seq, granule int64, packet []byte) []byte {
	return build(func(b *w) {
		b.s("OggS")
		b.u8(0)
		b.u8(0)
		b.le64(granule)
		b.le32(serial)
		b.le32(seq)
		b.le32(0)
		var lacing []int
		left := len(packet)
		for left >= 255 {
			lacing = append(lacing, 255)
			left -= 255
		}
		lacing = append(lacing, left)
		b.u8(len(lacing))
		for _, l := range lacing {
			b.u8(l)
		}
		b.raw(packet)
	})
}

func TestOpusTagsAndDurationFromLastPage(t *testing.T) {
	head := build(func(b *w) {
		b.s("OpusHead")
		b.u8(1)
		b.u8(2)
		b.u8(312 & 0xFF)
		b.u8(312 >> 8)
		b.le32(48000)
		b.be16(0)
		b.u8(0)
	})
	tagsPkt := append([]byte("OpusTags"), vorbisComments("TITLE=Ёлка", "ARTIST=Квартал 9")...)
	file := build(func(b *w) {
		b.raw(oggPage(7, 0, 0, head))
		b.raw(oggPage(7, 1, 0, tagsPkt))
		b.raw(oggPage(7, 2, 48000*180+312, make([]byte, 500)))
	})
	tg, _ := Read(Bytes(file))
	eq(t, "format", "opus", tg.Format)
	eq(t, "title", "Ёлка", tg.Title)
	eq(t, "artist", "Квартал 9", tg.Artist)
	eq(t, "duration", int64(180000), tg.DurationMs)
}

func mbox(typ string, body []byte) []byte {
	return build(func(b *w) { b.be32(int64(8 + len(body))); b.s(typ); b.raw(body) })
}
func dataBox(kind int64, v []byte) []byte {
	return mbox("data", build(func(b *w) { b.be32(kind); b.be32(0); b.raw(v) }))
}

func m4a(moovAtEnd bool, mdat int) []byte {
	mvhd := mbox("mvhd", build(func(b *w) {
		b.u8(0)
		b.be24(0)
		b.be32(0)
		b.be32(0)
		b.be32(1000)
		b.be32(240000)
		b.raw(make([]byte, 80))
	}))
	ilst := mbox("ilst", bytes.Join([][]byte{
		mbox("\xA9nam", dataBox(1, []byte("Night Ferry"))),
		mbox("\xA9ART", dataBox(1, []byte("Glass Harbor"))),
		mbox("trkn", dataBox(0, []byte{0, 0, 0, 4, 0, 9, 0, 0})),
		mbox("covr", dataBox(13, make([]byte, 50))),
	}, nil))
	meta := mbox("meta", build(func(b *w) { b.be32(0); b.raw(mbox("hdlr", make([]byte, 25))); b.raw(ilst) }))
	moov := mbox("moov", append(mvhd, mbox("udta", meta)...))
	ftyp := mbox("ftyp", []byte("M4A \x00\x00\x00\x00M4A isom"))
	md := mbox("mdat", make([]byte, mdat))
	if moovAtEnd {
		return bytes.Join([][]byte{ftyp, md, moov}, nil)
	}
	return bytes.Join([][]byte{ftyp, moov, md}, nil)
}

func TestM4aIndexAtTheEndWithoutDownloadingAudio(t *testing.T) {
	file := m4a(true, 3_000_000)
	fetched := 0
	src := NewCaching(int64(len(file)), func(s, e int64) ([]byte, error) { fetched += int(e - s + 1); return file[s : e+1], nil })
	tg, err := Read(src)
	if err != nil {
		t.Fatal(err)
	}
	eq(t, "title", "Night Ferry", tg.Title)
	eq(t, "artist", "Glass Harbor", tg.Artist)
	eq(t, "track", 4, tg.Track)
	eq(t, "duration", int64(240000), tg.DurationMs)
	if fetched >= 600_000 {
		t.Errorf("read %d of %d bytes", fetched, len(file))
	}
	tg2, _ := Read(Bytes(m4a(false, 1000)))
	eq(t, "title at start", "Night Ferry", tg2.Title)
}

func TestWavDuration(t *testing.T) {
	file := build(func(b *w) {
		b.s("RIFF")
		b.le32(0)
		b.s("WAVE")
		b.s("fmt ")
		b.le32(16)
		b.u8(1)
		b.u8(0)
		b.u8(2)
		b.u8(0)
		b.le32(44100)
		b.le32(176400)
		b.u8(4)
		b.u8(0)
		b.u8(16)
		b.u8(0)
		b.s("data")
		b.le32(176400 * 3)
	})
	tg, _ := Read(Bytes(file))
	eq(t, "duration", int64(3000), tg.DurationMs)
}

func TestNotAudio(t *testing.T) {
	tg, err := Read(Bytes("<html>"))
	if tg != nil || err != nil {
		t.Errorf("want nil, got %v %v", tg, err)
	}
}

func TestNamesFromPath(t *testing.T) {
	p := FromPath("Music/Кино/Группа крови/01 - Группа крови.mp3")
	eq(t, "title", "Группа крови", p.Title)
	eq(t, "artist", "Кино", p.Artist)
	eq(t, "album", "Группа крови", p.Album)
	eq(t, "track", 1, p.Track)
	tg := Tags{Title: "Tagged"}
	tg.Fill(`D:\Music\A\B\07_Song.flac`)
	eq(t, "kept", "Tagged", tg.Title)
	eq(t, "artist", "A", tg.Artist)
	eq(t, "track", 7, tg.Track)
}

func TestCachingFetchesPrefetchOnceThenMissingBlocks(t *testing.T) {
	file := make([]byte, 1_000_000)
	for i := range file {
		file[i] = byte(i)
	}
	var ranges [][2]int64
	src := NewCaching(int64(len(file)), func(s, e int64) ([]byte, error) { ranges = append(ranges, [2]int64{s, e}); return file[s : e+1], nil })
	src.Read(0, 10)
	src.Read(100_000, 50) // inside the 256 KB prefetch
	eq(t, "requests", 1, len(ranges))
	tail, _ := src.Read(999_990, 10)
	eq(t, "requests", 2, len(ranges))
	eq(t, "byte", file[999_995], tail[5])
}
