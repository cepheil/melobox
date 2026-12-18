package collection

import (
	"context"
	"errors"

	"melobox.app/desktop/internal/tags"
)

// Ranged is what reading cloud tags needs from s3.Client.
type Ranged interface {
	GetRange(ctx context.Context, key string, start, end int64) ([]byte, error)
}

// Files reads tags from files on this computer and, by ranged requests, from the storages
// (by their codes).
type Files struct{ Storages map[string]Ranged }

func (f Files) PC(path string) (*tags.Tags, error) {
	src, err := tags.OpenFile(path)
	if err != nil {
		return nil, err
	}
	defer src.Close()
	return tags.Read(src)
}

func (f Files) Cloud(ctx context.Context, store, key string, size int64) (*tags.Tags, error) {
	b := f.Storages[store]
	if b == nil {
		return nil, errors.New("no storage " + store)
	}
	src := tags.NewCaching(size, func(start, end int64) ([]byte, error) { return b.GetRange(ctx, key, start, end) })
	return tags.Read(src)
}
