package plugins

import (
	"archive/zip"
	"context"
	"encoding/json"
	"errors"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// The examples in desktop/plugins/examples are the ones plugin authors copy: they must keep working.
const examples = "../../plugins/examples"

func load(t *testing.T, name string) (Manifest, []byte) {
	t.Helper()
	m, src, err := Load(filepath.Join(examples, name), false)
	if err != nil {
		t.Fatal(err)
	}
	return m, src
}

func TestTextListExample(t *testing.T) {
	m, src := load(t, "text-list")
	data, err := os.ReadFile(filepath.Join(examples, "text-list", "sample.txt"))
	if err != nil {
		t.Fatal(err)
	}
	var log []string
	res, err := Run(context.Background(), m, src, &Input{Kind: "file", Path: `C:\x\Rock 90s.txt`, Data: data}, Env{Lang: "ru", Log: func(l string) { log = append(log, l) }})
	if err != nil {
		t.Fatal(err)
	}
	if len(res.Playlists) != 1 || res.Playlists[0].Name != "Rock 90s" || len(res.Playlists[0].Tracks) < 3 || len(res.Skipped) == 0 {
		t.Fatalf("%+v", res)
	}
	if len(log) != 1 || !strings.Contains(log[0], "songs") {
		t.Fatalf("log %q", log)
	}
	// Text in, the error in the user's language out.
	_, err = Run(context.Background(), m, src, &Input{Kind: "text", Text: "ничего\n"}, Env{Lang: "ru"})
	var pe *Error
	if !errors.As(err, &pe) || !strings.HasPrefix(pe.Msg, "Не нашлось") || pe.Line != 14 {
		t.Fatalf("%#v", err)
	}
	// Not its file type, not its input.
	if _, err := Run(context.Background(), m, src, &Input{Kind: "file", Path: "a.csv"}, Env{}); err == nil {
		t.Fatal("csv taken")
	}
	if _, err := Run(context.Background(), m, src, &Input{Kind: "url", URL: "https://x.com/"}, Env{}); err == nil {
		t.Fatal("url taken")
	}
}

func TestDecadesExample(t *testing.T) {
	m, src := load(t, "decades")
	b, _ := os.ReadFile(filepath.Join(examples, "decades", "tracks.json"))
	var tracks []CollTrack
	if err := json.Unmarshal(b, &tracks); err != nil {
		t.Fatal(err)
	}
	res, err := Run(context.Background(), m, src, nil, Env{Lang: "en", Tracks: func() []CollTrack { return tracks }})
	if err != nil {
		t.Fatal(err)
	}
	if len(res.Playlists) == 0 || !strings.HasSuffix(res.Playlists[0].Name, "0s") || res.Playlists[0].Tracks[0].File == "" {
		t.Fatalf("%+v", res)
	}
}

func run(t *testing.T, manifest, js string, in *Input, env Env) (Result, error) {
	t.Helper()
	m, err := ParseManifest([]byte(manifest))
	if err != nil {
		t.Fatal(err)
	}
	return Run(context.Background(), m, []byte(js), in, env)
}

const textPlugin = `{"id":"t-1","api":1,"kind":"importer","version":"0.1.0","name":"T","description":"T","input":["text"],"permissions":{"net":["*.example.com","api.example.org"]}}`

func TestErrorsHaveLines(t *testing.T) {
	cases := map[string]struct {
		js   string
		msg  string
		line int
	}{
		"syntax":     {"exports.importFrom = function (input, mb) {\n  let = = 2\n}", "syntax error", 2},
		"throw":      {"\n\nexports.importFrom = async () => {\n  throw new Error('boom')\n}", "boom", 4},
		"reference":  {"exports.importFrom = (i, mb) => {\n  return nope.x\n}", "nope", 2},
		"missing":    {"exports.generate = () => ({})", "exports.importFrom", 0},
		"esm":        {"export function importFrom() {}", "syntax error", 1},
		"nothing":    {"exports.importFrom = () => {}", "returned nothing", 0},
		"pending":    {"exports.importFrom = () => new Promise(() => {})", "never settled", 0},
		"noname":     {"exports.importFrom = () => ({playlists:[{tracks:[]}]})", "no name", 0},
		"rejected":   {"exports.importFrom = async (i, mb) => {\n  await mb.fetch('http://api.example.org/')\n}", "only https", 0},
		"host":       {"exports.importFrom = async (i, mb) => { await mb.fetch('https://example.com/') }", "permissions.net", 0},
		"collection": {"exports.importFrom = async (i, mb) => { await mb.collection.tracks() }", "collection", 0},
	}
	for name, c := range cases {
		_, err := run(t, textPlugin, c.js, &Input{Kind: "text", Text: "x"}, Env{})
		var pe *Error
		if !errors.As(err, &pe) || !strings.Contains(pe.Msg, c.msg) || (c.line > 0 && pe.Line != c.line) {
			t.Errorf("%s: %#v", name, err)
		}
	}
}

func TestTimeoutAndCancel(t *testing.T) {
	m, _ := ParseManifest([]byte(textPlugin))
	start := time.Now()
	_, err := Run(context.Background(), m, []byte("exports.importFrom = () => { for(;;){} }"), &Input{Kind: "text"}, Env{Timeout: 300 * time.Millisecond})
	if err == nil || !strings.Contains(err.Error(), "longer than") || time.Since(start) > 3*time.Second {
		t.Fatalf("%v %v", err, time.Since(start))
	}
	ctx, cancel := context.WithCancel(context.Background())
	time.AfterFunc(100*time.Millisecond, cancel)
	_, err = Run(ctx, m, []byte("exports.importFrom = async (i, mb) => { for(;;) await mb.sleep(50) }"), &Input{Kind: "text"}, Env{})
	if err == nil || !strings.Contains(err.Error(), "stopped") {
		t.Fatal(err)
	}
}

func TestModernJSAndHelpers(t *testing.T) {
	js := `
class Box { #n = 0; add() { return ++this.#n } }
exports.importFrom = async function (input, mb) {
  const b = new Box(); b.add();
  const text = await input.text();
  const rows = mb.text.csv("a;b\n\"x;y\";2\n");
  const lines = mb.text.lines(text);
  const at = lines.map(l => mb.text.artistTitle(l)).filter(Boolean);
  await mb.store.set("last", { n: b.add() });
  const last = await mb.store.get("last");
  const { groups: { y } } = /(?<y>\d{4})/.exec("in 1997");
  mb.log("rows", rows, last?.n ?? 0, y, [1, [2]].flat().at(-1), mb.text.duration("4:12"), mb.text.duration("x"));
  console.log(new Map([[1, 2]]).size, "\p{L}".length);
  return { playlists: [{ name: "  A   list ", tracks: [...at, { title: "only title" }, { file: "D:\\m\\a.flac" }] }], skipped: ["?"] };
};`
	var log []string
	store := &MemStore{}
	res, err := run(t, textPlugin, js, &Input{Kind: "text", Text: "1. Кино — Кукушка 6:38\nnot a song\n"}, Env{Store: store, Log: func(l string) { log = append(log, l) }})
	if err != nil {
		t.Fatal(err)
	}
	p := res.Playlists[0]
	if p.Name != "A list" || len(p.Tracks) != 2 || p.Tracks[0].Artist != "Кино" || p.Tracks[0].DurationMs != 398000 || p.Tracks[1].File == "" {
		t.Fatalf("%+v", res)
	}
	if len(log) != 3 || log[0] != `rows [["a","b"],["x;y","2"]] 2 1997 2 252000 null` || !strings.Contains(log[2], "without artist") {
		t.Fatalf("%q", log)
	}
	if string(store.Load("t-1")["last"]) != `{"n":2}` {
		t.Fatal(store.Load("t-1"))
	}
}

func TestFetch(t *testing.T) {
	var ua string
	srv := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		ua = r.Header.Get("User-Agent")
		switch r.URL.Path {
		case "/away":
			http.Redirect(w, r, "https://evil.test/", http.StatusFound)
		case "/big":
			w.Write(make([]byte, MaxFetch+10))
		default:
			w.Header().Set("X-Thing", "1")
			w.Write([]byte(`{"songs":[{"a":"Air","t":"Playground Love"}]}`))
		}
	}))
	defer srv.Close()
	// The test server answers for api.example.org.
	target, _ := url.Parse(srv.URL)
	client := srv.Client()
	tr := client.Transport.(*http.Transport).Clone()
	dial := tr.DialContext
	tr.DialContext = func(ctx context.Context, network, _ string) (net.Conn, error) { return dial(ctx, network, target.Host) }
	tr.TLSClientConfig.InsecureSkipVerify = true
	client.Transport = tr
	js := `exports.importFrom = async (i, mb) => {
  const r = await mb.fetch("https://api.example.org/list", { headers: { Accept: "application/json" } });
  const d = await r.json();
  mb.log(r.status, r.headers["x-thing"]);
  let e1 = "", e2 = "";
  try { await mb.fetch("https://api.example.org/away") } catch (e) { e1 = e.message }
  try { await mb.fetch("https://api.example.org/big") } catch (e) { e2 = e.message }
  mb.log(e1); mb.log(e2);
  return { playlists: [{ name: "x", tracks: d.songs.map(s => ({ artist: s.a, title: s.t })) }] };
}`
	var log []string
	res, err := run(t, textPlugin, js, &Input{Kind: "text"}, Env{Version: "0.6.0", Client: client, Log: func(l string) { log = append(log, l) }})
	if err != nil {
		t.Fatal(err)
	}
	if res.Playlists[0].Tracks[0].Title != "Playground Love" || ua != "Melobox/0.6.0 (plugin t-1)" {
		t.Fatalf("%+v %q", res, ua)
	}
	if log[0] != "200 1" || !strings.Contains(log[1], "evil.test") || !strings.Contains(log[2], "10 MB") {
		t.Fatalf("%q", log)
	}
}

func TestLimits(t *testing.T) {
	_, err := run(t, textPlugin, `exports.importFrom = () => ({ playlists: Array.from({length: 501}, (_, i) => ({ name: "p" + i, tracks: [] })) })`, &Input{Kind: "text"}, Env{})
	if err == nil || !strings.Contains(err.Error(), "at most 500") {
		t.Fatal(err)
	}
	res, err := run(t, textPlugin, `exports.importFrom = () => ({ playlists: [{ name: "x", tracks: [{ artist: "a".repeat(900), title: "t" }] }] })`, &Input{Kind: "text"}, Env{})
	if err != nil || len([]rune(res.Playlists[0].Tracks[0].Artist)) != MaxString {
		t.Fatal(err)
	}
}

func TestManifest(t *testing.T) {
	bad := map[string]string{
		"id":        `{"id":"A b","api":1,"kind":"importer","version":"1.0.0","name":"x","description":"x","input":["text"],"permissions":{}}`,
		"api":       `{"id":"abc","api":2,"kind":"importer","version":"1.0.0","name":"x","description":"x","input":["text"],"permissions":{}}`,
		"files":     `{"id":"abc","api":1,"kind":"importer","version":"1.0.0","name":"x","description":"x","input":["file"],"permissions":{}}`,
		"generator": `{"id":"abc","api":1,"kind":"generator","version":"1.0.0","name":"x","description":"x","permissions":{}}`,
		"unknown":   `{"id":"abc","api":1,"kind":"importer","version":"1.0.0","name":"x","description":"x","input":["text"],"permissions":{},"extra":1}`,
		"net":       `{"id":"abc","api":1,"kind":"importer","version":"1.0.0","name":"x","description":"x","input":["text"],"permissions":{"net":["http://x.com"]}}`,
	}
	for name, j := range bad {
		if _, err := ParseManifest([]byte(j)); err == nil {
			t.Errorf("%s accepted", name)
		}
	}
	if !HostAllowed("a.b.example.com", []string{"*.example.com"}) || HostAllowed("example.com", []string{"*.example.com"}) || HostAllowed("evilexample.com", []string{"*.example.com"}) {
		t.Error("hosts")
	}
	if !Newer("1.10.0", "1.9.9") || Newer("1.0.0", "1.0.0") {
		t.Error("versions")
	}
}

func TestInstallPackRemove(t *testing.T) {
	root := t.TempDir()
	// The user's own folder: packed next to itself, without sample.txt.
	own := filepath.Join(t.TempDir(), "text-list")
	os.MkdirAll(own, 0o755)
	for _, f := range []string{"plugin.json", "main.js", "sample.txt"} {
		b, _ := os.ReadFile(filepath.Join(examples, "text-list", f))
		os.WriteFile(filepath.Join(own, f), b, 0o644)
	}
	pkg, err := Pack(own)
	if err != nil || filepath.Base(pkg) != "text-list-1.0.0.melobox-plugin" {
		t.Fatal(pkg, err)
	}
	g := Manager{Root: root}
	in, err := g.Inspect(pkg, "ru")
	if err != nil || in.Name != "Список песен" || in.Installed != "" {
		t.Fatal(in, err)
	}
	if _, err := g.Install(pkg); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(filepath.Join(root, "text-list", "sample.txt")); err == nil {
		t.Fatal("sample.txt packed")
	}
	if _, err := g.Install(pkg); err == nil || !strings.Contains(err.Error(), "installed already") {
		t.Fatal(err)
	}
	if l := g.Find("en"); len(l) != 1 || l[0].Yours || l[0].Error != "" {
		t.Fatalf("%+v", l)
	}
	if _, _, err := g.Get("text-list"); err != nil {
		t.Fatal(err)
	}
	// A folder put there by hand is the user's own: only in developer mode.
	os.MkdirAll(filepath.Join(root, "broken"), 0o755)
	if len(g.Find("en")) != 1 {
		t.Fatal("own plugin shown outside developer mode")
	}
	g.Dev, g.Linked = true, []string{own}
	l := g.Find("en")
	if len(l) != 3 || l[1].Error == "" || !l[2].Linked || !strings.Contains(l[2].Error, "another plugin") {
		t.Fatalf("%+v", l)
	}
	if err := g.Remove("text-list"); err != nil {
		t.Fatal(err)
	}
	if err := g.Remove(`..\x`); err == nil {
		t.Fatal("removed outside")
	}
}

func TestBadPackages(t *testing.T) {
	dir := t.TempDir()
	mk := func(name string, files map[string]string) string {
		p := filepath.Join(dir, name)
		f, _ := os.Create(p)
		z := zip.NewWriter(f)
		for n, c := range files {
			w, _ := z.Create(n)
			w.Write([]byte(c))
		}
		z.Close()
		f.Close()
		return p
	}
	pj, _ := os.ReadFile(filepath.Join(examples, "text-list", "plugin.json"))
	js, _ := os.ReadFile(filepath.Join(examples, "text-list", "main.js"))
	g := Manager{Root: t.TempDir()}
	for name, files := range map[string]map[string]string{
		"extra":  {"plugin.json": string(pj), "main.js": string(js), "run.exe": "MZ"},
		"nested": {"text-list/plugin.json": string(pj)},
		"nojs":   {"plugin.json": string(pj)},
		"badjs":  {"plugin.json": string(pj), "main.js": "exports.x = 1"},
	} {
		if _, err := g.Install(mk(name+".melobox-plugin", files)); err == nil {
			t.Errorf("%s installed", name)
		}
	}
}
