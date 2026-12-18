package onedrive

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"

	"melobox.app/desktop/internal/oauth"
	"melobox.app/desktop/internal/s3"
)

// fakeGraph is a tiny OneDrive: files by path, upload sessions, a delta list, a download host.
type fakeGraph struct {
	mu       sync.Mutex
	files    map[string][]byte // "Music/Кино/01.mp3"
	sessions map[string]string // session → path
	chunks   []string          // Content-Range of each chunk
	authOnDL bool              // the download host got an Authorization header
	srv, dl  *httptest.Server
	tokens   int
}

func newFake(t *testing.T) (*fakeGraph, *Client) {
	f := &fakeGraph{files: map[string][]byte{}, sessions: map[string]string{}}
	f.dl = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		f.mu.Lock()
		defer f.mu.Unlock()
		if r.Header.Get("Authorization") != "" {
			f.authOnDL = true
		}
		b := f.files[r.URL.Query().Get("p")]
		if rg := r.Header.Get("Range"); rg != "" {
			var a, e int
			fmt.Sscanf(rg, "bytes=%d-%d", &a, &e)
			e = min(e, len(b)-1)
			w.WriteHeader(206)
			w.Write(b[a : e+1])
			return
		}
		w.Write(b)
	}))
	f.srv = httptest.NewServer(f)
	t.Cleanup(f.srv.Close)
	t.Cleanup(f.dl.Close)
	c := New(App{ClientID: "ID", TokenURL: f.srv.URL + "/token"}, oauth.Token{Access: "A", Refresh: "R", Expires: time.Now().Add(time.Hour)})
	c.Base = f.srv.URL + "/v1.0"
	c.Chunk = 4
	return f, c
}

func (f *fakeGraph) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	defer f.mu.Unlock()
	p := r.URL.Path
	if p == "/token" {
		r.ParseForm()
		f.tokens++
		if r.Form.Get("scope") != Scope || r.Form.Get("client_secret") != "" {
			w.WriteHeader(400)
			return
		}
		io.WriteString(w, `{"access_token":"A","refresh_token":"R2","expires_in":3600}`)
		return
	}
	if s, ok := strings.CutPrefix(p, "/session/"); ok { // pre-authorized: no bearer token
		if r.Method == "DELETE" {
			w.WriteHeader(204)
			return
		}
		f.chunks = append(f.chunks, r.Header.Get("Content-Range"))
		b, _ := io.ReadAll(r.Body)
		f.files[f.sessions[s]] = append(f.files[f.sessions[s]], b...)
		w.WriteHeader(202)
		return
	}
	if r.Header.Get("Authorization") != "Bearer A" {
		w.WriteHeader(401)
		io.WriteString(w, `{"error":{"code":"InvalidAuthenticationToken","message":"Access token has expired."}}`)
		return
	}
	if key, ok := strings.CutPrefix(p, "/v1.0/me/drive/root:/"); ok {
		key, action, _ := strings.Cut(key, ":")
		switch {
		case action == "/content" && r.Method == "PUT":
			if r.URL.Query().Get("@microsoft.graph.conflictBehavior") != "replace" {
				w.WriteHeader(400)
				return
			}
			f.files[key], _ = io.ReadAll(r.Body)
			w.WriteHeader(201)
			io.WriteString(w, `{}`)
		case action == "/content" && r.Method == "GET":
			if _, ok := f.files[key]; !ok {
				w.WriteHeader(404)
				io.WriteString(w, `{"error":{"code":"itemNotFound","message":"The resource could not be found."}}`)
				return
			}
			http.Redirect(w, r, f.dl.URL+"/dl?p="+urlq(key), http.StatusFound)
		case action == "/createUploadSession":
			s := fmt.Sprint(len(f.sessions))
			f.sessions[s] = key
			f.files[key] = nil
			json.NewEncoder(w).Encode(map[string]string{"uploadUrl": f.srv.URL + "/session/" + s})
		case action == "" && r.Method == "DELETE":
			if _, ok := f.files[key]; !ok {
				w.WriteHeader(404)
				return
			}
			delete(f.files, key)
			w.WriteHeader(204)
		default:
			w.WriteHeader(400)
		}
		return
	}
	switch p {
	case "/v1.0/me/drive/root/delta":
		// root, a folder tree, a deleted item, a non-music file; two pages
		page1 := `{"value":[{"id":"r","name":"root","root":{},"folder":{}},
			{"id":"m","name":"Music","folder":{},"parentReference":{"id":"r"}},
			{"id":"k","name":"Кино","folder":{},"parentReference":{"id":"m"}}],
			"@odata.nextLink":"` + f.srv.URL + `/v1.0/me/drive/root/delta?token=2"}`
		page2 := `{"value":[{"id":"f1","name":"01 Группа крови.flac","size":10,"file":{"hashes":{"quickXorHash":"QX"}},"parentReference":{"id":"k"}},
			{"id":"f2","name":"cover.jpg","size":3,"file":{"hashes":{"sha1Hash":"S1"}},"parentReference":{"id":"k"}},
			{"id":"f3","name":"notes.docx","size":5,"file":{},"parentReference":{"id":"r"}},
			{"id":"f4","name":"old.mp3","size":5,"file":{},"deleted":{},"parentReference":{"id":"r"}}],
			"@odata.deltaLink":"x"}`
		if r.URL.Query().Get("token") == "2" {
			io.WriteString(w, page2)
		} else {
			io.WriteString(w, page1)
		}
	case "/v1.0/me/drive":
		io.WriteString(w, `{"owner":{"user":{"displayName":"Me"}},"quota":{"total":5368709120,"used":1024}}`)
	default:
		w.WriteHeader(400)
	}
}

func urlq(s string) string {
	return strings.NewReplacer("%", "%25", " ", "%20", "&", "%26", "#", "%23").Replace(s)
}

func TestListPutsPathsTogetherAndKeepsOnlyMusic(t *testing.T) {
	_, c := newFake(t)
	objs, err := c.List(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	got := map[string]s3.Object{}
	for _, o := range objs {
		got[o.Key] = o
	}
	if len(got) != 2 || got["Music/Кино/01 Группа крови.flac"].ETag != "QX" || got["Music/Кино/cover.jpg"].ETag != "S1" {
		t.Fatalf("%+v", objs)
	}
}

func TestSmallAndChunkedUploadsAndDownloads(t *testing.T) {
	f, c := newFake(t)
	ctx := context.Background()
	if err := c.Put(ctx, "Melobox/collection.json", strings.NewReader(`{}`), 2, "application/json"); err != nil {
		t.Fatal(err)
	}
	big := "0123456789"
	c.Chunk = 4
	if err := c.putChunked(ctx, "Music/A & B/#1 track.mp3", strings.NewReader(big), int64(len(big))); err != nil {
		t.Fatal(err)
	}
	if string(f.files["Music/A & B/#1 track.mp3"]) != big || strings.Join(f.chunks, ",") != "bytes 0-3/10,bytes 4-7/10,bytes 8-9/10" {
		t.Fatalf("%q %v", f.files, f.chunks)
	}
	b, err := c.GetRange(ctx, "Music/A & B/#1 track.mp3", 2, 5)
	if err != nil || string(b) != "2345" {
		t.Fatalf("%q %v", b, err)
	}
	b, err = c.Get(ctx, "Melobox/collection.json", 100)
	if err != nil || string(b) != "{}" || f.authOnDL {
		t.Fatalf("%q %v, auth sent to the download host: %v", b, err, f.authOnDL)
	}
	if err := c.Delete(ctx, "Melobox/collection.json"); err != nil {
		t.Fatal(err)
	}
	if _, err := c.Get(ctx, "Melobox/collection.json", 100); !s3.IsNotFound(err) {
		t.Errorf("after delete: %v", err)
	}
	if err := c.Delete(ctx, "Melobox/collection.json"); err != nil {
		t.Errorf("deleting a missing file: %v", err)
	}
}

func TestTokenRenewalKeepsTheRotatedRefreshToken(t *testing.T) {
	f, c := newFake(t)
	c.tok.Expires = time.Now().Add(-time.Minute)
	var kept oauth.Token
	c.OnToken = func(t oauth.Token) { kept = t }
	i, err := c.Info(context.Background())
	if err != nil || i.Name != "Me" || i.Total != 5<<30 {
		t.Fatal(i, err)
	}
	if f.tokens != 1 || kept.Refresh != "R2" {
		t.Errorf("%d renewals, kept %+v", f.tokens, kept)
	}
	c.tok = oauth.Token{Access: "bad", Expires: time.Now().Add(time.Hour)}
	if _, err := c.List(context.Background()); !s3.IsAccessDenied(err) {
		t.Errorf("bad token: %v", err)
	}
}
