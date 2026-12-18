// Package onedrive lets Melobox use OneDrive (Microsoft Graph) the way it uses an S3 bucket: the
// whole drive is the "bucket", a key is a path from its root ("Music/Кино/01.mp3"). Music already
// on the drive is seen as is. Graph addresses files by path, so no ID index is needed:
// https://learn.microsoft.com/graph/api/resources/onedrive
//
// Errors are *s3.Error, so the callers' checks (IsNotFound, IsAccessDenied) work unchanged.
package onedrive

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"

	"melobox.app/desktop/internal/library"
	"melobox.app/desktop/internal/oauth"
	"melobox.app/desktop/internal/s3"
)

const API = "https://graph.microsoft.com/v1.0"

// Files up to this size go in one request; bigger ones through an upload session in chunks.
// Graph wants chunks in multiples of 320 KiB and at most 60 MiB.
const (
	SimpleLimit = 4 << 20
	ChunkSize   = 32 * 320 << 10 // 10 MiB
)

// Client works with one OneDrive on behalf of a signed-in user.
type Client struct {
	App     App
	Base    string // API; a test server in tests
	HTTP    *http.Client
	OnToken func(oauth.Token) // told about a renewed token (Microsoft rotates the refresh token)
	Chunk   int64             // ChunkSize; smaller in tests

	mu  sync.Mutex
	tok oauth.Token
}

func New(app App, t oauth.Token) *Client {
	return &Client{App: app, Base: API, HTTP: &http.Client{}, tok: t, Chunk: ChunkSize}
}

func (c *Client) access(ctx context.Context) (string, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.tok.Access != "" && time.Until(c.tok.Expires) > time.Minute || c.tok.Refresh == "" {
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

// item addresses a file by its path: /me/drive/root:/Music/A%20B/01.mp3:
func (c *Client) item(key string) string {
	parts := strings.Split(strings.Trim(key, "/"), "/")
	for i, p := range parts {
		parts[i] = url.PathEscape(p)
	}
	return c.Base + "/me/drive/root:/" + strings.Join(parts, "/") + ":"
}

// do sends a request to Graph (auth=true) or to a pre-authorized upload URL (auth=false).
func (c *Client) do(ctx context.Context, method, u string, body io.Reader, size int64, h map[string]string, auth bool) (*http.Response, error) {
	req, err := http.NewRequestWithContext(ctx, method, u, body)
	if err != nil {
		return nil, err
	}
	if body != nil {
		req.ContentLength = size
	}
	if auth {
		tok, err := c.access(ctx)
		if err != nil {
			return nil, err
		}
		req.Header.Set("Authorization", "Bearer "+tok)
	}
	for k, v := range h {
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

func (c *Client) call(ctx context.Context, method, u string, in, out any) error {
	var body io.Reader
	var size int64
	h := map[string]string{}
	if in != nil {
		b, _ := json.Marshal(in)
		body, size = bytes.NewReader(b), int64(len(b))
		h["Content-Type"] = "application/json"
	}
	resp, err := c.do(ctx, method, u, body, size, h, true)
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

// apiError turns {"error": {"code": "itemNotFound", "message": "…"}} into *s3.Error.
func apiError(resp *http.Response) error {
	var e struct {
		Error struct{ Code, Message string } `json:"error"`
	}
	_ = json.NewDecoder(io.LimitReader(resp.Body, 64<<10)).Decode(&e)
	code := e.Error.Code
	switch {
	case resp.StatusCode == 404:
		code = "NoSuchKey"
	case resp.StatusCode == 429 || resp.StatusCode == 503:
		code = "SlowDown"
	case code == "quotaLimitReached" || resp.StatusCode == 507:
		code = "QuotaExceeded"
	case resp.StatusCode == 401 || resp.StatusCode == 403:
		code = "AccessDenied"
	}
	return &s3.Error{Status: resp.StatusCode, Code: code, Message: e.Error.Message}
}

type driveItem struct {
	ID   string `json:"id"`
	Name string `json:"name"`
	Size int64  `json:"size"`
	File *struct {
		Hashes struct {
			SHA1     string `json:"sha1Hash"`
			QuickXor string `json:"quickXorHash"`
		} `json:"hashes"`
	} `json:"file"`
	Folder  *struct{} `json:"folder"`
	Root    *struct{} `json:"root"`
	Deleted *struct{} `json:"deleted"`
	ETag    string    `json:"eTag"`
	Parent  struct {
		ID string `json:"id"`
	} `json:"parentReference"`
}

// List returns the music and covers on the whole drive. It reads the drive's change list from
// the start (one flat list, like Yandex Disk's), then puts the paths together from parent IDs.
// ETag is the content hash, so it changes with the content.
func (c *Client) List(ctx context.Context) ([]s3.Object, error) {
	u := c.Base + "/me/drive/root/delta?$select=" + url.QueryEscape("id,name,size,file,folder,root,deleted,parentReference,eTag")
	var all []driveItem
	for u != "" {
		var r struct {
			Value []driveItem `json:"value"`
			Next  string      `json:"@odata.nextLink"`
		}
		if err := c.call(ctx, "GET", u, nil, &r); err != nil {
			return nil, err
		}
		all = append(all, r.Value...)
		u = r.Next
	}
	byID := map[string]driveItem{}
	root := ""
	for _, it := range all {
		if it.Deleted != nil {
			continue
		}
		byID[it.ID] = it
		if it.Root != nil {
			root = it.ID
		}
	}
	paths := map[string]string{root: ""}
	var pathOf func(id string, depth int) (string, bool)
	pathOf = func(id string, depth int) (string, bool) {
		if p, ok := paths[id]; ok {
			return p, true
		}
		it, ok := byID[id]
		if !ok || depth > 64 {
			return "", false
		}
		p, ok := pathOf(it.Parent.ID, depth+1)
		if !ok {
			return "", false
		}
		p = strings.TrimPrefix(p+"/"+it.Name, "/")
		paths[id] = p
		return p, true
	}
	var out []s3.Object
	for _, it := range all {
		if it.File == nil || it.Deleted != nil || library.TypeOf(it.Name) == "" {
			continue
		}
		p, ok := pathOf(it.ID, 0)
		if !ok {
			continue
		}
		tag := it.File.Hashes.QuickXor
		if tag == "" {
			tag = it.File.Hashes.SHA1
		}
		if tag == "" {
			tag = it.ETag
		}
		out = append(out, s3.Object{Key: p, Size: it.Size, ETag: tag})
	}
	return out, nil
}

// content downloads through the file's /content address. Graph answers with a redirect to a
// pre-authorized URL; it is followed here by hand, without our token.
func (c *Client) content(ctx context.Context, key, rng string) (*http.Response, error) {
	tok, err := c.access(ctx)
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, "GET", c.item(key)+"/content", nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Authorization", "Bearer "+tok)
	noFollow := *c.HTTP
	noFollow.CheckRedirect = func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }
	resp, err := noFollow.Do(req)
	if err != nil {
		return nil, err
	}
	if resp.StatusCode/100 == 3 {
		resp.Body.Close()
		h := map[string]string{}
		if rng != "" {
			h["Range"] = rng
		}
		return c.do(ctx, "GET", resp.Header.Get("Location"), nil, 0, h, false)
	}
	if resp.StatusCode/100 != 2 {
		defer resp.Body.Close()
		return nil, apiError(resp)
	}
	if rng != "" { // served directly: ask again for just the range
		resp.Body.Close()
		return c.do(ctx, "GET", c.item(key)+"/content", nil, 0, map[string]string{"Range": rng}, true)
	}
	return resp, nil
}

// GetRange returns bytes start..end (inclusive) of a file.
func (c *Client) GetRange(ctx context.Context, key string, start, end int64) ([]byte, error) {
	resp, err := c.content(ctx, key, fmt.Sprintf("bytes=%d-%d", start, end))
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
	resp, err := c.content(ctx, key, "")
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

// Put uploads one file, replacing one at the same path. Missing folders are created by OneDrive.
func (c *Client) Put(ctx context.Context, key string, body io.Reader, size int64, contentType string) error {
	if body == nil {
		body = bytes.NewReader(nil)
	}
	if size <= SimpleLimit {
		h := map[string]string{"Content-Type": contentType}
		if contentType == "" {
			h["Content-Type"] = "application/octet-stream"
		}
		resp, err := c.do(ctx, "PUT", c.item(key)+"/content?@microsoft.graph.conflictBehavior=replace", body, size, h, true)
		if err != nil {
			return err
		}
		resp.Body.Close()
		return nil
	}
	return c.putChunked(ctx, key, body, size)
}

// putChunked sends a file through an upload session, Chunk bytes at a time.
func (c *Client) putChunked(ctx context.Context, key string, body io.Reader, size int64) error {
	var s struct {
		URL string `json:"uploadUrl"`
	}
	if err := c.call(ctx, "POST", c.item(key)+"/createUploadSession",
		map[string]any{"item": map[string]string{"@microsoft.graph.conflictBehavior": "replace"}}, &s); err != nil {
		return err
	}
	buf := make([]byte, c.Chunk)
	for off := int64(0); off < size; {
		n, err := io.ReadFull(body, buf[:min(c.Chunk, size-off)])
		if err != nil {
			c.cancel(s.URL)
			return err
		}
		resp, err := c.do(ctx, "PUT", s.URL, bytes.NewReader(buf[:n]), int64(n), map[string]string{
			"Content-Range": fmt.Sprintf("bytes %d-%d/%d", off, off+int64(n)-1, size)}, false)
		if err != nil {
			c.cancel(s.URL)
			return err
		}
		resp.Body.Close()
		off += int64(n)
	}
	return nil
}

// cancel drops an unfinished upload session (best effort).
func (c *Client) cancel(session string) {
	ctx, done := context.WithTimeout(context.Background(), 10*time.Second)
	defer done()
	if resp, err := c.do(ctx, "DELETE", session, nil, 0, nil, false); err == nil {
		resp.Body.Close()
	}
}

// Delete removes a file (OneDrive keeps it in its recycle bin).
func (c *Client) Delete(ctx context.Context, key string) error {
	err := c.call(ctx, "DELETE", c.item(key), nil, nil)
	if s3.IsNotFound(err) {
		return nil
	}
	return err
}

// Info is the account and its space.
type Info struct {
	Name  string `json:"name"`
	Total int64  `json:"total"`
	Used  int64  `json:"used"`
}

func (c *Client) Info(ctx context.Context) (Info, error) {
	var r struct {
		Owner struct {
			User struct {
				Name string `json:"displayName"`
			} `json:"user"`
		} `json:"owner"`
		Quota struct {
			Total int64 `json:"total"`
			Used  int64 `json:"used"`
		} `json:"quota"`
	}
	if err := c.call(ctx, "GET", c.Base+"/me/drive", nil, &r); err != nil {
		return Info{}, err
	}
	return Info{Name: r.Owner.User.Name, Total: r.Quota.Total, Used: r.Quota.Used}, nil
}

// The uploader's multipart isn't used: Put splits big files into chunks itself.
var ErrNoMultipart = errors.New("OneDrive uploads go through Put")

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
