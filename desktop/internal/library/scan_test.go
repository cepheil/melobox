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
	write(t, filepath.Join(root, "Кино", "Группа крови", "scan.pdf"), 5) // not audio
	write(t, filepath.Join(root, "Кино", "Группа крови", "back.jpg"), 5) // not a cover name
	write(t, filepath.Join(root, ".trash", "old.mp3"), 5)                // hidden folder
	write(t, filepath.Join(root, "empty.mp3"), 0)                        // empty file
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

// An empty folder (or one without music) is a plan with no files and no error: the program then
// says so without reading the cloud.
func TestScanEmptyFolder(t *testing.T) {
	dir := t.TempDir()
	if err := os.WriteFile(filepath.Join(dir, "notes.txt"), []byte("x"), 0o644); err != nil {
		t.Fatal(err)
	}
	p, err := Scan(dir, nil)
	if err != nil || len(p.Items) != 0 {
		t.Fatalf("%+v %v", p, err)
	}
}

// A folder uploaded before as part of a bigger one is compared where it is in the cloud: choosing
// D:\Music\Radiohead after D:\Music must not make a second copy under Radiohead/.
func TestScanFindsTheFolderInTheCloud(t *testing.T) {
	root := filepath.Join(t.TempDir(), "Radiohead")
	put := func(rel string, n int) {
		p := filepath.Join(root, filepath.FromSlash(rel))
		os.MkdirAll(filepath.Dir(p), 0o755)
		os.WriteFile(p, make([]byte, n), 0o644)
	}
	put("OK Computer/01 Airbag.flac", 10)
	put("OK Computer/02 Paranoid Android.flac", 20)
	put("Kid A/01 Everything.flac", 30)
	cloud := []s3.Object{
		{Key: "Music/Radiohead/OK Computer/01 Airbag.flac", Size: 10},
		{Key: "Music/radiohead/ok computer/02 Paranoid Android.flac", Size: 21}, // retagged
		{Key: "Other/OK Computer/01 Airbag.flac", Size: 10},                     // one file elsewhere: fewer votes
	}
	p, err := Scan(root, cloud)
	if err != nil {
		t.Fatal(err)
	}
	if p.Prefix != "Music/Radiohead" {
		t.Fatalf("prefix %q", p.Prefix)
	}
	want := map[string]Status{
		"Music/Radiohead/OK Computer/01 Airbag.flac":           InCloud,
		"Music/radiohead/ok computer/02 Paranoid Android.flac": Changed, // the cloud's spelling is kept
		"Music/Radiohead/Kid A/01 Everything.flac":             New,
	}
	for _, it := range p.Items {
		if want[it.Key] != it.Status {
			t.Errorf("%s: %s", it.Key, it.Status)
		}
	}
	// Nothing of it in the cloud: under its own name, as before.
	p, _ = Scan(root, []s3.Object{{Key: "Music/Portishead/Dummy/01.flac", Size: 1}})
	if p.Prefix != "Radiohead" || p.Items[0].Key != "Radiohead/Kid A/01 Everything.flac" {
		t.Fatalf("%q %q", p.Prefix, p.Items[0].Key)
	}
}

// A file already in another storage isn't uploaded a second time unless the user wants that.
func TestScanSeesOtherStorages(t *testing.T) {
	root := filepath.Join(t.TempDir(), "Music")
	for rel, n := range map[string]int{"A/01.flac": 10, "A/02.flac": 20, "B/01.flac": 30} {
		p := filepath.Join(root, filepath.FromSlash(rel))
		os.MkdirAll(filepath.Dir(p), 0o755)
		os.WriteFile(p, make([]byte, n), 0o644)
	}
	p, _ := Scan(root, []s3.Object{{Key: "Music/A/01.flac", Size: 10}})
	// B2 keeps the folder under another name; one file there has another size.
	p.MarkOthers("B2", []s3.Object{{Key: "Backup/Music/A/02.flac", Size: 20}, {Key: "Backup/Music/B/01.flac", Size: 31}, {Key: "Backup/Music/A/01.flac", Size: 10}})
	got := map[string]Status{}
	for _, it := range p.Items {
		got[it.Rel] = it.Status
	}
	if got["A/01.flac"] != InCloud || got["A/02.flac"] != Elsewhere || got["B/01.flac"] != New {
		t.Fatalf("%v", got)
	}
	if n := len(p.ToUpload()); n != 1 {
		t.Fatalf("to upload: %d", n)
	}
	p.CopyOthers(true)
	if n := len(p.ToUpload()); n != 2 {
		t.Fatalf("copy anyway: %d", n)
	}
	p.CopyOthers(false)
	if n := len(p.ToUpload()); n != 1 {
		t.Fatalf("back: %d", n)
	}
}
