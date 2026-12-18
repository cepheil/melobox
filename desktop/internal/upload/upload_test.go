package upload

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"sort"
	"sync"
	"testing"
	"time"

	"melobox.app/desktop/internal/library"
	"melobox.app/desktop/internal/s3"
)

// memBucket keeps objects and multipart uploads in memory; failParts makes part numbers fail.
type memBucket struct {
	mu        sync.Mutex
	objects   map[string][]byte
	uploads   map[string]map[int][]byte
	nextID    int
	failPut   map[string]int // key → failures left
	failParts map[int]bool
	partCalls int
	cancelAt  int // cancel ctx on this UploadPart call (simulates closing mid-file)
	cancel    context.CancelFunc
}

func newMem() *memBucket {
	return &memBucket{objects: map[string][]byte{}, uploads: map[string]map[int][]byte{}, failPut: map[string]int{}, failParts: map[int]bool{}}
}

func (m *memBucket) Put(ctx context.Context, key string, body io.Reader, size int64, ct string) error {
	b, _ := io.ReadAll(body)
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.failPut[key] > 0 {
		m.failPut[key]--
		return errors.New("connection reset")
	}
	m.objects[key] = b
	return nil
}

func (m *memBucket) CreateMultipart(ctx context.Context, key, ct string) (string, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.nextID++
	id := fmt.Sprint("U", m.nextID)
	m.uploads[id] = map[int][]byte{}
	return id, nil
}

func (m *memBucket) UploadPart(ctx context.Context, key, id string, n int, body io.Reader, size int64) (string, error) {
	b, _ := io.ReadAll(body)
	m.mu.Lock()
	defer m.mu.Unlock()
	m.partCalls++
	if m.cancelAt > 0 && m.partCalls == m.cancelAt {
		m.cancel()
		return "", context.Canceled
	}
	if m.failParts[n] {
		delete(m.failParts, n)
		return "", errors.New("timeout")
	}
	m.uploads[id][n] = b
	return fmt.Sprintf(`"%s-%d"`, id, n), nil
}

func (m *memBucket) ListParts(ctx context.Context, key, id string) ([]s3.Part, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	up, ok := m.uploads[id]
	if !ok {
		return nil, errors.New("NoSuchUpload")
	}
	var out []s3.Part
	for n, b := range up {
		out = append(out, s3.Part{Number: n, ETag: fmt.Sprintf(`"%s-%d"`, id, n), Size: int64(len(b))})
	}
	return out, nil
}

func (m *memBucket) CompleteMultipart(ctx context.Context, key, id string, parts []s3.Part) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	var all []byte
	nums := []int{}
	for _, p := range parts {
		nums = append(nums, p.Number)
	}
	if !sort.IntsAreSorted(nums) {
		return errors.New("parts out of order")
	}
	for _, p := range parts {
		all = append(all, m.uploads[id][p.Number]...)
	}
	m.objects[key] = all
	delete(m.uploads, id)
	return nil
}

func (m *memBucket) AbortMultipart(ctx context.Context, key, id string) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	delete(m.uploads, id)
	return nil
}

func files(t *testing.T, sizes map[string]int) (string, []library.Item) {
	root := t.TempDir()
	var items []library.Item
	for name, size := range sizes {
		data := bytes.Repeat([]byte{byte(len(name))}, size)
		for i := range data {
			data[i] = byte(i % 251)
		}
		p := filepath.Join(root, name)
		if err := os.WriteFile(p, data, 0o644); err != nil {
			t.Fatal(err)
		}
		items = append(items, library.Item{Path: p, Key: "Music/" + name, Size: int64(size), Status: library.New, ContentType: "audio/flac"})
	}
	sort.Slice(items, func(i, j int) bool { return items[i].Key < items[j].Key })
	return root, items
}

func quick(s *Session) *Session {
	s.Threshold, s.PartSize = 100, 32
	s.Backoff = func(int) time.Duration { return time.Millisecond }
	return s
}

func check(t *testing.T, m *memBucket, items []library.Item) {
	t.Helper()
	for _, it := range items {
		want, _ := os.ReadFile(it.Path)
		if !bytes.Equal(m.objects[it.Key], want) {
			t.Errorf("%s: %d bytes in the bucket, want %d", it.Key, len(m.objects[it.Key]), len(want))
		}
	}
}

func TestUploadsSmallAndBigFilesAndRetries(t *testing.T) {
	root, items := files(t, map[string]int{"a.flac": 50, "b.flac": 99, "big.flac": 250})
	m := newMem()
	m.failPut["Music/a.flac"] = 2 // two resets, then fine
	m.failParts[3] = true         // one part times out once
	journal := filepath.Join(t.TempDir(), "upload.json")
	s := quick(NewSession(m, root, items, journal))
	p := s.Run(context.Background(), nil)
	if p.State != "done" || p.DoneFiles != 3 || p.SentBytes != p.TotalBytes || len(p.Failed) != 0 {
		t.Fatal(p)
	}
	check(t, m, items)
	if _, err := os.Stat(journal); !os.IsNotExist(err) {
		t.Fatal("journal left after a complete upload")
	}
}

func TestGivesUpAfterRetriesAndRetryFailedWorks(t *testing.T) {
	root, items := files(t, map[string]int{"a.flac": 10, "b.flac": 20})
	m := newMem()
	m.failPut["Music/a.flac"] = 4 // more than 3 retries
	s := quick(NewSession(m, root, items, ""))
	p := s.Run(context.Background(), nil)
	if p.DoneFiles != 1 || len(p.Failed) != 1 || p.Failed[0].Key != "Music/a.flac" {
		t.Fatal(p)
	}
	s.RetryFailed()
	if p = s.Run(context.Background(), nil); p.DoneFiles != 2 || len(p.Failed) != 0 {
		t.Fatal(p)
	}
	check(t, m, items)
}

func TestBigFileContinuesAfterTheProgramIsClosed(t *testing.T) {
	root, items := files(t, map[string]int{"big.flac": 250}) // 8 parts of 32
	m := newMem()
	journal := filepath.Join(t.TempDir(), "upload.json")
	ctx, cancel := context.WithCancel(context.Background())
	m.cancel, m.cancelAt = cancel, 4 // closed while sending part 4
	s := quick(NewSession(m, root, items, journal))
	s.Workers = 1
	if p := s.Run(ctx, nil); p.State != "paused" || p.SentBytes != 3*32 {
		t.Fatal(p)
	}
	j, ok := ReadJournal(journal)
	if !ok || j.Root != root || len(j.Multipart["Music/big.flac"].Parts) != 3 {
		t.Fatal(j, ok)
	}
	// A new session (program started again) picks the parts up from the journal.
	m.cancelAt = 0
	calls := m.partCalls
	s2 := quick(NewSession(m, root, items, journal))
	if p := s2.Run(context.Background(), nil); p.State != "done" || p.DoneFiles != 1 {
		t.Fatal(p)
	}
	if sent := m.partCalls - calls; sent != 5 {
		t.Fatalf("sent %d parts again, want the remaining 5", sent)
	}
	check(t, m, items)
}

func TestChangedFileFailsWithoutRetrying(t *testing.T) {
	root, items := files(t, map[string]int{"a.flac": 10})
	_ = os.WriteFile(items[0].Path, make([]byte, 11), 0o644)
	s := quick(NewSession(newMem(), root, items, ""))
	p := s.Run(context.Background(), nil)
	if len(p.Failed) != 1 || p.Failed[0].Error != errChanged.Error() {
		t.Fatal(p)
	}
}

func TestStopAbortsUnfinishedParts(t *testing.T) {
	root, items := files(t, map[string]int{"big.flac": 250})
	m := newMem()
	journal := filepath.Join(t.TempDir(), "upload.json")
	ctx, cancel := context.WithCancel(context.Background())
	m.cancel, m.cancelAt = cancel, 2
	s := quick(NewSession(m, root, items, journal))
	s.Run(ctx, nil)
	s.Abandon(context.Background())
	if len(m.uploads) != 0 {
		t.Fatal("multipart upload left in the bucket")
	}
	if _, ok := ReadJournal(journal); ok {
		t.Fatal("journal left after stop")
	}
}

func TestASelectionIsRememberedForResume(t *testing.T) {
	root, items := files(t, map[string]int{"a.flac": 10, "big.flac": 250})
	m := newMem()
	journal := filepath.Join(t.TempDir(), "upload.json")
	ctx, cancel := context.WithCancel(context.Background())
	m.cancel, m.cancelAt = cancel, 2
	s := quick(NewSession(m, root, items[1:], journal)) // only big.flac was chosen
	s.SetOnly([]string{"Music/big.flac"})
	s.Workers = 1
	s.Run(ctx, nil)
	j, ok := ReadJournal(journal)
	if !ok || len(j.Only) != 1 || j.Only[0] != "Music/big.flac" {
		t.Fatal(j, ok)
	}
	// On resume the folder is compared again; only the selection goes up.
	if got := Selected(items, j.Only); len(got) != 1 || got[0].Key != "Music/big.flac" {
		t.Fatal(got)
	}
	if got := Selected(items, nil); len(got) != 2 {
		t.Fatal(got)
	}
}
