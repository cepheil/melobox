// Package tags reads what the collection needs from audio files: title, artist, album, track
// number, duration. It mirrors the phone's reader (core/cloud …/tags) but never reads cover art,
// so a cloud file costs a few small ranged requests, not a download.
package tags

import (
	"io"
	"os"
	"sync"
)

// Source is random access to a file that may be remote.
type Source interface {
	Size() int64
	// Read returns up to n bytes from off; fewer only at the end of the file.
	Read(off int64, n int) ([]byte, error)
}

// FileSource reads a local file.
type FileSource struct {
	f    *os.File
	size int64
}

func OpenFile(path string) (*FileSource, error) {
	f, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	st, err := f.Stat()
	if err != nil {
		f.Close()
		return nil, err
	}
	return &FileSource{f: f, size: st.Size()}, nil
}

func (s *FileSource) Close() error { return s.f.Close() }
func (s *FileSource) Size() int64  { return s.size }

func (s *FileSource) Read(off int64, n int) ([]byte, error) {
	if off >= s.size || n <= 0 {
		return nil, nil
	}
	if rest := s.size - off; int64(n) > rest {
		n = int(rest)
	}
	b := make([]byte, n)
	got, err := s.f.ReadAt(b, off)
	if err == io.EOF {
		err = nil
	}
	return b[:got], err
}

// Bytes is a Source over memory (tests, small files).
type Bytes []byte

func (b Bytes) Size() int64 { return int64(len(b)) }
func (b Bytes) Read(off int64, n int) ([]byte, error) {
	if off >= int64(len(b)) || n <= 0 {
		return nil, nil
	}
	end := off + int64(n)
	if end > int64(len(b)) {
		end = int64(len(b))
	}
	return b[off:end], nil
}

// Caching reads a remote file in blocks and keeps them, so the many small reads of a parser
// become a few ranged requests. The first request fetches Prefetch bytes: for most files that
// already holds all the tags. Same strategy as the phone's CachingSource.
type Caching struct {
	size     int64
	Prefetch int
	Block    int
	// Fetch returns bytes start..end inclusive.
	Fetch func(start, end int64) ([]byte, error)

	mu       sync.Mutex
	blocks   map[int64][]byte
	Requests int
}

func NewCaching(size int64, fetch func(start, end int64) ([]byte, error)) *Caching {
	return &Caching{size: size, Prefetch: 256 << 10, Block: 64 << 10, Fetch: fetch, blocks: map[int64][]byte{}}
}

func (c *Caching) Size() int64 { return c.size }

func (c *Caching) Read(off int64, n int) ([]byte, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if off >= c.size || n <= 0 {
		return nil, nil
	}
	end := off + int64(n) // exclusive
	if end > c.size {
		end = c.size
	}
	block := int64(c.Block)
	first, last := off/block, (end-1)/block
	for b := first; b <= last; {
		if _, ok := c.blocks[b]; ok {
			b++
			continue
		}
		wanted := last
		if c.Requests == 0 && b == 0 {
			if pf := (int64(c.Prefetch) - 1) / block; pf > wanted {
				wanted = pf
			}
		}
		runEnd := b
		for runEnd+1 <= wanted {
			if _, ok := c.blocks[runEnd+1]; ok {
				break
			}
			runEnd++
		}
		start := b * block
		stop := (runEnd+1)*block - 1
		if stop > c.size-1 {
			stop = c.size - 1
		}
		data, err := c.Fetch(start, stop)
		if err != nil {
			return nil, err
		}
		c.Requests++
		for i, pos := b, 0; i <= runEnd && pos < len(data); i++ {
			m := int(block)
			if len(data)-pos < m {
				m = len(data) - pos
			}
			c.blocks[i] = data[pos : pos+m]
			pos += m
		}
		b = runEnd + 1
	}
	out := make([]byte, 0, end-off)
	for pos := off; pos < end; {
		bi := pos / block
		chunk, ok := c.blocks[bi]
		if !ok {
			break
		}
		in := int(pos - bi*block)
		if in >= len(chunk) {
			break
		}
		m := len(chunk) - in
		if int64(m) > end-pos {
			m = int(end - pos)
		}
		out = append(out, chunk[in:in+m]...)
		pos += int64(m)
	}
	return out, nil
}
