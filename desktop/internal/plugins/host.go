package plugins

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
	"unicode/utf8"

	"github.com/dop251/goja"

	"melobox.app/desktop/internal/collection"
	"melobox.app/desktop/internal/playlists"
)

// The limits of API 1 (README.md, "Limits").
const (
	CallTimeout  = 120 * time.Second
	MaxPlaylists = 500
	MaxTracks    = 20000
	MaxString    = 500
	MaxName      = 200
	FetchTimeout = 20 * time.Second
	MaxFetch     = 10 << 20
	MaxSleep     = 10 * time.Second
	MaxStore     = 64 << 10
	MaxInput     = 50 << 20 // a file given to an importer
)

// Input is what the user gave an importer.
type Input struct {
	Kind string // "file", "text", "url"
	Path string // file
	Data []byte // file
	Text string // text
	URL  string // url
}

// Track is a song of a plugin's result.
type Track struct {
	Artist     string  `json:"artist,omitempty"`
	Title      string  `json:"title,omitempty"`
	Album      string  `json:"album,omitempty"`
	DurationMs float64 `json:"durationMs,omitempty"`
	File       string  `json:"file,omitempty"`
}

type Playlist struct {
	Name   string  `json:"name"`
	Tracks []Track `json:"tracks"`
}

// Result is what importFrom or generate returned, checked and cut to the limits.
type Result struct {
	Playlists []Playlist `json:"playlists"`
	Skipped   []string   `json:"skipped,omitempty"`
}

// CollTrack is a track as mb.collection.tracks() gives it.
type CollTrack struct {
	ID          string `json:"id"`
	Artist      string `json:"artist,omitempty"`
	AlbumArtist string `json:"albumArtist,omitempty"`
	Title       string `json:"title,omitempty"`
	Album       string `json:"album,omitempty"`
	Year        int    `json:"year,omitempty"`
	Genre       string `json:"genre,omitempty"`
	Track       int    `json:"track,omitempty"`
	Disc        int    `json:"disc,omitempty"`
	DurationMs  int64  `json:"durationMs,omitempty"`
	Format      string `json:"format,omitempty"`
	Where       string `json:"where"`
	File        string `json:"file"`
}

// CollTracks turns the collection's files (not the "no file" songs of playlists) into the plugin form.
func CollTracks(tracks []collection.Track) []CollTrack {
	out := make([]CollTrack, 0, len(tracks))
	for _, t := range tracks {
		if t.State == collection.NoFile {
			continue
		}
		out = append(out, CollTrack{ID: t.ID, Artist: t.Artist, AlbumArtist: t.AlbumArtist, Title: t.Title, Album: t.Album,
			Year: t.Year, Genre: t.Genre, Track: t.Track, Disc: t.Disc, DurationMs: t.DurationMs, Format: t.Format,
			Where: string(t.State), File: playlists.FileKey(t)})
	}
	return out
}

// Store keeps a plugin's mb.store values.
type Store interface {
	Load(id string) map[string]json.RawMessage
	Save(id string, values map[string]json.RawMessage) error
}

// MemStore is a Store for the command line and tests.
type MemStore struct {
	mu sync.Mutex
	m  map[string]map[string]json.RawMessage
}

func (s *MemStore) Load(id string) map[string]json.RawMessage {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := map[string]json.RawMessage{}
	for k, v := range s.m[id] {
		out[k] = v
	}
	return out
}

func (s *MemStore) Save(id string, v map[string]json.RawMessage) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.m == nil {
		s.m = map[string]map[string]json.RawMessage{}
	}
	s.m[id] = v
	return nil
}

// Env is what the program gives a run.
type Env struct {
	Lang     string                // "en" or "ru"
	Version  string                // the program's version, for the User-Agent
	Tracks   func() []CollTrack    // the collection, for "collection": "read"
	Store    Store                 // nil: a fresh memory store
	Log      func(line string)     // mb.log, console.log
	Progress func(done, total int) // mb.progress
	Client   *http.Client          // nil: the default one (tests put their own)
	Timeout  time.Duration         // 0: CallTimeout
}

// Error is a plugin's failure: its message and, when known, the line of main.js.
type Error struct {
	Msg  string `json:"error"`
	Line int    `json:"line,omitempty"`
}

func (e *Error) Error() string {
	if e.Line > 0 {
		return fmt.Sprintf("line %d: %s", e.Line, e.Msg)
	}
	return e.Msg
}

// Check loads main.js and sees that it gives the function its kind needs.
func Check(m Manifest, src []byte) error {
	_, _, err := prepare(context.Background(), m, src, Env{})
	return err
}

// Run calls the plugin: importFrom(input, mb) for an importer, generate(mb) for a generator.
func Run(ctx context.Context, m Manifest, src []byte, in *Input, env Env) (Result, error) {
	if env.Timeout == 0 {
		env.Timeout = CallTimeout
	}
	ctx, cancel := context.WithTimeout(ctx, env.Timeout)
	defer cancel()
	r, fn, err := prepare(ctx, m, src, env)
	if err != nil {
		return Result{}, err
	}
	stop := context.AfterFunc(ctx, func() {
		if errors.Is(ctx.Err(), context.DeadlineExceeded) {
			r.vm.Interrupt(fmt.Sprintf("stopped: the plugin ran longer than %d s", int(env.Timeout.Seconds())))
		} else {
			r.vm.Interrupt("stopped")
		}
	})
	defer stop()
	var args []goja.Value
	if m.Kind == "importer" {
		if in == nil {
			return Result{}, errors.New("an importer needs a file, a text or a link")
		}
		v, err := r.input(in)
		if err != nil {
			return Result{}, err
		}
		args = append(args, v)
	}
	args = append(args, r.mb)
	v, err := r.call(fn, args...)
	if err != nil {
		return Result{}, err
	}
	return r.result(v)
}

type runner struct {
	ctx  context.Context
	vm   *goja.Runtime
	m    Manifest
	env  Env
	mb   *goja.Object
	main string
}

var lineRe = regexp.MustCompile(`(?:Line |:)(\d+):\d+`)

// fail turns a JavaScript failure into an Error with the line of main.js where it happened.
func (r *runner) fail(err error) error {
	var ie *goja.InterruptedError
	if errors.As(err, &ie) {
		return &Error{Msg: fmt.Sprint(ie.Value())}
	}
	var ex *goja.Exception
	if errors.As(err, &ex) {
		return r.failValue(ex.Value(), ex.String())
	}
	var se *goja.CompilerSyntaxError
	if errors.As(err, &se) {
		e := &Error{Msg: "syntax error: " + se.Message}
		if se.File != nil {
			e.Line = se.File.Position(se.Offset).Line
		}
		return e
	}
	e := &Error{Msg: err.Error()}
	if m := lineRe.FindStringSubmatch(err.Error()); m != nil {
		e.Line, _ = strconv.Atoi(m[1])
	}
	return e
}

// failValue reads a thrown value: an Error's message, and the line from its stack.
func (r *runner) failValue(v goja.Value, stack string) error {
	e := &Error{Msg: "failed"}
	if v != nil && !goja.IsUndefined(v) && !goja.IsNull(v) {
		e.Msg = v.String()
		if o, ok := v.(*goja.Object); ok {
			if msg := o.Get("message"); msg != nil && !goja.IsUndefined(msg) {
				e.Msg = msg.String()
			}
			if s := o.Get("stack"); s != nil && !goja.IsUndefined(s) {
				stack = s.String() + "\n" + stack
			}
		}
	}
	for _, l := range strings.Split(stack, "\n") {
		if i := strings.Index(l, r.main+":"); i >= 0 {
			if m := lineRe.FindStringSubmatch(l[i+len(r.main):]); m != nil {
				e.Line, _ = strconv.Atoi(m[1])
				break
			}
		}
	}
	return e
}

func prepare(ctx context.Context, m Manifest, src []byte, env Env) (*runner, goja.Callable, error) {
	r := &runner{ctx: ctx, vm: goja.New(), m: m, env: env, main: m.MainFile()}
	if env.Store == nil {
		r.env.Store = &MemStore{}
	}
	if env.Log == nil {
		r.env.Log = func(string) {}
	}
	if env.Progress == nil {
		r.env.Progress = func(int, int) {}
	}
	if env.Lang != "ru" {
		r.env.Lang = "en"
	}
	vm := r.vm
	exports := vm.NewObject()
	module := vm.NewObject()
	_ = module.Set("exports", exports)
	_ = vm.Set("exports", exports)
	_ = vm.Set("module", module)
	r.mb = r.makeMB()
	console := vm.NewObject()
	for _, k := range []string{"log", "info", "warn", "error", "debug"} {
		_ = console.Set(k, r.mb.Get("log"))
	}
	_ = vm.Set("console", console)
	prog, err := goja.Compile(r.main, strings.TrimPrefix(string(src), "\ufeff"), false)
	if err != nil {
		return nil, nil, r.fail(err)
	}
	if _, err := vm.RunProgram(prog); err != nil {
		return nil, nil, r.fail(err)
	}
	name := "importFrom"
	if m.Kind == "generator" {
		name = "generate"
	}
	ex := module.Get("exports")
	if ex == nil || goja.IsUndefined(ex) || goja.IsNull(ex) {
		return nil, nil, &Error{Msg: "module.exports is empty"}
	}
	fn, ok := goja.AssertFunction(ex.ToObject(vm).Get(name))
	if !ok {
		return nil, nil, &Error{Msg: fmt.Sprintf("main.js must set exports.%s = async function (…) {…} (a %s)", name, m.Kind)}
	}
	return r, fn, nil
}

// call runs fn and waits for its promise; every promise of mb settles before its function returns,
// so a promise still pending at the end waits for nothing that will ever come.
func (r *runner) call(fn goja.Callable, args ...goja.Value) (goja.Value, error) {
	v, err := fn(goja.Undefined(), args...)
	if err != nil {
		return nil, r.fail(err)
	}
	if p, ok := v.Export().(*goja.Promise); ok {
		switch p.State() {
		case goja.PromiseStateFulfilled:
			return p.Result(), nil
		case goja.PromiseStateRejected:
			return nil, r.failValue(p.Result(), "")
		default:
			return nil, &Error{Msg: "the function's promise never settled (a Promise that nothing resolves?)"}
		}
	}
	return v, nil
}

// resolved and rejected make settled promises: mb's work is done by the time they are returned.
func (r *runner) resolved(v any) goja.Value {
	p, res, _ := r.vm.NewPromise()
	_ = res(v)
	return r.vm.ToValue(p)
}

func (r *runner) rejected(err error) goja.Value {
	p, _, rej := r.vm.NewPromise()
	_ = rej(r.vm.NewGoError(err))
	return r.vm.ToValue(p)
}

// throw raises a JavaScript Error from a function of mb.
func (r *runner) throw(f string, a ...any) {
	panic(r.vm.NewGoError(fmt.Errorf(f, a...)))
}

// fromJSON makes a plain JavaScript value (objects, arrays) of a JSON text.
func (r *runner) fromJSON(b []byte) goja.Value {
	parse, _ := goja.AssertFunction(r.vm.Get("JSON").ToObject(r.vm).Get("parse"))
	v, err := parse(goja.Undefined(), r.vm.ToValue(string(b)))
	if err != nil {
		panic(err)
	}
	return v
}

func (r *runner) toJSON(v goja.Value) (string, bool) {
	str, _ := goja.AssertFunction(r.vm.Get("JSON").ToObject(r.vm).Get("stringify"))
	s, err := str(goja.Undefined(), v)
	if err != nil {
		panic(err)
	}
	if goja.IsUndefined(s) {
		return "", false
	}
	return s.String(), true
}

func (r *runner) bytesValue(b []byte) goja.Value {
	u8, err := r.vm.New(r.vm.Get("Uint8Array"), r.vm.ToValue(r.vm.NewArrayBuffer(b)))
	if err != nil {
		panic(err)
	}
	return u8
}

func (r *runner) set(o *goja.Object, name string, fn func(goja.FunctionCall) goja.Value) {
	_ = o.Set(name, fn)
}

func (r *runner) makeMB() *goja.Object {
	vm := r.vm
	mb := vm.NewObject()
	_ = mb.Set("api", API)
	_ = mb.Set("lang", r.env.Lang)
	r.set(mb, "log", func(c goja.FunctionCall) goja.Value {
		parts := make([]string, len(c.Arguments))
		for i, a := range c.Arguments {
			if o, ok := a.(*goja.Object); ok && o.ClassName() != "Error" && o.ClassName() != "Function" {
				if s, ok := r.toJSON(a); ok {
					parts[i] = s
					continue
				}
			}
			parts[i] = a.String()
		}
		line := strings.Join(parts, " ")
		if utf8.RuneCountInString(line) > 2000 {
			line = string([]rune(line)[:2000]) + "…"
		}
		r.env.Log(line)
		return goja.Undefined()
	})
	r.set(mb, "progress", func(c goja.FunctionCall) goja.Value {
		r.env.Progress(int(c.Argument(0).ToInteger()), int(c.Argument(1).ToInteger()))
		return goja.Undefined()
	})
	r.set(mb, "sleep", func(c goja.FunctionCall) goja.Value {
		d := time.Duration(c.Argument(0).ToInteger()) * time.Millisecond
		d = min(max(d, 0), MaxSleep)
		t := time.NewTimer(d)
		defer t.Stop()
		select {
		case <-t.C:
		case <-r.ctx.Done():
		}
		return r.resolved(goja.Undefined())
	})
	r.set(mb, "fetch", func(c goja.FunctionCall) goja.Value {
		v, err := r.fetch(c.Argument(0).String(), c.Argument(1))
		if err != nil {
			return r.rejected(fmt.Errorf("mb.fetch: %v", err))
		}
		return r.resolved(v)
	})

	coll := vm.NewObject()
	r.set(coll, "tracks", func(goja.FunctionCall) goja.Value {
		if r.m.Permissions.Collection != "read" || r.env.Tracks == nil {
			return r.rejected(errors.New(`mb.collection.tracks: the plugin needs "permissions": {"collection": "read"}`))
		}
		b, _ := json.Marshal(r.env.Tracks())
		return r.resolved(r.fromJSON(b))
	})
	_ = mb.Set("collection", coll)

	store := vm.NewObject()
	r.set(store, "get", func(c goja.FunctionCall) goja.Value {
		v, ok := r.env.Store.Load(r.m.ID)[c.Argument(0).String()]
		if !ok {
			return r.resolved(goja.Undefined())
		}
		return r.resolved(r.fromJSON(v))
	})
	r.set(store, "set", func(c goja.FunctionCall) goja.Value {
		vals := r.env.Store.Load(r.m.ID)
		key := c.Argument(0).String()
		if s, ok := r.toJSON(c.Argument(1)); ok {
			vals[key] = json.RawMessage(s)
		} else {
			delete(vals, key)
		}
		if b, _ := json.Marshal(vals); len(b) > MaxStore {
			return r.rejected(errors.New("mb.store: over 64 KB"))
		}
		if err := r.env.Store.Save(r.m.ID, vals); err != nil {
			return r.rejected(fmt.Errorf("mb.store: %v", err))
		}
		return r.resolved(goja.Undefined())
	})
	_ = mb.Set("store", store)

	text := vm.NewObject()
	r.set(text, "lines", func(c goja.FunctionCall) goja.Value {
		l := playlists.Lines(c.Argument(0).String())
		if l == nil {
			l = []string{}
		}
		b, _ := json.Marshal(l)
		return r.fromJSON(b)
	})
	r.set(text, "artistTitle", func(c goja.FunctionCall) goja.Value {
		e, ok := playlists.ArtistTitle(c.Argument(0).String())
		if !ok {
			return goja.Null()
		}
		o := vm.NewObject()
		_ = o.Set("artist", e.Artist)
		_ = o.Set("title", e.Title)
		if e.DurationMs > 0 {
			_ = o.Set("durationMs", e.DurationMs)
		}
		return o
	})
	r.set(text, "duration", func(c goja.FunctionCall) goja.Value {
		if ms := playlists.Duration(c.Argument(0).String()); ms > 0 {
			return vm.ToValue(ms)
		}
		return goja.Null()
	})
	r.set(text, "csv", func(c goja.FunctionCall) goja.Value {
		var delim rune
		if o, ok := c.Argument(1).(*goja.Object); ok {
			if d := o.Get("delimiter"); d != nil && !goja.IsUndefined(d) {
				if s := []rune(d.String()); len(s) == 1 {
					delim = s[0]
				} else {
					r.throw("mb.text.csv: delimiter is one character")
				}
			}
		}
		rows, _ := playlists.ReadCSV(c.Argument(0).String(), delim)
		if rows == nil {
			rows = [][]string{}
		}
		b, _ := json.Marshal(rows)
		return r.fromJSON(b)
	})
	_ = mb.Set("text", text)
	return mb
}

func (r *runner) input(in *Input) (goja.Value, error) {
	o := r.vm.NewObject()
	_ = o.Set("kind", in.Kind)
	switch in.Kind {
	case "file":
		if !contains(r.m.Input, "file") {
			return nil, errors.New("this plugin doesn't take files")
		}
		ext := strings.TrimPrefix(strings.ToLower(filepath.Ext(in.Path)), ".")
		if !contains(r.m.Files, ext) {
			return nil, fmt.Errorf("this plugin takes .%s files", strings.Join(r.m.Files, ", ."))
		}
		if len(in.Data) > MaxInput {
			return nil, errors.New("the file is over 50 MB")
		}
		data := in.Data
		_ = o.Set("name", filepath.Base(in.Path))
		_ = o.Set("ext", ext)
		_ = o.Set("size", len(data))
		r.set(o, "text", func(goja.FunctionCall) goja.Value { return r.resolved(playlists.Decode(data)) })
		r.set(o, "bytes", func(goja.FunctionCall) goja.Value { return r.resolved(r.bytesValue(data)) })
	case "text":
		if !contains(r.m.Input, "text") {
			return nil, errors.New("this plugin doesn't take text")
		}
		t := in.Text
		r.set(o, "text", func(goja.FunctionCall) goja.Value { return r.resolved(t) })
	case "url":
		if !contains(r.m.Input, "url") {
			return nil, errors.New("this plugin doesn't take links")
		}
		u, err := CheckURL(in.URL, r.m.URLs)
		if err != nil {
			return nil, err
		}
		_ = o.Set("url", u.String())
	default:
		return nil, fmt.Errorf("unknown input %q", in.Kind)
	}
	return o, nil
}

func contains(l []string, s string) bool {
	for _, x := range l {
		if x == s {
			return true
		}
	}
	return false
}

func (r *runner) fetch(raw string, opts goja.Value) (goja.Value, error) {
	u, err := CheckURL(raw, r.m.Permissions.Net)
	if err != nil {
		return nil, fmt.Errorf("%v (permissions.net)", err)
	}
	method, timeout := "GET", FetchTimeout
	var body io.Reader
	headers := map[string]string{}
	if o, ok := opts.(*goja.Object); ok {
		if v := o.Get("method"); v != nil && !goja.IsUndefined(v) {
			method = strings.ToUpper(v.String())
		}
		if v := o.Get("body"); v != nil && !goja.IsUndefined(v) && !goja.IsNull(v) {
			body = strings.NewReader(v.String())
		}
		if v := o.Get("timeoutMs"); v != nil && !goja.IsUndefined(v) {
			if t := time.Duration(v.ToInteger()) * time.Millisecond; t > 0 && t < timeout {
				timeout = t
			}
		}
		if v, ok := o.Get("headers").(*goja.Object); ok {
			for _, k := range v.Keys() {
				headers[k] = v.Get(k).String()
			}
		}
	}
	if method != "GET" && method != "POST" {
		return nil, fmt.Errorf("method %s: GET or POST", method)
	}
	ctx, cancel := context.WithTimeout(r.ctx, timeout)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, method, u.String(), body)
	if err != nil {
		return nil, err
	}
	for k, v := range headers {
		req.Header.Set(k, v)
	}
	req.Header.Set("User-Agent", fmt.Sprintf("Melobox/%s (plugin %s)", r.env.Version, r.m.ID))
	base := r.env.Client
	if base == nil {
		base = http.DefaultClient
	}
	client := *base
	client.Jar = nil
	client.CheckRedirect = func(req *http.Request, via []*http.Request) error {
		if len(via) >= 10 {
			return errors.New("too many redirects")
		}
		if req.URL.Scheme != "https" || !HostAllowed(req.URL.Hostname(), r.m.Permissions.Net) {
			return fmt.Errorf("redirected to %s, which is not in permissions.net", req.URL.Host)
		}
		return nil
	}
	res, err := client.Do(req)
	if err != nil {
		if ctx.Err() != nil && r.ctx.Err() == nil {
			return nil, fmt.Errorf("%s didn't answer in %d s", u.Host, int(timeout.Seconds()))
		}
		return nil, err
	}
	defer res.Body.Close()
	data, err := io.ReadAll(io.LimitReader(res.Body, MaxFetch+1))
	if err != nil {
		return nil, err
	}
	if len(data) > MaxFetch {
		return nil, errors.New("the answer is over 10 MB")
	}
	o := r.vm.NewObject()
	_ = o.Set("status", res.StatusCode)
	_ = o.Set("url", res.Request.URL.String())
	h := r.vm.NewObject()
	for k, v := range res.Header {
		_ = h.Set(strings.ToLower(k), strings.Join(v, ", "))
	}
	_ = o.Set("headers", h)
	text := func() string {
		if utf8.Valid(data) {
			return string(data)
		}
		return playlists.Decode(data)
	}
	r.set(o, "text", func(goja.FunctionCall) goja.Value { return r.resolved(text()) })
	r.set(o, "bytes", func(goja.FunctionCall) goja.Value { return r.resolved(r.bytesValue(data)) })
	r.set(o, "json", func(goja.FunctionCall) goja.Value {
		var probe any
		if err := json.Unmarshal(data, &probe); err != nil {
			return r.rejected(fmt.Errorf("the answer is not JSON: %v", err))
		}
		return r.resolved(r.fromJSON(data))
	})
	return o, nil
}

// result checks what the plugin returned and cuts it to the limits.
func (r *runner) result(v goja.Value) (Result, error) {
	if v == nil || goja.IsUndefined(v) || goja.IsNull(v) {
		return Result{}, &Error{Msg: "the function returned nothing; it returns { playlists: [...] }"}
	}
	s, ok := r.toJSON(v)
	if !ok {
		return Result{}, &Error{Msg: "the function returned nothing; it returns { playlists: [...] }"}
	}
	var raw struct {
		Playlists []struct {
			Name   any   `json:"name"`
			Tracks []any `json:"tracks"`
		} `json:"playlists"`
		Skipped []any `json:"skipped"`
	}
	if err := json.Unmarshal([]byte(s), &raw); err != nil {
		return Result{}, &Error{Msg: "the result must be { playlists: [{ name, tracks: [...] }] }: " + err.Error()}
	}
	if len(raw.Playlists) > MaxPlaylists {
		return Result{}, &Error{Msg: fmt.Sprintf("%d playlists: at most %d in one result", len(raw.Playlists), MaxPlaylists)}
	}
	out := Result{Playlists: []Playlist{}, Skipped: []string{}}
	for _, x := range raw.Skipped {
		if len(out.Skipped) < 1000 {
			out.Skipped = append(out.Skipped, cut(fmt.Sprint(x), MaxString))
		}
	}
	for i, p := range raw.Playlists {
		name, _ := p.Name.(string)
		name = cut(strings.Join(strings.Fields(name), " "), MaxName)
		if name == "" {
			return Result{}, &Error{Msg: fmt.Sprintf("playlists[%d] has no name", i)}
		}
		if len(p.Tracks) > MaxTracks {
			return Result{}, &Error{Msg: fmt.Sprintf("playlist %q has %d tracks: at most %d", name, len(p.Tracks), MaxTracks)}
		}
		pl := Playlist{Name: name, Tracks: make([]Track, 0, len(p.Tracks))}
		bad := 0
		for _, t := range p.Tracks {
			o, ok := t.(map[string]any)
			if !ok {
				bad++
				continue
			}
			str := func(k string) string {
				s, _ := o[k].(string)
				return cut(strings.TrimSpace(s), MaxString)
			}
			tr := Track{Artist: str("artist"), Title: str("title"), Album: str("album"), File: str("file")}
			if d, ok := o["durationMs"].(float64); ok && d > 0 && d < 1e8 {
				tr.DurationMs = float64(int64(d))
			}
			if tr.File == "" && (tr.Artist == "" || tr.Title == "") {
				bad++
				continue
			}
			pl.Tracks = append(pl.Tracks, tr)
		}
		if bad > 0 {
			r.env.Log(fmt.Sprintf("playlist %q: %d tracks without artist + title or file were left out", name, bad))
		}
		out.Playlists = append(out.Playlists, pl)
	}
	return out, nil
}

func cut(s string, n int) string {
	if utf8.RuneCountInString(s) <= n {
		return s
	}
	return string([]rune(s)[:n])
}

// Entries turns a result into playlists for matching (paths stay in File: Parsed.Resolve finds them).
func (res Result) Parsed() playlists.Parsed {
	p := playlists.Parsed{Kind: "plugin", Skipped: res.Skipped}
	for _, pl := range res.Playlists {
		x := playlists.Playlist{Name: pl.Name, Entries: make([]playlists.Entry, 0, len(pl.Tracks))}
		for _, t := range pl.Tracks {
			x.Entries = append(x.Entries, playlists.Entry{Artist: t.Artist, Title: t.Title, Album: t.Album, DurationMs: int64(t.DurationMs), File: t.File})
			p.Lines++
		}
		p.Playlists = append(p.Playlists, x)
	}
	if p.Skipped == nil {
		p.Skipped = []string{}
	}
	return p
}
