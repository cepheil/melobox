// Package plugins runs the Windows program's plugins: plugin.json + main.js, in a JavaScript sandbox
// (goja) that sees only what the plugin's permissions allow. The contract is desktop/plugins/README.md.
package plugins

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"unicode/utf8"
)

// API is the plugin API this program implements.
const API = 1

// MaxSize is the most a plugin folder or package may hold.
const MaxSize = 5 << 20

// PackageFiles are the files a package may hold; a plugin folder may hold more (samples, tests),
// but only these go into a package.
var PackageFiles = []string{"plugin.json", "main.js", "README.md", "LICENSE", "icon.png"}

// Text is a name or a description: a string, or {"en": …, "ru": …}.
type Text struct {
	En string `json:"en,omitempty"`
	Ru string `json:"ru,omitempty"`
}

func (t *Text) UnmarshalJSON(b []byte) error {
	var s string
	if json.Unmarshal(b, &s) == nil {
		*t = Text{En: s}
		return nil
	}
	type plain Text
	return json.Unmarshal(b, (*plain)(t))
}

// For gives the text in the language, else in the other one.
func (t Text) For(lang string) string {
	if lang == "ru" && t.Ru != "" || t.En == "" {
		return t.Ru
	}
	return t.En
}

type Permissions struct {
	Net        []string `json:"net,omitempty"`
	Collection string   `json:"collection,omitempty"`
}

// Manifest is plugin.json.
type Manifest struct {
	ID          string      `json:"id"`
	API         int         `json:"api"`
	Kind        string      `json:"kind"`
	Version     string      `json:"version"`
	Name        Text        `json:"name"`
	Description Text        `json:"description"`
	Icon        string      `json:"icon,omitempty"`
	Author      string      `json:"author,omitempty"`
	Homepage    string      `json:"homepage,omitempty"`
	Input       []string    `json:"input,omitempty"`
	Files       []string    `json:"files,omitempty"`
	URLs        []string    `json:"urls,omitempty"`
	Permissions Permissions `json:"permissions"`
	Main        string      `json:"main,omitempty"`
}

var (
	idRe      = regexp.MustCompile(`^[a-z0-9][a-z0-9-]{1,38}[a-z0-9]$`)
	versionRe = regexp.MustCompile(`^(\d{1,6})\.(\d{1,6})\.(\d{1,6})$`)
	extRe     = regexp.MustCompile(`^[a-z0-9]{1,10}$`)
	hostRe    = regexp.MustCompile(`^(\*\.)?([a-z0-9]([a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}$`)
)

// ParseManifest reads plugin.json and checks it against API 1; the error names the field.
func ParseManifest(b []byte) (Manifest, error) {
	var m Manifest
	d := json.NewDecoder(strings.NewReader(string(b)))
	d.DisallowUnknownFields()
	if err := d.Decode(&m); err != nil {
		return m, fmt.Errorf("plugin.json: %v", err)
	}
	bad := func(f string, a ...any) (Manifest, error) { return m, fmt.Errorf("plugin.json: "+f, a...) }
	switch {
	case !idRe.MatchString(m.ID) || strings.Contains(m.ID, "--"):
		return bad("id %q: a-z, 0-9 and -, 3-40 characters, starting and ending with a letter or digit", m.ID)
	case m.API == 0:
		return bad("api is missing (it is 1)")
	case m.API > API:
		return bad("api %d: this Melobox supports api %d, update Melobox", m.API, API)
	case m.API < 1:
		return bad("api %d is not supported", m.API)
	case m.Kind != "importer" && m.Kind != "generator":
		return bad("kind %q: importer or generator", m.Kind)
	case !versionRe.MatchString(m.Version):
		return bad("version %q: MAJOR.MINOR.PATCH, like 1.0.0", m.Version)
	case m.Name.En == "" && m.Name.Ru == "":
		return bad("name is missing")
	case utf8.RuneCountInString(m.Name.En) > 40 || utf8.RuneCountInString(m.Name.Ru) > 40:
		return bad("name: up to 40 characters")
	case m.Description.En == "" && m.Description.Ru == "":
		return bad("description is missing")
	case utf8.RuneCountInString(m.Description.En) > 160 || utf8.RuneCountInString(m.Description.Ru) > 160:
		return bad("description: up to 160 characters")
	case utf8.RuneCountInString(m.Icon) > 4:
		return bad("icon: one emoji")
	case m.Homepage != "" && !strings.HasPrefix(m.Homepage, "https://"):
		return bad("homepage must start with https://")
	case m.Main != "" && (m.Main != filepath.Base(m.Main) || !strings.HasSuffix(m.Main, ".js")):
		return bad("main %q: a .js file in the plugin folder", m.Main)
	case m.Permissions.Collection != "" && m.Permissions.Collection != "read":
		return bad(`permissions.collection: "read" or nothing`)
	}
	for _, h := range m.Permissions.Net {
		if !hostRe.MatchString(h) {
			return bad("permissions.net %q: a host like api.example.com or *.example.com", h)
		}
	}
	if m.Kind == "generator" {
		if m.Permissions.Collection != "read" {
			return bad(`a generator needs "permissions": {"collection": "read"}`)
		}
		if len(m.Input) > 0 || len(m.Files) > 0 || len(m.URLs) > 0 {
			return bad("input, files and urls are for importers")
		}
		return m, nil
	}
	if len(m.Input) == 0 {
		return bad(`an importer needs input: any of "file", "text", "url"`)
	}
	for _, in := range m.Input {
		if in != "file" && in != "text" && in != "url" {
			return bad("input %q: file, text or url", in)
		}
	}
	if slices.Contains(m.Input, "file") != (len(m.Files) > 0) {
		return bad(`files lists the extensions when input has "file" (and only then)`)
	}
	for _, e := range m.Files {
		if !extRe.MatchString(e) {
			return bad("files %q: an extension without the dot, lowercase", e)
		}
	}
	if slices.Contains(m.Input, "url") != (len(m.URLs) > 0) {
		return bad(`urls lists the hosts when input has "url" (and only then)`)
	}
	for _, h := range m.URLs {
		if !hostRe.MatchString(h) {
			return bad("urls %q: a host like open.example.com", h)
		}
	}
	return m, nil
}

// MainFile is the script's file name.
func (m Manifest) MainFile() string {
	if m.Main == "" {
		return "main.js"
	}
	return m.Main
}

// HostAllowed tells whether host matches a list: "a.example.com" exactly, "*.example.com" its
// subdomains only.
func HostAllowed(host string, list []string) bool {
	host = strings.ToLower(strings.TrimSuffix(host, "."))
	for _, p := range list {
		if w, ok := strings.CutPrefix(p, "*."); ok {
			if strings.HasSuffix(host, "."+w) {
				return true
			}
		} else if host == p {
			return true
		}
	}
	return false
}

// CheckURL accepts an https link to a host from the list.
func CheckURL(raw string, hosts []string) (*url.URL, error) {
	u, err := url.Parse(strings.TrimSpace(raw))
	if err != nil || u.Host == "" {
		return nil, fmt.Errorf("not a link: %s", raw)
	}
	if u.Scheme != "https" {
		return nil, errors.New("only https:// links")
	}
	if !HostAllowed(u.Hostname(), hosts) {
		return nil, fmt.Errorf("%s is not among the sites this plugin works with", u.Hostname())
	}
	return u, nil
}

// Newer tells whether version a is above b (both MAJOR.MINOR.PATCH).
func Newer(a, b string) bool {
	x, y := versionRe.FindStringSubmatch(a), versionRe.FindStringSubmatch(b)
	if x == nil || y == nil {
		return false
	}
	for i := 1; i <= 3; i++ {
		p, _ := strconv.Atoi(x[i])
		q, _ := strconv.Atoi(y[i])
		if p != q {
			return p > q
		}
	}
	return false
}

// Load reads a plugin folder: its manifest and script. The folder's name must be the id (unless
// it is a folder of the user's own, linked from elsewhere: then any name).
func Load(dir string, anyName bool) (Manifest, []byte, error) {
	b, err := os.ReadFile(filepath.Join(dir, "plugin.json"))
	if err != nil {
		if errors.Is(err, os.ErrNotExist) {
			return Manifest{}, nil, errors.New("no plugin.json in the folder")
		}
		return Manifest{}, nil, err
	}
	m, err := ParseManifest(b)
	if err != nil {
		return m, nil, err
	}
	if !anyName && !strings.EqualFold(filepath.Base(dir), m.ID) {
		return m, nil, fmt.Errorf("the folder is %q, but the id is %q: they must be the same", filepath.Base(dir), m.ID)
	}
	src, err := os.ReadFile(filepath.Join(dir, m.MainFile()))
	if err != nil {
		return m, nil, fmt.Errorf("%s: %v", m.MainFile(), err)
	}
	if len(src) > MaxSize {
		return m, nil, fmt.Errorf("%s is over 5 MB", m.MainFile())
	}
	return m, src, nil
}
