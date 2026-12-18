package yadisk

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"sync"
	"testing"
	"time"

	"melobox.app/desktop/internal/s3"
)

// fakeDisk is a tiny Yandex Disk: the REST API plus download / upload links on the same server.
type fakeDisk struct {
	mu        sync.Mutex
	files     map[string][]byte // "disk:/a/b.mp3"
	dirs      map[string]bool
	downloads int // requests for a download link
	ranges    []string
	srv       *httptest.Server
}

func newFake(t *testing.T) (*fakeDisk, *Client) {
	f := &fakeDisk{files: map[string][]byte{}, dirs: map[string]bool{"disk:/": true}}
	f.srv = httptest.NewServer(f)
	t.Cleanup(f.srv.Close)
	c := New("TOKEN")
	c.Base = f.srv.URL + "/v1/disk"
	return f, c
}

func (f *fakeDisk) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	defer f.mu.Unlock()
	q := r.URL.Query()
	if strings.HasPrefix(r.URL.Path, "/v1/") && r.Header.Get("Authorization") != "OAuth TOKEN" {
		w.WriteHeader(401)
		io.WriteString(w, `{"error":"UnauthorizedError","message":"Не авторизован."}`)
		return
	}
	switch {
	case r.URL.Path == "/v1/disk/resources/files":
		if q.Get("media_type") != "audio,image" {
			w.WriteHeader(400)
			return
		}
		var items []map[string]any
		for p, b := range f.files {
			items = append(items, map[string]any{"path": p, "size": len(b), "md5": fmt.Sprintf("m%d", len(b))})
		}
		off := 0
		fmt.Sscan(q.Get("offset"), &off)
		if off > len(items) {
			off = len(items)
		}
		json.NewEncoder(w).Encode(map[string]any{"items": items[off:]})
	case r.URL.Path == "/v1/disk/resources/download":
		if _, ok := f.files[q.Get("path")]; !ok {
			w.WriteHeader(404)
			io.WriteString(w, `{"error":"DiskNotFoundError","message":"Не удалось найти запрошенный ресурс."}`)
			return
		}
		f.downloads++
		json.NewEncoder(w).Encode(map[string]string{"href": f.srv.URL + "/get?p=" + url.QueryEscape(q.Get("path")), "method": "GET"})
	case r.URL.Path == "/get":
		b := f.files[q.Get("p")]
		if rg := r.Header.Get("Range"); rg != "" {
			f.ranges = append(f.ranges, rg)
			var a, e int
			fmt.Sscanf(rg, "bytes=%d-%d", &a, &e)
			if e >= len(b) {
				e = len(b) - 1
			}
			w.WriteHeader(206)
			w.Write(b[a : e+1])
			return
		}
		w.Write(b)
	case r.URL.Path == "/v1/disk/resources" && r.Method == "PUT":
		p := q.Get("path")
		parent := p[:strings.LastIndex(p, "/")]
		if parent == "disk:" {
			parent = "disk:/"
		}
		if !f.dirs[parent] {
			w.WriteHeader(409)
			io.WriteString(w, `{"error":"DiskPathDoesntExistsError"}`)
			return
		}
		if f.dirs[p] {
			w.WriteHeader(409)
			io.WriteString(w, `{"error":"DiskPathPointsToExistentDirectoryError"}`)
			return
		}
		f.dirs[p] = true
		w.WriteHeader(201)
	case r.URL.Path == "/v1/disk/resources/upload":
		p := q.Get("path")
		if !f.dirs[p[:strings.LastIndex(p, "/")]] && !strings.HasPrefix(p, "disk:/") {
			w.WriteHeader(409)
			return
		}
		json.NewEncoder(w).Encode(map[string]string{"href": f.srv.URL + "/put?p=" + url.QueryEscape(p), "method": "PUT"})
	case r.URL.Path == "/put":
		b, _ := io.ReadAll(r.Body)
		f.files[q.Get("p")] = b
		w.WriteHeader(201)
	case r.URL.Path == "/v1/disk/resources" && r.Method == "DELETE":
		if _, ok := f.files[q.Get("path")]; !ok {
			w.WriteHeader(404)
			return
		}
		delete(f.files, q.Get("path"))
		w.WriteHeader(204)
	default:
		w.WriteHeader(400)
	}
}

func TestUploadCreatesFoldersAndListReadsItBack(t *testing.T) {
	f, c := newFake(t)
	ctx := context.Background()
	if err := c.Put(ctx, "Music/Кино/01 Кукушка.mp3", strings.NewReader("0123456789"), 10, "audio/mpeg"); err != nil {
		t.Fatal(err)
	}
	if err := c.Put(ctx, "Music/Кино/cover.jpg", strings.NewReader("jpg"), 3, "image/jpeg"); err != nil {
		t.Fatal(err)
	}
	if !f.dirs["disk:/Music"] || !f.dirs["disk:/Music/Кино"] || string(f.files["disk:/Music/Кино/01 Кукушка.mp3"]) != "0123456789" {
		t.Fatalf("dirs %v files %v", f.dirs, f.files)
	}
	objs, err := c.List(ctx)
	if err != nil || len(objs) != 2 {
		t.Fatal(objs, err)
	}
	for _, o := range objs {
		if o.Key == "Music/Кино/01 Кукушка.mp3" && (o.Size != 10 || o.ETag != "m10") {
			t.Errorf("%+v", o)
		}
	}
}

func TestRangesReuseTheDownloadLink(t *testing.T) {
	f, c := newFake(t)
	f.files["disk:/a.flac"] = []byte("0123456789")
	ctx := context.Background()
	b, err := c.GetRange(ctx, "a.flac", 2, 5)
	if err != nil || string(b) != "2345" {
		t.Fatalf("%q %v", b, err)
	}
	b, _ = c.GetRange(ctx, "a.flac", 8, 100)
	if string(b) != "89" || f.downloads != 1 {
		t.Fatalf("%q, %d link requests", b, f.downloads)
	}
	c.Now = func() time.Time { return time.Now().Add(time.Hour) } // the link is old: a new one
	c.GetRange(ctx, "a.flac", 0, 0)
	if f.downloads != 2 {
		t.Errorf("%d link requests", f.downloads)
	}
}

func TestErrorsLookLikeS3s(t *testing.T) {
	_, c := newFake(t)
	if _, err := c.Get(context.Background(), "Melobox/collection.json", 100); !s3.IsNotFound(err) {
		t.Errorf("missing file: %v", err)
	}
	c.Token = "wrong"
	if _, err := c.List(context.Background()); !s3.IsAccessDenied(err) {
		t.Errorf("bad token: %v", err)
	}
}

func TestDeleteAndMissing(t *testing.T) {
	f, c := newFake(t)
	f.files["disk:/x.mp3"] = []byte("x")
	if err := c.Delete(context.Background(), "x.mp3"); err != nil || len(f.files) != 0 {
		t.Fatal(err)
	}
	if err := c.Delete(context.Background(), "x.mp3"); err != nil {
		t.Errorf("deleting a missing file: %v", err)
	}
}

func TestDeviceCodeSignIn(t *testing.T) {
	polls := 0
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		r.ParseForm()
		switch r.URL.Path {
		case "/device/code":
			if r.Form.Get("client_id") != "ID" || r.Form.Get("scope") != ScopeRead {
				w.WriteHeader(400)
				return
			}
			io.WriteString(w, `{"device_code":"DC","user_code":"ABCD1234","verification_url":"https://oauth.yandex.ru/device","interval":1,"expires_in":300}`)
		case "/token":
			if r.Form.Get("grant_type") == "refresh_token" {
				io.WriteString(w, `{"access_token":"A2","expires_in":31536000}`)
				return
			}
			if r.Form.Get("code") != "DC" || r.Form.Get("client_secret") != "SECRET" {
				w.WriteHeader(400)
				return
			}
			if polls++; polls < 2 {
				w.WriteHeader(400)
				io.WriteString(w, `{"error":"authorization_pending","error_description":"User has not yet authorized your application"}`)
				return
			}
			io.WriteString(w, `{"token_type":"bearer","access_token":"A1","refresh_token":"R1","expires_in":31536000}`)
		}
	}))
	defer srv.Close()
	app := App{ClientID: "ID", ClientSecret: "SECRET", Base: srv.URL}
	ctx := context.Background()
	code, err := app.Start(ctx, ScopeRead, "Melobox")
	if err != nil || code.UserCode != "ABCD1234" || code.URL != "https://oauth.yandex.ru/device" {
		t.Fatal(code, err)
	}
	tok, err := app.Wait(ctx, code)
	if err != nil || tok.Access != "A1" || tok.Refresh != "R1" || time.Until(tok.Expires) < 300*24*time.Hour {
		t.Fatal(tok, err)
	}
	tok, err = app.Renew(ctx, tok)
	if err != nil || tok.Access != "A2" || tok.Refresh != "R1" {
		t.Fatal(tok, err)
	}
}
