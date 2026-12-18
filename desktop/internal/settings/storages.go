package settings

import (
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"errors"
	"os"
	"strings"

	"melobox.app/desktop/internal/secret"
)

// Storage is one place the collection's music lives in: an S3-compatible bucket or a drive.
type Storage struct {
	Cloud
	ID      string  // short code, the same in collection.json and in the phone's QR
	Name    string  // the owner's label: "R2", "B2"… ("" for a drive: the window names its kind)
	LimitGB float64 // S3 storages don't tell their size: the owner's limit, 0 = none
	Saved   bool    // remembered on this computer (otherwise only until the program closes)
	// Phone is the phone's read-only access for the QR, kept so it isn't typed again: a bucket's
	// read-only key ({"accessKey","secretKey"}) or Yandex's read-only token (JSON). "" = none.
	Phone string
}

// Storages is the owner's collection: its code and name (the phone shows them) and its storages.
// Main keeps the playlists (Melobox/collection.json) and is where uploads go by default.
type Storages struct {
	CollectionID string
	Name         string
	Main         string
	List         []Storage
}

type storedStorage struct {
	ID        string  `json:"id"`
	Name      string  `json:"name"`
	Kind      string  `json:"kind,omitempty"`
	Endpoint  string  `json:"endpoint,omitempty"`
	Bucket    string  `json:"bucket"`
	AccessKey string  `json:"accessKey,omitempty"`
	Secret    string  `json:"secretDpapi"` // base64 of the DPAPI blob
	LimitGB   float64 `json:"limitGB,omitempty"`
	Phone     string  `json:"phoneDpapi,omitempty"` // base64 of the DPAPI blob of Storage.Phone
}

type storedStorages struct {
	CollectionID string          `json:"collectionId"`
	Name         string          `json:"name,omitempty"`
	Main         string          `json:"main,omitempty"`
	Storages     []storedStorage `json:"storages"`
}

const storagesFile = "storages.json"

// NewID is a short random code: 8 characters of [a-z0-9].
func NewID() string {
	const abc = "abcdefghijklmnopqrstuvwxyz0123456789"
	b := make([]byte, 8)
	_, _ = rand.Read(b)
	for i := range b {
		b[i] = abc[int(b[i])%len(abc)]
	}
	return string(b)
}

// Find returns the storage with the code id, or nil.
func (s *Storages) Find(id string) *Storage {
	for i := range s.List {
		if s.List[i].ID == id {
			return &s.List[i]
		}
	}
	return nil
}

// MainStorage is the storage that keeps the playlists, or nil when there is none.
func (s *Storages) MainStorage() *Storage {
	if m := s.Find(s.Main); m != nil {
		return m
	}
	if len(s.List) > 0 {
		return &s.List[0]
	}
	return nil
}

// LoadStorages reads the storages (a storage whose secret can't be decrypted, e.g. under another
// Windows user, is left out). The single connection of earlier versions (cloud.json) becomes the
// first storage and the main one.
func LoadStorages() (Storages, error) {
	p, err := path(storagesFile)
	if err != nil {
		return Storages{}, err
	}
	b, err := os.ReadFile(p)
	if errors.Is(err, os.ErrNotExist) {
		return migrate()
	}
	if err != nil {
		return Storages{}, err
	}
	var st storedStorages
	if err := json.Unmarshal(b, &st); err != nil {
		return Storages{}, err
	}
	s := Storages{CollectionID: st.CollectionID, Name: st.Name, Main: st.Main}
	if s.CollectionID == "" {
		s.CollectionID = NewID()
	}
	for _, x := range st.Storages {
		blob, err := base64.StdEncoding.DecodeString(x.Secret)
		if err != nil {
			continue
		}
		plain, err := secret.Unprotect(blob)
		if err != nil {
			continue
		}
		s.List = append(s.List, Storage{
			Cloud: Cloud{Kind: x.Kind, Endpoint: x.Endpoint, Bucket: x.Bucket, AccessKey: x.AccessKey, SecretKey: string(plain)},
			ID:    x.ID, Name: x.Name, LimitGB: x.LimitGB, Saved: true, Phone: unprotect(x.Phone),
		})
	}
	return s, nil
}

// unprotect opens a stored DPAPI blob; "" when there is none or it can't be read (the phone's
// access is then simply asked for again).
func unprotect(b64 string) string {
	if b64 == "" {
		return ""
	}
	blob, err := base64.StdEncoding.DecodeString(b64)
	if err != nil {
		return ""
	}
	plain, err := secret.Unprotect(blob)
	if err != nil {
		return ""
	}
	return string(plain)
}

func migrate() (Storages, error) {
	s := Storages{CollectionID: NewID()}
	c, ok, err := Load()
	if err != nil || !ok {
		return s, nil // nothing (or nothing readable) to carry over
	}
	st := Storage{Cloud: c, ID: NewID(), Name: DefaultName(c), Saved: true}
	if IsFreeTier(c) {
		st.LimitGB = 10
	}
	s.List, s.Main = []Storage{st}, st.ID
	if err := SaveStorages(s); err != nil {
		return s, err
	}
	_ = Forget()
	return s, nil
}

// SaveStorages writes the collection and its remembered storages.
func SaveStorages(s Storages) error {
	st := storedStorages{CollectionID: s.CollectionID, Name: s.Name, Main: s.Main, Storages: []storedStorage{}}
	for _, x := range s.List {
		if !x.Saved {
			continue
		}
		blob, err := secret.Protect([]byte(x.SecretKey))
		if err != nil {
			return err
		}
		phone := ""
		if x.Phone != "" {
			pb, err := secret.Protect([]byte(x.Phone))
			if err != nil {
				return err
			}
			phone = base64.StdEncoding.EncodeToString(pb)
		}
		st.Storages = append(st.Storages, storedStorage{ID: x.ID, Name: x.Name, Kind: x.Kind, Endpoint: x.Endpoint, Bucket: x.Bucket,
			AccessKey: x.AccessKey, Secret: base64.StdEncoding.EncodeToString(blob), LimitGB: x.LimitGB, Phone: phone})
	}
	b, err := json.MarshalIndent(st, "", "  ")
	if err != nil {
		return err
	}
	p, err := path(storagesFile)
	if err != nil {
		return err
	}
	tmp := p + ".tmp"
	if err := os.WriteFile(tmp, b, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, p)
}

// DefaultName is the label a new bucket gets: "R2", "B2"… A drive gets none: the window shows
// its kind in the window's language.
func DefaultName(c Cloud) string {
	if c.Kind != "" {
		return ""
	}
	h := strings.ToLower(c.Endpoint)
	switch {
	case strings.Contains(h, ".r2.cloudflarestorage.com"):
		return "R2"
	case strings.Contains(h, ".backblazeb2.com"):
		return "B2"
	case strings.Contains(h, "storage.yandexcloud.net"):
		return "Object Storage"
	}
	return c.Bucket
}

// IsFreeTier: R2 and B2 give 10 GB for free, so that is the limit a new one starts with.
func IsFreeTier(c Cloud) bool {
	n := DefaultName(c)
	return c.Kind == "" && (n == "R2" || n == "B2")
}
