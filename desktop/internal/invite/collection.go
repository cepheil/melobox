package invite

import (
	"errors"
	"net/url"
	"strings"
)

// Collection is the phone's QR for a whole collection: a header line, then one line per storage,
// each an ordinary single-storage QR string with "&i=<storage code>" added:
//
//	melobox:collection?v=1&c=<collection code>&m=<main storage code>&n=<collection name>
//	melobox:r2?v=1&e=…&b=…&k=…&s=…&i=<storage code>
//	melobox:yadisk?v=1&t=…&x=…&a=…&i=<storage code>
//
// The phone files every storage under the collection's code, so a second QR of the same
// collection (OneDrive's, which doesn't fit with the rest) joins it. Lines are separated by "\n".
// ../testdata/collection-invites.json holds strings both sides must produce.
type Collection struct {
	ID       string        `json:"id"`
	Name     string        `json:"name,omitempty"`
	Main     string        `json:"main,omitempty"`
	Storages []StorageLine `json:"storages"`
}

// StorageLine is one storage: its code and its single-storage string (without "n").
type StorageLine struct {
	ID   string `json:"id"`
	Text string `json:"text"`
}

const collectionPrefix = "melobox:collection?"

func (c Collection) Encode() string {
	s := collectionPrefix + "v=1&c=" + enc(c.ID)
	if c.Main != "" {
		s += "&m=" + enc(c.Main)
	}
	if c.Name != "" {
		s += "&n=" + enc(c.Name)
	}
	for _, l := range c.Storages {
		s += "\n" + l.Text + "&i=" + enc(l.ID)
	}
	return s
}

// IsCollection tells a collection QR from a single-storage one.
func IsCollection(text string) bool {
	return strings.HasPrefix(strings.ToLower(strings.TrimSpace(text)), collectionPrefix)
}

// DecodeCollection reads the header and the storage lines (each line's own format is checked
// by its own decoder).
func DecodeCollection(text string) (Collection, error) {
	lines := strings.Split(strings.ReplaceAll(strings.TrimSpace(text), "\r\n", "\n"), "\n")
	if !IsCollection(lines[0]) {
		return Collection{}, errors.New("not a Melobox collection")
	}
	q := params(lines[0][len(collectionPrefix):])
	if q["v"] != "1" {
		return Collection{}, errors.New("unsupported invite version")
	}
	c := Collection{ID: q["c"], Name: q["n"], Main: q["m"]}
	if c.ID == "" {
		return Collection{}, errors.New("incomplete invite")
	}
	for _, l := range lines[1:] {
		l = strings.TrimSpace(l)
		if l == "" {
			continue
		}
		i := strings.LastIndex(l, "&i=")
		if i < 0 {
			return Collection{}, errors.New("a storage without a code")
		}
		id, err := url.PathUnescape(l[i+3:])
		if err != nil || id == "" {
			return Collection{}, errors.New("a storage without a code")
		}
		c.Storages = append(c.Storages, StorageLine{ID: id, Text: l[:i]})
	}
	if len(c.Storages) == 0 {
		return Collection{}, errors.New("no storages")
	}
	return c, nil
}

func params(s string) map[string]string {
	q := map[string]string{}
	for _, pair := range strings.Split(s, "&") {
		k, v, ok := strings.Cut(pair, "=")
		if !ok || k == "" {
			continue
		}
		if d, err := url.PathUnescape(strings.ReplaceAll(v, "+", "%20")); err == nil {
			q[k] = strings.TrimSpace(d)
		}
	}
	return q
}
