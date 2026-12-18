package tags

// FLAC: STREAMINFO (duration) and VORBIS_COMMENT; PICTURE blocks are skipped unread.
func readFlac(src Source, start int64) (*Tags, error) {
	t := &Tags{Format: "flac"}
	p := start + 4 // "fLaC"
	for p+4 <= src.Size() {
		h, err := src.Read(p, 4)
		if err != nil {
			return nil, err
		}
		if len(h) < 4 {
			break
		}
		last, typ, n := h[0]&0x80 != 0, h[0]&0x7F, int64(u24be(h, 1))
		p += 4
		switch typ {
		case 0:
			si, err := src.Read(p, int(n))
			if err != nil {
				return nil, err
			}
			if len(si) >= 18 {
				rate := int64(u24be(si, 10) >> 4)
				total := int64(si[13]&0x0F)<<32 | u32be(si, 14)
				if rate > 0 && total > 0 {
					t.DurationMs = total * 1000 / rate
				}
			}
		case 4:
			c, err := src.Read(p, int(n))
			if err != nil {
				return nil, err
			}
			applyVorbis(parseVorbisComments(c, 0), t)
		}
		p += n
		if last {
			break
		}
	}
	return t, nil
}

const maxOggHeaders = 8 << 20

// Ogg Vorbis and Opus: identification and comment packets, duration from the last page.
func readOgg(src Source) (*Tags, error) {
	var packets [][]byte
	var cur []byte
	p, serial, read := int64(0), int64(-1), int64(0)
	for len(packets) < 2 && p+27 <= src.Size() && read < maxOggHeaders {
		h, err := src.Read(p, 27)
		if err != nil {
			return nil, err
		}
		if len(h) < 27 || string(h[:4]) != "OggS" {
			break
		}
		pageSerial := u32le(h, 14)
		segments := int(h[26])
		lacing, err := src.Read(p+27, segments)
		if err != nil {
			return nil, err
		}
		bodyLen := 0
		for _, l := range lacing {
			bodyLen += int(l)
		}
		body, err := src.Read(p+27+int64(segments), bodyLen)
		if err != nil {
			return nil, err
		}
		if serial == -1 {
			serial = pageSerial
		}
		if pageSerial == serial {
			off := 0
			for _, l := range lacing {
				n := int(l)
				end := off + n
				if end > len(body) {
					end = len(body)
				}
				if off < end {
					cur = append(cur, body[off:end]...)
				}
				off += n
				if n < 255 {
					packets = append(packets, cur)
					cur = nil
					if len(packets) == 2 {
						break
					}
				}
			}
		}
		step := int64(27 + segments + bodyLen)
		p += step
		read += step
	}
	if len(packets) == 0 {
		return &Tags{Format: "ogg"}, nil
	}
	id := packets[0]
	opus := len(id) >= 19 && string(id[:8]) == "OpusHead"
	vorbis := len(id) >= 16 && id[0] == 1 && string(id[1:7]) == "vorbis"
	t := &Tags{Format: "ogg"}
	if opus {
		t.Format = "opus"
	}
	if len(packets) > 1 {
		c := packets[1]
		switch {
		case opus && len(c) > 8 && string(c[:8]) == "OpusTags":
			applyVorbis(parseVorbisComments(c, 8), t)
		case vorbis && len(c) > 7 && c[0] == 3:
			applyVorbis(parseVorbisComments(c, 7), t)
		}
	}
	g, err := lastGranule(src, serial)
	if err != nil {
		return nil, err
	}
	switch {
	case g <= 0:
	case opus:
		if d := (g - u16le(id, 10)) * 1000 / 48000; d > 0 {
			t.DurationMs = d
		}
	case vorbis:
		if rate := u32le(id, 12); rate > 0 {
			t.DurationMs = g * 1000 / rate
		}
	}
	return t, nil
}

// lastGranule is the granule position of the stream's last page: the total sample count.
func lastGranule(src Source, serial int64) (int64, error) {
	n := int64(64 << 10)
	if src.Size() < n {
		n = src.Size()
	}
	tail, err := src.Read(src.Size()-n, int(n))
	if err != nil {
		return 0, err
	}
	for i := len(tail) - 27; i >= 0; i-- {
		if tail[i] == 'O' && string(tail[i:i+4]) == "OggS" && u32le(tail, i+14) == serial {
			if g := u64le(tail, i+6); g > 0 {
				return g, nil
			}
		}
	}
	return 0, nil
}

const maxMoov = 16 << 20

// MP4 / M4A: mvhd duration and iTunes ilst items. moov may sit after the audio; top-level boxes
// are walked by their headers, so mdat is never read.
func readMp4(src Source) (*Tags, error) {
	var moov []byte
	for p := int64(0); p+8 <= src.Size(); {
		h, err := src.Read(p, 16)
		if err != nil {
			return nil, err
		}
		if len(h) < 8 {
			break
		}
		size, typ, header := u32be(h, 0), string(h[4:8]), int64(8)
		if size == 1 && len(h) >= 16 {
			size, header = u64be(h, 8), 16
		}
		if size == 0 {
			size = src.Size() - p
		}
		if size < header {
			break
		}
		if typ == "moov" {
			if size <= maxMoov {
				if moov, err = src.Read(p+header, int(size-header)); err != nil {
					return nil, err
				}
			}
			break
		}
		p += size
	}
	t := &Tags{Format: "m4a"}
	if moov == nil {
		return t, nil
	}
	m := moov
	for _, b := range children(m, 0, len(m)) {
		if b.typ != "mvhd" || b.start+28 > b.end {
			continue
		}
		var scale, dur int64
		if m[b.start] == 1 {
			if b.start+32 <= b.end {
				scale, dur = u32be(m, b.start+20), u64be(m, b.start+24)
			}
		} else {
			scale, dur = u32be(m, b.start+12), u32be(m, b.start+16)
		}
		if scale > 0 {
			t.DurationMs = dur * 1000 / scale
		}
	}
	ilst, ok := findIlst(m, 0, len(m))
	if !ok {
		return t, nil
	}
	text := map[string]string{}
	for _, item := range children(m, ilst.start, ilst.end) {
		var data *box
		for _, k := range children(m, item.start, item.end) {
			if k.typ == "data" {
				k := k
				data = &k
				break
			}
		}
		if data == nil {
			continue
		}
		payload := data.start + 8
		n := data.end - payload
		if n <= 0 {
			continue
		}
		switch item.typ {
		case "trkn":
			if n >= 4 {
				t.Track = u16be(m, payload+2)
			}
		case "disk":
			if n >= 4 {
				t.Disc = u16be(m, payload+2)
			}
		case "covr", "----":
		default:
			text[item.typ] = utf8String(m[payload:data.end])
		}
	}
	t.Title = clean(text["©nam"])
	t.Artist = clean(text["©ART"])
	t.AlbumArtist = clean(text["aART"])
	t.Album = clean(text["©alb"])
	t.Year = year(text["©day"])
	t.Genre = clean(text["©gen"])
	return t, nil
}

type box struct {
	typ        string
	start, end int
}

// children lists the boxes directly inside [from, to); start points at the payload.
func children(b []byte, from, to int) []box {
	var out []box
	for p := from; p+8 <= to; {
		size := int(u32be(b, p))
		if size < 8 || p+size > to {
			break
		}
		out = append(out, box{typ: latin1(b[p+4 : p+8]), start: p + 8, end: p + size})
		p += size
	}
	return out
}

// latin1 keeps box names like "©nam" (0xA9) readable.
func latin1(b []byte) string {
	r := make([]rune, len(b))
	for i, c := range b {
		r[i] = rune(c)
	}
	return string(r)
}

// findIlst: ilst lives in moov/udta/meta (meta is a full box: 4 bytes of version/flags first).
func findIlst(b []byte, from, to int) (box, bool) {
	for _, x := range children(b, from, to) {
		switch x.typ {
		case "ilst":
			return x, true
		case "udta", "trak", "mdia":
			if r, ok := findIlst(b, x.start, x.end); ok {
				return r, true
			}
		case "meta":
			if r, ok := findIlst(b, x.start+4, x.end); ok {
				return r, true
			}
		}
	}
	return box{}, false
}

// WAV: duration from the fmt and data chunks; tags in WAV are rare and nonstandard.
func readWav(src Source) (*Tags, error) {
	t := &Tags{Format: "wav"}
	var byteRate int64
	for p := int64(12); p+8 <= src.Size(); {
		h, err := src.Read(p, 16)
		if err != nil {
			return nil, err
		}
		if len(h) < 8 {
			break
		}
		id, size := string(h[:4]), u32le(h, 4)
		if id == "fmt " {
			f, err := src.Read(p+8, 16)
			if err != nil {
				return nil, err
			}
			if len(f) >= 12 {
				byteRate = u32le(f, 8)
			}
		}
		if id == "data" {
			if byteRate > 0 {
				t.DurationMs = size * 1000 / byteRate
			}
			return t, nil
		}
		p += 8 + size + size&1
	}
	return t, nil
}
