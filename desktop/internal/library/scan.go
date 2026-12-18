// Package library compares a music folder on the computer with the bucket: what is new, what
// changed and what is already there. The phone reads the bucket as it is (CloudScanner), so the
// folder structure goes up unchanged.
package library

import (
	"io/fs"
	"path/filepath"
	"sort"
	"strings"

	"melobox.app/desktop/internal/s3"
)

// Audio the phone looks at in the bucket: TagReader.AUDIO_EXTENSIONS in core/cloud.
var audioExt = map[string]string{
	"mp3": "audio/mpeg", "flac": "audio/flac", "ogg": "audio/ogg", "oga": "audio/ogg", "opus": "audio/ogg",
	"m4a": "audio/mp4", "mp4": "audio/mp4", "aac": "audio/aac", "wav": "audio/wav",
}

// Folder pictures the phone uses as the album cover: CloudScanner.COVER_NAMES.
var coverNames = map[string]string{
	"cover.jpg": "image/jpeg", "cover.jpeg": "image/jpeg", "cover.png": "image/png",
	"folder.jpg": "image/jpeg", "folder.jpeg": "image/jpeg", "folder.png": "image/png",
	"front.jpg": "image/jpeg", "front.png": "image/png",
}

type Status string

const (
	New     Status = "new"
	Changed Status = "chg" // same key, different size: retagged, re-ripped
	InCloud Status = "ok"
)

type Item struct {
	Path        string `json:"-"`
	Key         string `json:"key"`
	Size        int64  `json:"size"`
	Status      Status `json:"status"`
	ContentType string `json:"-"`
}

// Plan is a folder compared with the bucket.
type Plan struct {
	Root   string `json:"root"`
	Prefix string `json:"prefix"` // the folder's own name: D:\Music\… → Music/…
	Items  []Item `json:"items"`
}

// ToUpload is what goes up: new and changed files.
func (p Plan) ToUpload() []Item {
	var out []Item
	for _, it := range p.Items {
		if it.Status != InCloud {
			out = append(out, it)
		}
	}
	return out
}

// TypeOf returns the content type of a file we upload, or "" if we skip it.
func TypeOf(name string) string {
	lower := strings.ToLower(name)
	if t, ok := coverNames[lower]; ok {
		return t
	}
	ext := strings.TrimPrefix(filepath.Ext(lower), ".")
	return audioExt[ext]
}

// PrefixOf is the key prefix for a dropped folder: its name, nothing for a drive root.
func PrefixOf(root string) string {
	clean := filepath.Clean(root)
	if filepath.Dir(clean) == clean { // D:\
		return ""
	}
	return filepath.Base(clean)
}

// KeyOf turns a file inside root into its object key, with forward slashes.
func KeyOf(root, prefix, path string) (string, error) {
	rel, err := filepath.Rel(root, path)
	if err != nil {
		return "", err
	}
	rel = filepath.ToSlash(rel)
	if prefix == "" {
		return rel, nil
	}
	return prefix + "/" + rel, nil
}

// Scan walks root (hidden folders and files are skipped) and compares it with objects.
func Scan(root string, objects []s3.Object) (Plan, error) {
	prefix := PrefixOf(root)
	inCloud := make(map[string]int64, len(objects))
	for _, o := range objects {
		inCloud[o.Key] = o.Size
	}
	plan := Plan{Root: root, Prefix: prefix}
	err := filepath.WalkDir(root, func(path string, d fs.DirEntry, err error) error {
		if err != nil {
			if d != nil && d.IsDir() && path != root {
				return fs.SkipDir // unreadable folder: skip it, keep going
			}
			return err
		}
		name := d.Name()
		if path != root && strings.HasPrefix(name, ".") {
			if d.IsDir() {
				return fs.SkipDir
			}
			return nil
		}
		if d.IsDir() {
			return nil
		}
		ct := TypeOf(name)
		if ct == "" {
			return nil
		}
		info, err := d.Info()
		if err != nil || info.Size() == 0 {
			return nil
		}
		key, err := KeyOf(root, prefix, path)
		if err != nil {
			return nil
		}
		st := New
		if size, ok := inCloud[key]; ok {
			st = Changed
			if size == info.Size() {
				st = InCloud
			}
		}
		plan.Items = append(plan.Items, Item{Path: path, Key: key, Size: info.Size(), Status: st, ContentType: ct})
		return nil
	})
	sort.Slice(plan.Items, func(i, j int) bool { return plan.Items[i].Key < plan.Items[j].Key })
	return plan, err
}
