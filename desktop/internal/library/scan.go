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
	// Elsewhere: not in this storage but already in another one (same path inside the folder and
	// size): not uploaded unless the user wants a second copy.
	Elsewhere Status = "else"
)

type Item struct {
	Path        string   `json:"-"`
	Key         string   `json:"key"`
	Size        int64    `json:"size"`
	Status      Status   `json:"status"`
	ContentType string   `json:"-"`
	Rel         string   `json:"-"`                // the path inside the folder
	Others      []string `json:"others,omitempty"` // the other storages that have it (their names)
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
		if it.Status != InCloud && it.Status != Elsewhere {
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

// Scan walks root (hidden folders and files are skipped) and compares it with objects. The folder
// goes where it already is in the cloud (see cloudPrefix), else under its own name.
func Scan(root string, objects []s3.Object) (Plan, error) {
	plan := Plan{Root: root, Prefix: PrefixOf(root)}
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
		rel, err := KeyOf(root, "", path)
		if err != nil {
			return nil
		}
		plan.Items = append(plan.Items, Item{Path: path, Key: rel, Rel: rel, Size: info.Size(), ContentType: ct})
		return nil
	})
	plan.Prefix = cloudPrefix(plan.Items, objects, plan.Prefix)
	// Windows doesn't tell "OK Computer" from "ok computer": a file already in the cloud keeps the
	// cloud's spelling, so it is replaced, not uploaded a second time.
	inCloud := make(map[string]s3.Object, len(objects))
	for _, o := range objects {
		inCloud[strings.ToLower(o.Key)] = o
	}
	for i := range plan.Items {
		it := &plan.Items[i]
		if plan.Prefix != "" {
			it.Key = plan.Prefix + "/" + it.Key
		}
		it.Status = New
		if o, ok := inCloud[strings.ToLower(it.Key)]; ok {
			it.Key, it.Status = o.Key, Changed
			if o.Size == it.Size {
				it.Status = InCloud
			}
		}
	}
	sort.Slice(plan.Items, func(i, j int) bool { return plan.Items[i].Key < plan.Items[j].Key })
	return plan, err
}

// MarkOthers notes the files another storage already has (found the same way: where the folder
// is there, then path and size). A file new here becomes Elsewhere.
func (p *Plan) MarkOthers(name string, objects []s3.Object) {
	rels := make([]Item, len(p.Items))
	for i, it := range p.Items {
		rels[i] = Item{Key: it.Rel}
	}
	prefix := cloudPrefix(rels, objects, PrefixOf(p.Root))
	there := make(map[string]int64, len(objects))
	for _, o := range objects {
		there[strings.ToLower(o.Key)] = o.Size
	}
	for i := range p.Items {
		it := &p.Items[i]
		key := it.Rel
		if prefix != "" {
			key = prefix + "/" + key
		}
		if size, ok := there[strings.ToLower(key)]; ok && size == it.Size {
			it.Others = append(it.Others, name)
			if it.Status == New {
				it.Status = Elsewhere
			}
		}
	}
}

// CopyOthers decides about the files already in another storage: upload them here too (a second
// copy on purpose) or not.
func (p *Plan) CopyOthers(copy bool) {
	for i := range p.Items {
		it := &p.Items[i]
		switch {
		case copy && it.Status == Elsewhere:
			it.Status = New
		case !copy && it.Status == New && len(it.Others) > 0:
			it.Status = Elsewhere
		}
	}
}

// cloudPrefix finds where the folder already is in the cloud: the folder D:\Music\Radiohead was
// uploaded before as part of D:\Music, so its files are Music/Radiohead/…, not Radiohead/…. For
// every file (its path inside the folder, Keys still relative) the cloud keys ending with that path
// give a candidate prefix; the one most files agree on wins (case is ignored, the cloud's spelling
// is kept). Nothing found: the folder's own name, as before.
func cloudPrefix(items []Item, objects []s3.Object, own string) string {
	if len(items) == 0 || len(objects) == 0 {
		return own
	}
	byName := map[string][]string{}
	for _, o := range objects {
		name := strings.ToLower(o.Key[strings.LastIndex(o.Key, "/")+1:])
		byName[name] = append(byName[name], o.Key)
	}
	votes := map[string]int{}      // by the lowercase prefix…
	spelled := map[string]string{} // …spelled as the cloud has it (the first seen)
	for _, it := range items {
		rel := strings.ToLower(it.Key)
		name := rel[strings.LastIndex(rel, "/")+1:]
		seen := map[string]bool{}
		for _, k := range byName[name] {
			lk := strings.ToLower(k)
			var p string
			switch {
			case lk == rel:
				p = ""
			case strings.HasSuffix(lk, "/"+rel):
				p = k[:len(k)-len(rel)-1]
			default:
				continue
			}
			lp := strings.ToLower(p)
			if !seen[lp] {
				seen[lp] = true
				votes[lp]++
				if _, ok := spelled[lp]; !ok {
					spelled[lp] = p
				}
			}
		}
	}
	// Most votes; a tie goes to the folder's own name, then to the shorter, then the first by name.
	lown := strings.ToLower(own)
	best, n := lown, 0
	for p, v := range votes {
		better := v > n
		if v == n && best != lown {
			better = p == lown || len(p) < len(best) || len(p) == len(best) && p < best
		}
		if better {
			best, n = p, v
		}
	}
	if n == 0 {
		return own
	}
	return spelled[best]
}
