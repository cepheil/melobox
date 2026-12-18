package collection

import (
	"encoding/json"
	"os"
	"sync"

	"melobox.app/desktop/internal/tags"
)

// Cache keeps tags already read, keyed by file and its size/date (computer) or size/ETag (cloud),
// so rebuilding the collection reads only new or changed files.
type Cache struct {
	path string
	mu   sync.Mutex
	old  map[string]tags.Tags
	used map[string]tags.Tags
}

// LoadCache opens the cache file at path (empty if missing or unreadable). path "" keeps it in memory.
func LoadCache(path string) *Cache {
	c := &Cache{path: path, old: map[string]tags.Tags{}, used: map[string]tags.Tags{}}
	if path != "" {
		if b, err := os.ReadFile(path); err == nil {
			_ = json.Unmarshal(b, &c.old)
		}
	}
	return c
}

func (c *Cache) Get(key string) (tags.Tags, bool) {
	c.mu.Lock()
	defer c.mu.Unlock()
	t, ok := c.used[key]
	if !ok {
		t, ok = c.old[key]
	}
	if ok {
		c.used[key] = t
	}
	return t, ok
}

func (c *Cache) Put(key string, t tags.Tags) {
	c.mu.Lock()
	defer c.mu.Unlock()
	c.used[key] = t
}

// Save writes only the entries used by the last build: files that are gone drop out.
func (c *Cache) Save() error {
	if c.path == "" {
		return nil
	}
	c.mu.Lock()
	b, err := json.Marshal(c.used)
	c.mu.Unlock()
	if err != nil {
		return err
	}
	tmp := c.path + ".tmp"
	if err := os.WriteFile(tmp, b, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, c.path)
}
