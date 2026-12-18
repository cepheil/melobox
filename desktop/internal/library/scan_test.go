package library

import (
	"os"
	"path/filepath"
	"testing"

	"melobox.app/desktop/internal/s3"
)

func write(t *testing.T, path string, size int) {
	t.Helper()
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, make([]byte, size), 0o644); err != nil {
		t.Fatal(err)
	}
}

func TestScanComparesWithTheBucket(t *testing.T) {
	root := filepath.Join(t.TempDir(), "Music")
	write(t, filepath.Join(root, "Кино", "Группа крови", "01 Группа крови.mp3"), 10)
	write(t, filepath.Join(root, "Кино", "Группа крови", "02.flac"), 20)
	write(t, filepath.Join(root, "Кино", "Группа крови", "03.FLAC"), 30)
	write(t, filepath.Join(root, "Кино", "Группа крови", "Cover.JPG"), 5)
	write(t, filepath.Join(root, "Кино", "Группа крови", "scan.pdf"), 5)       // not audio
	write(t, filepath.Join(root, "Кино", "Группа крови", "back.jpg"), 5)       // not a cover name
	write(t, filepath.Join(root, ".trash", "old.mp3"), 5)                       // hidden folder
	write(t, filepath.Join(root, "empty.mp3"), 0)                               // empty file
	objects := []s3.Object{
		{Key: "Music/Кино/Группа крови/01 Группа крови.mp3", Size: 10},
		{Key: "Music/Кино/Группа крови/02.flac", Size: 19},
	}
	plan, err := Scan(root, objects)
	if err != nil {
		t.Fatal(err)
	}
	got := map[string]Status{}
	for _, it := range plan.Items {
		got[it.Key] = it.Status
	}
	want := map[string]Status{
		"Music/Кино/Группа крови/01 Группа крови.mp3": InCloud,
		"Music/Кино/Группа крови/02.flac":             Changed,
		"Music/Кино/Группа крови/03.FLAC":             New,
		"Music/Кино/Группа крови/Cover.JPG":           New,
	}
	if len(got) != len(want) {
		t.Fatalf("got %v", got)
	}
	for k, v := range want {
		if got[k] != v {
			t.Errorf("%s: %s, want %s", k, got[k], v)
		}
	}
	if n := len(plan.ToUpload()); n != 3 {
		t.Errorf("to upload %d", n)
	}
}

func TestPrefixIsTheFolderNameAndNothingForADrive(t *testing.T) {
	if p := PrefixOf(`D:\Music\Radiohead`); p != "Radiohead" {
		t.Error(p)
	}
	if p := PrefixOf(filepath.VolumeName(os.TempDir()) + `\`); p != "" {
		t.Error(p)
	}
}

func TestTypes(t *testing.T) {
	for name, want := range map[string]string{"a.FLAC": "audio/flac", "b.m4a": "audio/mp4", "folder.png": "image/png", "x.ape": "", "notes.txt": ""} {
		if got := TypeOf(name); got != want {
			t.Errorf("%s: %q", name, got)
		}
	}
}
