// Package gdrive lets Melobox use Google Drive the way it uses an S3 bucket. With the drive.file
// scope the program sees only what it created itself, so everything lives in its own folder
// "Melobox" in My Drive: key "Music/Кино/01.mp3" is Melobox/Music/Кино/01.mp3 there. Drive knows
// files by ID, not by path: the client keeps the paths → IDs of its folder, read on first use.
// REST API v3: https://developers.google.com/drive/api/reference/rest/v3
//
// Errors are *s3.Error, so the callers' checks (IsNotFound, IsAccessDenied) work unchanged.
package gdrive

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"path"
	"strings"
	"sync"
	"time"

	"melobox.app/desktop/internal/s3"
)

const (
	API        = "https://www.googleapis.com/drive/v3"
	UploadAPI  = "https://www.googleapis.com/upload/drive/v3"
	folderType = "application/vnd.google-apps.folder"
	RootName   = "Melobox"
)

// Client works with the Melobox folder on one Google Drive.
type Client struct {
	App              App
	Base, UploadBase string // API, UploadAPI; a test server in tests
	HTTP             *http.Client
	// OnToken is told about a renewed token (to keep it); may be nil.
	OnToken func(Token)

	tokMu sync.Mutex
	tok   Token

	mu     sync.Mutex
	ready  bool
	root   string            // the Melobox folder's ID
	dirs   map[string]string // "Music/Кино" → folder ID ("" is the root)
	files  map[string]file   // "Music/Кино/01.mp3" → file
	mkMu   sync.Mutex        // one folder-creating at a time: no twin folders
	loadMu sync.Mutex        // the first read happens once
}

type file struct {
	id   string
	size int64
	md5  string
}

func New(app App, t Token) *Client {
	return &Client{App: app, Base: API, UploadBase: UploadAPI, HTTP: &http.Client{}, tok: t}
}

// access returns a token that is good for a while, renewing it when it is about to expire.
func (c *Client) access(ctx context.Context) (string, error) {
	c.tokMu.Lock()
	defer c.tokMu.Unlock()
	if c.tok.Access != "" && time.Until(c.tok.Expires) > time.Minute {
		return c.tok.Access, nil
	}
	if c.tok.Refresh == "" {
		return c.tok.Access, nil
	}
	t, err := c.App.Renew(ctx, c.tok)
	if err != nil {
		return "", &s3.Error{Status: 401, Code: "AccessDenied", Message: err.Error()}
	}
	c.tok = t
	if c.OnToken != nil {
		c.OnToken(t)
	}
	return t.Access, nil
}

func (c *Client) do(ctx context.Context, method, u string, body io.Reader, size int64, header map[string]string) (*http.Response, error) {
	tok, err := c.access(ctx)
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, method, u, body)
	if err != nil {
		return nil, err
	}
	if body != nil {
		req.ContentLength = size
	}
	req.Header.Set("Authorization", "Bearer "+tok)
	for k, v := range header {
		req.Header.Set(k, v)
	}
	resp, err := c.HTTP.Do(req)
	if err != nil {
		return nil, err
	}
	if resp.StatusCode/100 != 2 {
		defer resp.Body.Close()
		return nil, apiError(resp)
	}
	return resp, nil
}

// call sends a JSON request (in may be nil) and decodes the JSON answer into out (may be nil).
func (c *Client) call(ctx context.Context, method, u string, in, out any) error {
	var body io.Reader
	var size int64
	h := map[string]string{}
	if in != nil {
		b, _ := json.Marshal(in)
		body, size = strings.NewReader(string(b)), int64(len(b))
		h["Content-Type"] = "application/json; charset=UTF-8"
	}
	resp, err := c.do(ctx, method, u, body, size, h)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if out == nil {
		_, _ = io.Copy(io.Discard, resp.Body)
		return nil
	}
	return json.NewDecoder(resp.Body).Decode(out)
}

// apiError turns {"error": {"code": 404, "message": "…", "errors": [{"reason": "notFound"}]}}
// into *s3.Error with S3's codes where the meaning is the same.
func apiError(resp *http.Response) error {
	var e struct {
		Error struct {
			Message string `json:"message"`
			Errors  []struct {
				Reason string `json:"reason"`
			} `json:"errors"`
		} `json:"error"`
	}
	_ = json.NewDecoder(io.LimitReader(resp.Body, 64<<10)).Decode(&e)
	reason := ""
	if len(e.Error.Errors) > 0 {
		reason = e.Error.Errors[0].Reason
	}
	code := reason
	switch {
	case resp.StatusCode == 404:
		code = "NoSuchKey"
	case strings.Contains(reason, "RateLimit") || resp.StatusCode == 429:
		code = "SlowDown" // worth retrying
	case reason == "storageQuotaExceeded":
		code = "QuotaExceeded"
	case resp.StatusCode == 401 || resp.StatusCode == 403:
		code = "AccessDenied"
	}
	return &s3.Error{Status: resp.StatusCode, Code: code, Message: e.Error.Message}
}

type driveFile struct {
	ID       string            `json:"id"`
	Name     string            `json:"name"`
	MimeType string            `json:"mimeType"`
	Parents  []string          `json:"parents"`
	Size     string            `json:"size"`
	MD5      string            `json:"md5Checksum"`
	Props    map[string]string `json:"appProperties"`
}

const fields = "id,name,mimeType,parents,size,md5Checksum,appProperties"

func q(s string) string { return strings.NewReplacer(`\`, `\\`, `'`, `\'`).Replace(s) }

// load reads the Melobox folder: every file the program can see, put together into paths.
// It waits for folder-creating to end, so a read can't forget a folder made meanwhile.
func (c *Client) load(ctx context.Context) error {
	c.mkMu.Lock()
	defer c.mkMu.Unlock()
	var all []driveFile
	page := ""
	for {
		v := url.Values{"q": {"trashed = false"}, "pageSize": {"1000"}, "spaces": {"drive"},
			"fields": {"nextPageToken,files(" + fields + ")"}}
		if page != "" {
			v.Set("pageToken", page)
		}
		var r struct {
			Files []driveFile `json:"files"`
			Next  string      `json:"nextPageToken"`
		}
		if err := c.call(ctx, "GET", c.Base+"/files?"+v.Encode(), nil, &r); err != nil {
			return err
		}
		all = append(all, r.Files...)
		if page = r.Next; page == "" {
			break
		}
	}
	byID := map[string]driveFile{}
	root := ""
	for _, f := range all {
		byID[f.ID] = f
		if f.MimeType == folderType && f.Props["melobox"] == "root" && root == "" {
			root = f.ID
		}
	}
	dirs, files := map[string]string{}, map[string]file{}
	if root != "" {
		dirs[""] = root
		var pathOf func(id string, depth int) (string, bool)
		pathOf = func(id string, depth int) (string, bool) {
			if id == root {
				return "", true
			}
			f, ok := byID[id]
			if !ok || len(f.Parents) == 0 || depth > 64 {
				return "", false
			}
			p, ok := pathOf(f.Parents[0], depth+1)
			if !ok {
				return "", false
			}
			return strings.TrimPrefix(p+"/"+f.Name, "/"), true
		}
		for _, f := range all {
			if f.ID == root {
				continue
			}
			p, ok := pathOf(f.ID, 0)
			if !ok {
				continue
			}
			if f.MimeType == folderType {
				dirs[p] = f.ID
			} else if _, twin := files[p]; !twin {
				var size int64
				fmt.Sscan(f.Size, &size)
				files[p] = file{f.ID, size, f.MD5}
			}
		}
	}
	c.mu.Lock()
	c.root, c.dirs, c.files, c.ready = root, dirs, files, true
	c.mu.Unlock()
	return nil
}

func (c *Client) ensure(ctx context.Context) error {
	c.loadMu.Lock()
	defer c.loadMu.Unlock()
	c.mu.Lock()
	ready := c.ready
	c.mu.Unlock()
	if ready {
		return nil
	}
	return c.load(ctx)
}

// List reads the folder again and returns its files, keys relative to it. ETag is the MD5.
func (c *Client) List(ctx context.Context) ([]s3.Object, error) {
	if err := c.load(ctx); err != nil {
		return nil, err
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	out := make([]s3.Object, 0, len(c.files))
	for k, f := range c.files {
		out = append(out, s3.Object{Key: k, Size: f.size, ETag: f.md5})
	}
	return out, nil
}

func (c *Client) lookup(ctx context.Context, key string) (file, error) {
	if err := c.ensure(ctx); err != nil {
		return file{}, err
	}
	c.mu.Lock()
	f, ok := c.files[strings.TrimLeft(key, "/")]
	c.mu.Unlock()
	if !ok {
		return file{}, &s3.Error{Status: 404, Code: "NoSuchKey", Message: key}
	}
	return f, nil
}

func (c *Client) media(ctx context.Context, key, rng string) (*http.Response, error) {
	f, err := c.lookup(ctx, key)
	if err != nil {
		return nil, err
	}
	h := map[string]string{}
	if rng != "" {
		h["Range"] = rng
	}
	return c.do(ctx, "GET", c.Base+"/files/"+f.id+"?alt=media", nil, 0, h)
}

// GetRange returns bytes start..end (inclusive) of a file.
func (c *Client) GetRange(ctx context.Context, key string, start, end int64) ([]byte, error) {
	resp, err := c.media(ctx, key, fmt.Sprintf("bytes=%d-%d", start, end))
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode == 200 && start > 0 {
		if _, err := io.CopyN(io.Discard, resp.Body, start); err != nil {
			return nil, err
		}
	}
	return io.ReadAll(io.LimitReader(resp.Body, end-start+1))
}

// Get downloads a whole small file (Melobox/collection.json).
func (c *Client) Get(ctx context.Context, key string, limit int64) ([]byte, error) {
	resp, err := c.media(ctx, key, "")
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	b, err := io.ReadAll(io.LimitReader(resp.Body, limit+1))
	if err == nil && int64(len(b)) > limit {
		return nil, fmt.Errorf("%s is larger than %d bytes", key, limit)
	}
	return b, err
}

// folder returns the ID of folder dir ("" is the Melobox folder), creating what is missing.
func (c *Client) folder(ctx context.Context, dir string) (string, error) {
	c.mkMu.Lock()
	defer c.mkMu.Unlock()
	c.mu.Lock()
	root := c.root
	c.mu.Unlock()
	if root == "" {
		var f driveFile
		meta := map[string]any{"name": RootName, "mimeType": folderType, "appProperties": map[string]string{"melobox": "root"}}
		if err := c.call(ctx, "POST", c.Base+"/files?fields=id", meta, &f); err != nil {
			return "", err
		}
		c.mu.Lock()
		c.root, c.dirs[""] = f.ID, f.ID
		c.mu.Unlock()
		root = f.ID
	}
	if dir == "" || dir == "." {
		return root, nil
	}
	parent, cur := root, ""
	for _, name := range strings.Split(dir, "/") {
		cur = strings.TrimPrefix(cur+"/"+name, "/")
		c.mu.Lock()
		id, ok := c.dirs[cur]
		c.mu.Unlock()
		if !ok {
			var f driveFile
			meta := map[string]any{"name": name, "mimeType": folderType, "parents": []string{parent}}
			if err := c.call(ctx, "POST", c.Base+"/files?fields=id", meta, &f); err != nil {
				return "", err
			}
			id = f.ID
			c.mu.Lock()
			c.dirs[cur] = id
			c.mu.Unlock()
		}
		parent = id
	}
	return parent, nil
}

// Put uploads one file whole through a resumable session (one request for the bytes),
// replacing the file at the same path if there is one.
func (c *Client) Put(ctx context.Context, key string, body io.Reader, size int64, contentType string) error {
	key = strings.TrimLeft(key, "/")
	if err := c.ensure(ctx); err != nil {
		return err
	}
	if contentType == "" {
		contentType = "application/octet-stream"
	}
	c.mu.Lock()
	old, exists := c.files[key]
	c.mu.Unlock()
	var start string
	var meta map[string]any
	method := "POST"
	if exists {
		method, start = "PATCH", c.UploadBase+"/files/"+old.id+"?uploadType=resumable&fields="+url.QueryEscape("id,size,md5Checksum")
		meta = map[string]any{}
	} else {
		parent, err := c.folder(ctx, path.Dir(key))
		if err != nil {
			return err
		}
		start = c.UploadBase + "/files?uploadType=resumable&fields=" + url.QueryEscape("id,size,md5Checksum")
		meta = map[string]any{"name": path.Base(key), "parents": []string{parent}}
	}
	b, _ := json.Marshal(meta)
	resp, err := c.do(ctx, method, start, strings.NewReader(string(b)), int64(len(b)), map[string]string{
		"Content-Type": "application/json; charset=UTF-8", "X-Upload-Content-Type": contentType,
		"X-Upload-Content-Length": fmt.Sprint(size)})
	if err != nil {
		return err
	}
	resp.Body.Close()
	session := resp.Header.Get("Location")
	if session == "" {
		return errors.New("google drive: no upload session")
	}
	if body == nil {
		body = strings.NewReader("")
	}
	resp, err = c.do(ctx, "PUT", session, body, size, map[string]string{"Content-Type": contentType})
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	var f driveFile
	if err := json.NewDecoder(resp.Body).Decode(&f); err != nil {
		return err
	}
	var n int64
	fmt.Sscan(f.Size, &n)
	c.mu.Lock()
	c.files[key] = file{f.ID, n, f.MD5}
	c.mu.Unlock()
	return nil
}

// Delete removes a file for good (not to the bin: it is replaced right away).
func (c *Client) Delete(ctx context.Context, key string) error {
	f, err := c.lookup(ctx, key)
	if s3.IsNotFound(err) {
		return nil
	}
	if err != nil {
		return err
	}
	if err := c.call(ctx, "DELETE", c.Base+"/files/"+f.id, nil, nil); err != nil && !s3.IsNotFound(err) {
		return err
	}
	c.mu.Lock()
	delete(c.files, strings.TrimLeft(key, "/"))
	c.mu.Unlock()
	return nil
}

// Info is the account and its space (Limit 0: unlimited).
type Info struct {
	Email string `json:"email"`
	Name  string `json:"name"`
	Limit int64  `json:"limit"`
	Usage int64  `json:"usage"`
}

func (c *Client) Info(ctx context.Context) (Info, error) {
	var r struct {
		User struct {
			Email string `json:"emailAddress"`
			Name  string `json:"displayName"`
		} `json:"user"`
		Quota struct {
			Limit string `json:"limit"`
			Usage string `json:"usage"`
		} `json:"storageQuota"`
	}
	if err := c.call(ctx, "GET", c.Base+"/about?fields="+url.QueryEscape("user(emailAddress,displayName),storageQuota(limit,usage)"), nil, &r); err != nil {
		return Info{}, err
	}
	i := Info{Email: r.User.Email, Name: r.User.Name}
	fmt.Sscan(r.Quota.Limit, &i.Limit)
	fmt.Sscan(r.Quota.Usage, &i.Usage)
	return i, nil
}

// Drive's resumable upload could go in parts, but one request is enough here: like Yandex Disk,
// the uploader is told there is no multipart and sends every file whole.
var ErrNoMultipart = errors.New("Google Drive uploads go whole")

func (c *Client) CreateMultipart(context.Context, string, string) (string, error) {
	return "", ErrNoMultipart
}
func (c *Client) UploadPart(context.Context, string, string, int, io.Reader, int64) (string, error) {
	return "", ErrNoMultipart
}
func (c *Client) ListParts(context.Context, string, string) ([]s3.Part, error) {
	return nil, ErrNoMultipart
}
func (c *Client) CompleteMultipart(context.Context, string, string, []s3.Part) error {
	return ErrNoMultipart
}
func (c *Client) AbortMultipart(context.Context, string, string) error { return nil }
