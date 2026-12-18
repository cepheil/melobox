package gdrive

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

// fakeDrive is a tiny Google Drive: files by ID with parents, resumable uploads, ranges.
type fakeDrive struct {
	mu       sync.Mutex
	files    map[string]*driveFile
	data     map[string][]byte
	next     int
	sessions map[string]string // session → file ID
	creates  int
	srv      *httptest.Server
	tokens   int
}

func newFake(t *testing.T) (*fakeDrive, *Client) {
	f := &fakeDrive{files: map[string]*driveFile{}, data: map[string][]byte{}, sessions: map[string]string{}}
	f.srv = httptest.NewServer(f)
	t.Cleanup(f.srv.Close)
	app := App{ClientID: "ID", ClientSecret: "S", TokenURL: f.srv.URL + "/token"}
	c := New(app, Token{Access: "A", Refresh: "R", Expires: time.Now().Add(time.Hour)})
	c.Base, c.UploadBase = f.srv.URL+"/drive/v3", f.srv.URL+"/upload/drive/v3"
	return f, c
}

func (f *fakeDrive) add(d driveFile, data []byte) string {
	f.next++
	d.ID = fmt.Sprintf("id%d", f.next)
	if d.MimeType != folderType {
		d.Size = fmt.Sprint(len(data))
		d.MD5 = fmt.Sprintf("md5-%d", len(data))
		f.data[d.ID] = data
	}
	f.files[d.ID] = &d
	return d.ID
}

func (f *fakeDrive) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if r.URL.Path == "/token" {
		r.ParseForm()
		f.tokens++
		io.WriteString(w, `{"access_token":"A","expires_in":3600}`)
		return
	}
	if r.Header.Get("Authorization") != "Bearer A" {
		w.WriteHeader(401)
		io.WriteString(w, `{"error":{"code":401,"message":"Invalid Credentials","errors":[{"reason":"authError"}]}}`)
		return
	}
	p := r.URL.Path
	switch {
	case p == "/drive/v3/files" && r.Method == "GET":
		var list []driveFile
		for _, d := range f.files {
			list = append(list, *d)
		}
		json.NewEncoder(w).Encode(map[string]any{"files": list})
	case p == "/drive/v3/files" && r.Method == "POST": // a folder
		var d driveFile
		json.NewDecoder(r.Body).Decode(&d)
		f.creates++
		json.NewEncoder(w).Encode(map[string]string{"id": f.add(d, nil)})
	case strings.HasPrefix(p, "/drive/v3/files/") && r.Method == "GET":
		id := strings.TrimPrefix(p, "/drive/v3/files/")
		b, ok := f.data[id]
		if !ok {
			w.WriteHeader(404)
			io.WriteString(w, `{"error":{"code":404,"message":"File not found","errors":[{"reason":"notFound"}]}}`)
			return
		}
		if rg := r.Header.Get("Range"); rg != "" {
			var a, e int
			fmt.Sscanf(rg, "bytes=%d-%d", &a, &e)
			e = min(e, len(b)-1)
			w.WriteHeader(206)
			w.Write(b[a : e+1])
			return
		}
		w.Write(b)
	case strings.HasPrefix(p, "/drive/v3/files/") && r.Method == "DELETE":
		id := strings.TrimPrefix(p, "/drive/v3/files/")
		delete(f.files, id)
		delete(f.data, id)
		w.WriteHeader(204)
	case p == "/upload/drive/v3/files" && r.Method == "POST", strings.HasPrefix(p, "/upload/drive/v3/files/") && r.Method == "PATCH":
		var d driveFile
		json.NewDecoder(r.Body).Decode(&d)
		id := strings.TrimPrefix(p, "/upload/drive/v3/files/")
		if r.Method == "POST" {
			id = f.add(d, nil)
			f.files[id].MimeType = r.Header.Get("X-Upload-Content-Type")
		}
		s := fmt.Sprintf("s%d", len(f.sessions))
		f.sessions[s] = id
		w.Header().Set("Location", f.srv.URL+"/session/"+s)
	case strings.HasPrefix(p, "/session/") && r.Method == "PUT":
		id := f.sessions[strings.TrimPrefix(p, "/session/")]
		b, _ := io.ReadAll(r.Body)
		d := f.files[id]
		f.data[id] = b
		d.Size, d.MD5 = fmt.Sprint(len(b)), fmt.Sprintf("md5-%d", len(b))
		json.NewEncoder(w).Encode(d)
	case p == "/drive/v3/about":
		io.WriteString(w, `{"user":{"emailAddress":"me@example.org","displayName":"Me"},"storageQuota":{"limit":"16106127360","usage":"1024"}}`)
	default:
		w.WriteHeader(400)
	}
}

func TestUploadMakesTheFolderTreeOnceAndListReadsIt(t *testing.T) {
	f, c := newFake(t)
	ctx := context.Background()
	var wg sync.WaitGroup
	for i := range 4 { // four uploads at once into the same new folders
		wg.Add(1)
		go func() {
			defer wg.Done()
			if err := c.Put(ctx, fmt.Sprintf("Music/Кино/0%d.mp3", i), strings.NewReader("0123456789"), 10, "audio/mpeg"); err != nil {
				t.Error(err)
			}
		}()
	}
	wg.Wait()
	if f.creates != 3 { // Melobox, Music, Кино
		t.Errorf("%d folders created", f.creates)
	}
	root := ""
	for id, d := range f.files {
		if d.Props["melobox"] == "root" {
			root = id
		}
	}
	if root == "" {
		t.Fatal("no marked Melobox folder")
	}
	// Someone else's file outside the folder is not ours.
	f.add(driveFile{Name: "other.mp3", Parents: []string{"elsewhere"}}, []byte("x"))
	c2 := New(c.App, c.tok)
	c2.Base, c2.UploadBase = c.Base, c.UploadBase
	objs, err := c2.List(ctx)
	if err != nil || len(objs) != 4 {
		t.Fatal(objs, err)
	}
	for _, o := range objs {
		if !strings.HasPrefix(o.Key, "Music/Кино/0") || o.Size != 10 || o.ETag != "md5-10" {
			t.Errorf("%+v", o)
		}
	}
}

func TestReplaceRangeGetDelete(t *testing.T) {
	f, c := newFake(t)
	ctx := context.Background()
	if err := c.Put(ctx, "Melobox/collection.json", strings.NewReader(`{"a":1}`), 7, "application/json"); err != nil {
		t.Fatal(err)
	}
	if err := c.Put(ctx, "Melobox/collection.json", strings.NewReader(`{"a":22}`), 8, "application/json"); err != nil {
		t.Fatal(err)
	}
	files := 0
	for _, d := range f.files {
		if d.MimeType != folderType {
			files++
		}
	}
	if files != 1 {
		t.Errorf("replacing made %d files", files)
	}
	b, err := c.Get(ctx, "Melobox/collection.json", 100)
	if err != nil || string(b) != `{"a":22}` {
		t.Fatalf("%s %v", b, err)
	}
	b, _ = c.GetRange(ctx, "Melobox/collection.json", 1, 3)
	if string(b) != `"a"` {
		t.Errorf("%q", b)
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

func TestExpiredTokenIsRenewedAndKept(t *testing.T) {
	f, c := newFake(t)
	c.tok = Token{Access: "old", Refresh: "R", Expires: time.Now().Add(-time.Minute)}
	var kept Token
	c.OnToken = func(t Token) { kept = t }
	if _, err := c.List(context.Background()); err != nil {
		t.Fatal(err)
	}
	if f.tokens != 1 || kept.Access != "A" || kept.Refresh != "R" {
		t.Errorf("%d renewals, kept %+v", f.tokens, kept)
	}
	c.tok = Token{Access: "bad", Expires: time.Now().Add(time.Hour)}
	if _, err := c.List(context.Background()); !s3.IsAccessDenied(err) {
		t.Errorf("bad token: %v", err)
	}
}

func TestInfo(t *testing.T) {
	_, c := newFake(t)
	i, err := c.Info(context.Background())
	if err != nil || i.Email != "me@example.org" || i.Limit != 15<<30 || i.Usage != 1024 {
		t.Fatal(i, err)
	}
}

func TestLoopbackSignIn(t *testing.T) {
	var verifier string
	tokens := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		r.ParseForm()
		verifier = r.Form.Get("code_verifier")
		if r.Form.Get("code") != "CODE" || r.Form.Get("client_secret") != "S" || !strings.HasPrefix(r.Form.Get("redirect_uri"), "http://127.0.0.1:") {
			w.WriteHeader(400)
			io.WriteString(w, `{"error":"invalid_grant"}`)
			return
		}
		io.WriteString(w, `{"access_token":"A","refresh_token":"R","expires_in":3599}`)
	}))
	defer tokens.Close()
	app := App{ClientID: "ID", ClientSecret: "S", AuthURL: "https://accounts.example/auth", TokenURL: tokens.URL}
	browser := func(u string) { // what the browser does after the user allows access
		go func() {
			p, _ := url.Parse(u)
			q := p.Query()
			if q.Get("scope") != Scope || q.Get("code_challenge_method") != "S256" || q.Get("access_type") != "offline" {
				t.Errorf("auth url %s", u)
			}
			resp, err := http.Get(q.Get("redirect_uri") + "/?code=CODE&state=" + url.QueryEscape(q.Get("state")))
			if err == nil {
				resp.Body.Close()
			}
		}()
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	tok, err := app.SignIn(ctx, browser)
	if err != nil || tok.Access != "A" || tok.Refresh != "R" || verifier == "" {
		t.Fatal(tok, err)
	}
	denied := func(u string) {
		go func() {
			p, _ := url.Parse(u)
			resp, err := http.Get(p.Query().Get("redirect_uri") + "/?error=access_denied&state=" + url.QueryEscape(p.Query().Get("state")))
			if err == nil {
				resp.Body.Close()
			}
		}()
	}
	if _, err := app.SignIn(ctx, denied); err != ErrDenied {
		t.Errorf("denied: %v", err)
	}
}
