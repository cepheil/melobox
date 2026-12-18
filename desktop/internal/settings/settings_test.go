package settings

import (
	"os"
	"strings"
	"testing"
)

func TestSaveLoadForget(t *testing.T) {
	dir := t.TempDir()
	Dir = func() (string, error) { return dir, nil }
	if _, ok, err := Load(); ok || err != nil {
		t.Fatal(ok, err)
	}
	c := Cloud{Endpoint: "https://x.r2.cloudflarestorage.com", Bucket: "music", AccessKey: strings.Repeat("a", 32), SecretKey: strings.Repeat("b", 64)}
	if err := Save(c); err != nil {
		t.Fatal(err)
	}
	raw, _ := os.ReadFile(dir + `\cloud.json`)
	if strings.Contains(string(raw), c.SecretKey) {
		t.Fatal("secret stored in plain text")
	}
	got, ok, err := Load()
	if !ok || err != nil || got != c {
		t.Fatal(got, ok, err)
	}
	if err := Forget(); err != nil {
		t.Fatal(err)
	}
	if _, ok, _ := Load(); ok {
		t.Fatal("still there")
	}
}

func TestPrefs(t *testing.T) {
	dir := t.TempDir()
	Dir = func() (string, error) { return dir, nil }
	if p := LoadPrefs(); p.MusicFolder != "" {
		t.Fatal(p)
	}
	if err := SavePrefs(Prefs{MusicFolder: `D:\Music`}); err != nil {
		t.Fatal(err)
	}
	if p := LoadPrefs(); p.MusicFolder != `D:\Music` {
		t.Fatal(p)
	}
}

func TestStoragesMigrateAndSave(t *testing.T) {
	dir := t.TempDir()
	Dir = func() (string, error) { return dir, nil }
	old := Cloud{Endpoint: "https://s3.us-east-005.backblazeb2.com", Bucket: "music", AccessKey: "005abc", SecretKey: "secret-secret"}
	if err := Save(old); err != nil {
		t.Fatal(err)
	}
	s, err := LoadStorages()
	if err != nil || len(s.List) != 1 || s.CollectionID == "" {
		t.Fatal(s, err)
	}
	b2 := s.List[0]
	if b2.Cloud != old || b2.Name != "B2" || b2.LimitGB != 10 || s.Main != b2.ID || !b2.Saved {
		t.Fatal(b2, s.Main)
	}
	if _, err := os.Stat(dir + `\cloud.json`); !os.IsNotExist(err) {
		t.Fatal("the old file stays", err)
	}
	// A storage not remembered lives only in memory.
	s.List = append(s.List, Storage{Cloud: Cloud{Kind: YandexDisk, Bucket: "login", SecretKey: "{}"}, ID: NewID()})
	s.Name = "Моя музыка"
	if err := SaveStorages(s); err != nil {
		t.Fatal(err)
	}
	raw, _ := os.ReadFile(dir + `\storages.json`)
	if strings.Contains(string(raw), "secret-secret") {
		t.Fatal("secret stored in plain text")
	}
	again, err := LoadStorages()
	if err != nil || len(again.List) != 1 || again.List[0] != b2 || again.Name != "Моя музыка" || again.CollectionID != s.CollectionID || again.MainStorage().ID != b2.ID {
		t.Fatal(again, err)
	}
	// The phone's read-only key is kept too, encrypted.
	again.List[0].Phone = `{"accessKey":"ro","secretKey":"phone-secret"}`
	if err := SaveStorages(again); err != nil {
		t.Fatal(err)
	}
	raw, _ = os.ReadFile(dir + `\storages.json`)
	if strings.Contains(string(raw), "phone-secret") {
		t.Fatal("phone key stored in plain text")
	}
	third, err := LoadStorages()
	if err != nil || third.List[0].Phone != again.List[0].Phone {
		t.Fatal(third, err)
	}
}
