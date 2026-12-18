// Package upload sends files to the bucket: a few at a time, retrying network errors, big files
// in parts that survive a pause, a lost connection or the program being closed (the journal).
package upload

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"sort"
	"sync"
	"sync/atomic"
	"time"

	"melobox.app/desktop/internal/library"
	"melobox.app/desktop/internal/s3"
)

// Bucket is what the uploader needs from s3.Client (a fake in tests).
type Bucket interface {
	Put(ctx context.Context, key string, body io.Reader, size int64, contentType string) error
	CreateMultipart(ctx context.Context, key, contentType string) (string, error)
	UploadPart(ctx context.Context, key, uploadID string, n int, body io.Reader, size int64) (string, error)
	ListParts(ctx context.Context, key, uploadID string) ([]s3.Part, error)
	CompleteMultipart(ctx context.Context, key, uploadID string, parts []s3.Part) error
	AbortMultipart(ctx context.Context, key, uploadID string) error
}

const (
	DefaultWorkers   = 4
	DefaultThreshold = 64 << 20 // files from this size go in parts
	DefaultPartSize  = 16 << 20
)

// Journal is kept on disk while an upload is unfinished: which folder, and the parts of big
// files already in the bucket.
type Journal struct {
	Root      string               `json:"root"`
	Store     string               `json:"store,omitempty"` // the storage it goes to (its code)
	Multipart map[string]Multipart `json:"multipart"`
	// Only: the upload was a selection (from the collection), not the whole folder. On resume,
	// only these keys go up.
	Only []string `json:"only,omitempty"`
}

type Multipart struct {
	UploadID string    `json:"uploadId"`
	Size     int64     `json:"size"`
	PartSize int64     `json:"partSize"`
	Parts    []s3.Part `json:"parts"`
}

// ReadJournal returns the unfinished upload left at path, if any.
func ReadJournal(path string) (Journal, bool) {
	b, err := os.ReadFile(path)
	if err != nil {
		return Journal{}, false
	}
	var j Journal
	if json.Unmarshal(b, &j) != nil || j.Root == "" {
		return Journal{}, false
	}
	return j, true
}

// Current is a file being sent right now.
type Current struct {
	Key  string `json:"key"`
	Size int64  `json:"size"`
	Sent int64  `json:"sent"`
}

type Failed struct {
	Key   string `json:"key"`
	Error string `json:"error"`
}

// Progress is what the window shows.
type Progress struct {
	State      string    `json:"state"` // running, paused, done, stopped
	TotalFiles int       `json:"totalFiles"`
	DoneFiles  int       `json:"doneFiles"`
	TotalBytes int64     `json:"totalBytes"`
	SentBytes  int64     `json:"sentBytes"`
	Speed      float64   `json:"speed"` // bytes per second
	Current    []Current `json:"current"`
	Failed     []Failed  `json:"failed"`
}

const (
	pending = iota
	running
	done
	failed
)

// Session uploads one set of files; Run may be called again after a pause or to retry failures.
type Session struct {
	Bucket      Bucket
	Root        string
	JournalPath string
	Workers     int
	Threshold   int64
	PartSize    int64
	Retries     int
	Backoff     func(attempt int) time.Duration

	items  []library.Item
	sent   []atomic.Int64
	mu     sync.Mutex
	state  []int
	errs   map[int]string
	jmu    sync.Mutex
	journ  Journal
	speed  float64
	lastAt time.Time
	lastB  int64
}

func NewSession(b Bucket, root string, items []library.Item, journalPath string) *Session {
	return NewSessionTo(b, "", root, items, journalPath)
}

// NewSessionTo is an upload to the storage store: an unfinished upload of the same folder to
// another storage is not continued (its parts are in that storage).
func NewSessionTo(b Bucket, store, root string, items []library.Item, journalPath string) *Session {
	s := &Session{
		Bucket: b, Root: root, JournalPath: journalPath, items: items,
		Workers: DefaultWorkers, Threshold: DefaultThreshold, PartSize: DefaultPartSize, Retries: 3,
		Backoff: func(a int) time.Duration { return time.Duration(1<<(2*a)) * time.Second }, // 1 s, 4 s, 16 s
		sent:    make([]atomic.Int64, len(items)), state: make([]int, len(items)), errs: map[int]string{},
	}
	if j, ok := ReadJournal(journalPath); ok && j.Root == root && j.Store == store {
		s.journ = j
	}
	if s.journ.Multipart == nil {
		s.journ.Multipart = map[string]Multipart{}
	}
	s.journ.Root, s.journ.Store = root, store
	return s
}

// SetOnly records that this upload is a selection of the folder (see Journal.Only).
func (s *Session) SetOnly(keys []string) {
	s.jmu.Lock()
	s.journ.Only = keys
	s.jmu.Unlock()
}

// Selected keeps the items listed in only; all of them when only is empty.
func Selected(items []library.Item, only []string) []library.Item {
	if len(only) == 0 {
		return items
	}
	want := make(map[string]bool, len(only))
	for _, k := range only {
		want[k] = true
	}
	var out []library.Item
	for _, it := range items {
		if want[it.Key] {
			out = append(out, it)
		}
	}
	return out
}

// RetryFailed puts the failed files back in line for the next Run.
func (s *Session) RetryFailed() {
	s.mu.Lock()
	defer s.mu.Unlock()
	for i, st := range s.state {
		if st == failed {
			s.state[i] = pending
			delete(s.errs, i)
		}
	}
}

// Run uploads every pending file until all are done or ctx is cancelled (pause / stop).
// onProgress is called a few times a second and once at the end.
func (s *Session) Run(ctx context.Context, onProgress func(Progress)) Progress {
	s.saveJournal()
	work := make(chan int)
	var wg sync.WaitGroup
	for w := 0; w < s.Workers; w++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for i := range work {
				s.one(ctx, i)
			}
		}()
	}
	stopTick := make(chan struct{})
	tickDone := make(chan struct{})
	go func() {
		defer close(tickDone)
		t := time.NewTicker(300 * time.Millisecond)
		defer t.Stop()
		for {
			select {
			case <-t.C:
				if onProgress != nil {
					onProgress(s.Progress("running"))
				}
			case <-stopTick:
				return
			}
		}
	}()
feed:
	for i := range s.items {
		s.mu.Lock()
		st := s.state[i]
		s.mu.Unlock()
		if st != pending {
			continue
		}
		select {
		case work <- i:
		case <-ctx.Done():
			break feed
		}
	}
	close(work)
	wg.Wait()
	close(stopTick)
	<-tickDone

	state := "done"
	if ctx.Err() != nil {
		state = "paused"
	}
	p := s.Progress(state)
	if state == "done" && len(p.Failed) == 0 {
		_ = os.Remove(s.JournalPath) // nothing left to continue
	}
	if onProgress != nil {
		onProgress(p)
	}
	return p
}

// Abandon forgets the unfinished parts (the user pressed Stop): the bucket drops them and the
// journal goes away.
func (s *Session) Abandon(ctx context.Context) {
	s.jmu.Lock()
	mps := s.journ.Multipart
	s.journ.Multipart = map[string]Multipart{}
	s.jmu.Unlock()
	for key, mp := range mps {
		_ = s.Bucket.AbortMultipart(ctx, key, mp.UploadID)
	}
	_ = os.Remove(s.JournalPath)
}

// Progress is a snapshot; speed is smoothed over the calls.
func (s *Session) Progress(state string) Progress {
	s.mu.Lock()
	defer s.mu.Unlock()
	p := Progress{State: state, TotalFiles: len(s.items), Current: []Current{}, Failed: []Failed{}}
	for i, it := range s.items {
		p.TotalBytes += it.Size
		sent := s.sent[i].Load()
		p.SentBytes += sent
		switch s.state[i] {
		case done:
			p.DoneFiles++
		case running:
			p.Current = append(p.Current, Current{Key: it.Key, Size: it.Size, Sent: sent})
		case failed:
			p.Failed = append(p.Failed, Failed{Key: it.Key, Error: s.errs[i]})
		}
	}
	now := time.Now()
	if !s.lastAt.IsZero() {
		if dt := now.Sub(s.lastAt).Seconds(); dt > 0.05 {
			v := float64(p.SentBytes-s.lastB) / dt
			if v < 0 {
				v = 0
			}
			s.speed = 0.8*s.speed + 0.2*v
			s.lastAt, s.lastB = now, p.SentBytes
		}
	} else {
		s.lastAt, s.lastB = now, p.SentBytes
	}
	if state == "running" {
		p.Speed = s.speed
	}
	return p
}

func (s *Session) setState(i, st int, err string) {
	s.mu.Lock()
	s.state[i] = st
	if err != "" {
		s.errs[i] = err
	}
	s.mu.Unlock()
}

func (s *Session) one(ctx context.Context, i int) {
	s.setState(i, running, "")
	var err error
	for attempt := 0; ; attempt++ {
		if s.items[i].Size >= s.Threshold {
			err = s.multipart(ctx, i)
		} else {
			err = s.single(ctx, i)
		}
		if err == nil || ctx.Err() != nil || s3.IsAccessDenied(err) || errors.Is(err, errChanged) || attempt >= s.Retries {
			break
		}
		select {
		case <-time.After(s.Backoff(attempt)):
		case <-ctx.Done():
		}
	}
	switch {
	case err == nil:
		s.sent[i].Store(s.items[i].Size)
		s.setState(i, done, "")
	case ctx.Err() != nil:
		s.sent[i].Store(s.journaled(s.items[i].Key))
		s.setState(i, pending, "")
	default:
		s.sent[i].Store(s.journaled(s.items[i].Key))
		s.setState(i, failed, err.Error())
	}
}

var errChanged = errors.New("the file changed on disk")

// counter adds what is read to the file's sent bytes.
type counter struct {
	r io.Reader
	n *atomic.Int64
}

func (c counter) Read(p []byte) (int, error) {
	n, err := c.r.Read(p)
	c.n.Add(int64(n))
	return n, err
}

func (s *Session) open(i int) (*os.File, error) {
	it := s.items[i]
	f, err := os.Open(it.Path)
	if err != nil {
		return nil, err
	}
	if st, err := f.Stat(); err != nil || st.Size() != it.Size {
		f.Close()
		return nil, errChanged
	}
	return f, nil
}

func (s *Session) single(ctx context.Context, i int) error {
	it := s.items[i]
	f, err := s.open(i)
	if err != nil {
		return err
	}
	defer f.Close()
	s.sent[i].Store(0)
	return s.Bucket.Put(ctx, it.Key, counter{f, &s.sent[i]}, it.Size, it.ContentType)
}

func (s *Session) multipart(ctx context.Context, i int) error {
	it := s.items[i]
	f, err := s.open(i)
	if err != nil {
		return err
	}
	defer f.Close()

	mp, err := s.resumeOrStart(ctx, it)
	if err != nil {
		return err
	}
	have := map[int]s3.Part{}
	var base int64
	for _, p := range mp.Parts {
		have[p.Number] = p
		base += p.Size
	}
	count := int((it.Size + mp.PartSize - 1) / mp.PartSize)
	for n := 1; n <= count; n++ {
		if _, ok := have[n]; ok {
			continue
		}
		off := int64(n-1) * mp.PartSize
		size := min(mp.PartSize, it.Size-off)
		var partSent atomic.Int64
		s.sent[i].Store(base)
		stop := make(chan struct{})
		go func() { // the file's progress = parts done + this part so far
			t := time.NewTicker(200 * time.Millisecond)
			defer t.Stop()
			for {
				select {
				case <-t.C:
					s.sent[i].Store(base + partSent.Load())
				case <-stop:
					return
				}
			}
		}()
		etag, err := s.Bucket.UploadPart(ctx, it.Key, mp.UploadID, n, counter{io.NewSectionReader(f, off, size), &partSent}, size)
		close(stop)
		if err != nil {
			return err
		}
		p := s3.Part{Number: n, ETag: etag, Size: size}
		have[n] = p
		base += size
		s.sent[i].Store(base)
		mp.Parts = append(mp.Parts, p)
		s.jmu.Lock()
		s.journ.Multipart[it.Key] = mp
		s.jmu.Unlock()
		s.saveJournal()
	}
	parts := make([]s3.Part, 0, len(have))
	for _, p := range have {
		parts = append(parts, p)
	}
	sort.Slice(parts, func(a, b int) bool { return parts[a].Number < parts[b].Number })
	if err := s.Bucket.CompleteMultipart(ctx, it.Key, mp.UploadID, parts); err != nil {
		return err
	}
	s.jmu.Lock()
	delete(s.journ.Multipart, it.Key)
	s.jmu.Unlock()
	s.saveJournal()
	return nil
}

// resumeOrStart continues the journaled upload of this file if the bucket still has it.
func (s *Session) resumeOrStart(ctx context.Context, it library.Item) (Multipart, error) {
	s.jmu.Lock()
	mp, ok := s.journ.Multipart[it.Key]
	s.jmu.Unlock()
	if ok && mp.Size == it.Size && mp.PartSize > 0 {
		if parts, err := s.Bucket.ListParts(ctx, it.Key, mp.UploadID); err == nil {
			mp.Parts = mp.Parts[:0]
			for _, p := range parts {
				// Only whole parts of the expected size (the last one may be shorter).
				want := min(mp.PartSize, it.Size-int64(p.Number-1)*mp.PartSize)
				if p.Size == want {
					mp.Parts = append(mp.Parts, p)
				}
			}
			return mp, nil
		} else if ctx.Err() != nil {
			return mp, err
		}
		// The bucket forgot it (aborted, expired): start over.
	}
	id, err := s.Bucket.CreateMultipart(ctx, it.Key, it.ContentType)
	if err != nil {
		return Multipart{}, err
	}
	mp = Multipart{UploadID: id, Size: it.Size, PartSize: s.PartSize}
	s.jmu.Lock()
	s.journ.Multipart[it.Key] = mp
	s.jmu.Unlock()
	s.saveJournal()
	return mp, nil
}

// journaled is how much of a big file is already in the bucket.
func (s *Session) journaled(key string) int64 {
	s.jmu.Lock()
	defer s.jmu.Unlock()
	var n int64
	for _, p := range s.journ.Multipart[key].Parts {
		n += p.Size
	}
	return n
}

func (s *Session) saveJournal() {
	if s.JournalPath == "" {
		return
	}
	s.jmu.Lock()
	b, err := json.Marshal(s.journ)
	s.jmu.Unlock()
	if err != nil {
		return
	}
	tmp := s.JournalPath + ".tmp"
	if os.WriteFile(tmp, b, 0o600) == nil {
		_ = os.Rename(tmp, s.JournalPath)
	}
}

// String helps in logs.
func (p Progress) String() string {
	return fmt.Sprintf("%s %d/%d files, %d/%d bytes", p.State, p.DoneFiles, p.TotalFiles, p.SentBytes, p.TotalBytes)
}
