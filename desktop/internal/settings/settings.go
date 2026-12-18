// Package settings stores the cloud connection in %APPDATA%\Melobox\cloud.json. The secret is
// kept only as a DPAPI blob (see package secret), never in plain text.
package settings

import (
	"encoding/base64"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"

	"melobox.app/desktop/internal/secret"
)

// Kinds of cloud. An S3-compatible bucket (R2, B2…) is the default ("").
const (
	YandexDisk  = "yadisk"
	GoogleDrive = "gdrive"
	OneDrive    = "onedrive"
)

// Cloud is a connection with a key that can write. For Yandex Disk SecretKey holds the OAuth
// token (JSON of yadisk.Token) and Bucket the account's login, shown in the window.
type Cloud struct {
	Kind      string `json:"kind,omitempty"`
	Endpoint  string `json:"endpoint"`
	Bucket    string `json:"bucket"`
	AccessKey string `json:"accessKey"`
	SecretKey string `json:"-"`
}

type stored struct {
	Kind      string `json:"kind,omitempty"`
	Endpoint  string `json:"endpoint"`
	Bucket    string `json:"bucket"`
	AccessKey string `json:"accessKey"`
	Secret    string `json:"secretDpapi"` // base64 of the DPAPI blob
}

// Dir is the program's folder in %APPDATA%; tests point it elsewhere.
var Dir = func() (string, error) {
	base, err := os.UserConfigDir()
	if err != nil {
		return "", err
	}
	return filepath.Join(base, "Melobox"), nil
}

func path(name string) (string, error) {
	d, err := Dir()
	if err != nil {
		return "", err
	}
	if err := os.MkdirAll(d, 0o700); err != nil {
		return "", err
	}
	return filepath.Join(d, name), nil
}

// Path of a file in the program's folder (the upload journal lives there too).
func Path(name string) (string, error) { return path(name) }

// Load returns the saved connection, or ok=false if none.
func Load() (c Cloud, ok bool, err error) {
	p, err := path("cloud.json")
	if err != nil {
		return c, false, err
	}
	b, err := os.ReadFile(p)
	if errors.Is(err, os.ErrNotExist) {
		return c, false, nil
	}
	if err != nil {
		return c, false, err
	}
	var s stored
	if err := json.Unmarshal(b, &s); err != nil {
		return c, false, err
	}
	blob, err := base64.StdEncoding.DecodeString(s.Secret)
	if err != nil {
		return c, false, err
	}
	plain, err := secret.Unprotect(blob)
	if err != nil {
		return c, false, err // another Windows user or computer: ask for the key again
	}
	return Cloud{Kind: s.Kind, Endpoint: s.Endpoint, Bucket: s.Bucket, AccessKey: s.AccessKey, SecretKey: string(plain)}, true, nil
}

func Save(c Cloud) error {
	blob, err := secret.Protect([]byte(c.SecretKey))
	if err != nil {
		return err
	}
	b, err := json.MarshalIndent(stored{c.Kind, c.Endpoint, c.Bucket, c.AccessKey, base64.StdEncoding.EncodeToString(blob)}, "", "  ")
	if err != nil {
		return err
	}
	p, err := path("cloud.json")
	if err != nil {
		return err
	}
	tmp := p + ".tmp"
	if err := os.WriteFile(tmp, b, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, p)
}

// Forget deletes the saved connection.
func Forget() error {
	p, err := path("cloud.json")
	if err != nil {
		return err
	}
	if err := os.Remove(p); err != nil && !errors.Is(err, os.ErrNotExist) {
		return err
	}
	return nil
}
