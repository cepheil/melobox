// Package yadisk lets Melobox use Yandex Disk the way it uses an S3 bucket: the whole Disk is
// the "bucket" and a file's key is its path on the Disk ("Music/Кино/01.mp3" is disk:/Music/Кино/01.mp3).
// Music already on the Disk is seen as is. REST API: https://yandex.ru/dev/disk-api/doc/ru/
//
// Errors are *s3.Error, so the callers' checks (IsNotFound, IsAccessDenied) work unchanged.
package yadisk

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

const API = "https://cloud-api.yandex.net/v1/disk"

// Client works with one Yandex Disk on behalf of an OAuth token.
type Client struct {
	Token string
	Base  string // API; a test server in tests
	HTTP  *http.Client
	Now   func() time.Time

	mu    sync.Mutex
	dirs  map[string]bool     // folders known to exist (uploads create the missing ones)
	links map[string]download // download URLs live for a while: reading tags asks for several ranges
}

type download struct {
	href string
	at   time.Time
}

// The download URL is reused this long; Yandex keeps it valid for hours.
const linkTTL = 10 * time.Minute

func New(token string) *Client {
	return &Client{Token: token, Base: API, HTTP: &http.Client{}, Now: time.Now, dirs: map[string]bool{}, links: map[string]download{}}
}

func diskPath(key string) string { return "disk:/" + strings.TrimLeft(key, "/") }

// call sends an API request and decodes a JSON answer into out (when not nil).
func (c *Client) call(ctx context.Context, method, endpoint string, q url.Values, out any) error {
	req, err := http.NewRequestWithContext(ctx, method, c.Base+endpoint+"?"+q.Encode(), nil)
	if err != nil {
		return err
	}
	req.Header.Set("Authorization", "OAuth "+c.Token)
	req.Header.Set("Accept", "application/json")
	resp, err := c.HTTP.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode/100 != 2 {
		return apiError(resp)
	}
	if out == nil {
		_, _ = io.Copy(io.Discard, resp.Body)
		return nil
	}
	return json.NewDecoder(resp.Body).Decode(out)
}

// apiError turns {"error": "DiskNotFoundError", "message": "…"} into *s3.Error with S3's codes
// where the meaning is the same.
func apiError(resp *http.Response) error {
	var e struct{ Error, Message, Description string }
	_ = json.NewDecoder(io.LimitReader(resp.Body, 64<<10)).Decode(&e)
	code := e.Error
	switch resp.StatusCode {
	case 401, 403:
		code = "AccessDenied"
	case 404:
		code = "NoSuchKey"
	}
	msg := e.Message
	if msg == "" {
		msg = e.Description
	}
	return &s3.Error{Status: resp.StatusCode, Code: code, Message: msg}
}

// List returns the audio and pictures on the whole Disk (the flat list the API keeps for it),
// with keys relative to the Disk root. ETag is the file's MD5: it changes with the content.
func (c *Client) List(ctx context.Context) ([]s3.Object, error) {
	const page = 1000
	var out []s3.Object
	for offset := 0; ; offset += page {
		var r struct {
			Items []struct {
				Path string `json:"path"`
				Size int64  `json:"size"`
				MD5  string `json:"md5"`
			} `json:"items"`
		}
		q := url.Values{"limit": {fmt.Sprint(page)}, "offset": {fmt.Sprint(offset)},
			"media_type": {"audio,image"}, "fields": {"items.path,items.size,items.md5"}}
		if err := c.call(ctx, "GET", "/resources/files", q, &r); err != nil {
			return nil, err
		}
		for _, it := range r.Items {
			if key, ok := strings.CutPrefix(it.Path, "disk:/"); ok {
				out = append(out, s3.Object{Key: key, Size: it.Size, ETag: it.MD5})
			}
		}
		if len(r.Items) < page {
			return out, nil
		}
	}
}

type link struct {
	Href   string `json:"href"`
	Method string `json:"method"`
}

func (c *Client) downloadURL(ctx context.Context, key string) (string, error) {
	c.mu.Lock()
	d, ok := c.links[key]
	c.mu.Unlock()
	if ok && c.Now().Sub(d.at) < linkTTL {
		return d.href, nil
	}
	var l link
	if err := c.call(ctx, "GET", "/resources/download", url.Values{"path": {diskPath(key)}}, &l); err != nil {
		return "", err
	}
	c.mu.Lock()
	c.links[key] = download{l.Href, c.Now()}
	c.mu.Unlock()
	return l.Href, nil
}

// fetch downloads from the file's download URL, a range of it when rng != "".
func (c *Client) fetch(ctx context.Context, key, rng string) (*http.Response, error) {
	href, err := c.downloadURL(ctx, key)
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, "GET", href, nil)
	if err != nil {
		return nil, err
	}
	if rng != "" {
		req.Header.Set("Range", rng)
	}
	resp, err := c.HTTP.Do(req)
	if err != nil {
		return nil, err
	}
	if resp.StatusCode/100 != 2 {
		resp.Body.Close()
		c.mu.Lock()
		delete(c.links, key) // maybe expired: the next call asks for a fresh one
		c.mu.Unlock()
		return nil, &s3.Error{Status: resp.StatusCode, Message: "download " + key}
	}
	return resp, nil
}

// GetRange returns bytes start..end (inclusive) of a file.
func (c *Client) GetRange(ctx context.Context, key string, start, end int64) ([]byte, error) {
	resp, err := c.fetch(ctx, key, fmt.Sprintf("bytes=%d-%d", start, end))
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode == 200 && start > 0 { // the server ignored Range: skip to the start
		if _, err := io.CopyN(io.Discard, resp.Body, start); err != nil {
			return nil, err
		}
	}
	return io.ReadAll(io.LimitReader(resp.Body, end-start+1))
}

// Get downloads a whole small file (Melobox/collection.json).
func (c *Client) Get(ctx context.Context, key string, limit int64) ([]byte, error) {
	resp, err := c.fetch(ctx, key, "")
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

// mkdirs creates the folders above key that aren't there yet.
func (c *Client) mkdirs(ctx context.Context, key string) error {
	dir := path.Dir(strings.TrimLeft(key, "/"))
	if dir == "." {
		return nil
	}
	parts := strings.Split(dir, "/")
	for i := range parts {
		d := strings.Join(parts[:i+1], "/")
		c.mu.Lock()
		known := c.dirs[d]
		c.mu.Unlock()
		if known {
			continue
		}
		err := c.call(ctx, "PUT", "/resources", url.Values{"path": {diskPath(d)}}, nil)
		var e *s3.Error
		if err != nil && !(errors.As(err, &e) && e.Status == 409) { // 409: it is there already
			return err
		}
		c.mu.Lock()
		c.dirs[d] = true
		c.mu.Unlock()
	}
	return nil
}

// Put uploads one file whole (the Disk has no multipart: big files go in one request).
func (c *Client) Put(ctx context.Context, key string, body io.Reader, size int64, contentType string) error {
	if err := c.mkdirs(ctx, key); err != nil {
		return err
	}
	var l link
	if err := c.call(ctx, "GET", "/resources/upload", url.Values{"path": {diskPath(key)}, "overwrite": {"true"}}, &l); err != nil {
		return err
	}
	if body == nil {
		body = strings.NewReader("")
	}
	req, err := http.NewRequestWithContext(ctx, "PUT", l.Href, body)
	if err != nil {
		return err
	}
	req.ContentLength = size
	if contentType != "" {
		req.Header.Set("Content-Type", contentType)
	}
	resp, err := c.HTTP.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	_, _ = io.Copy(io.Discard, resp.Body)
	if resp.StatusCode/100 != 2 {
		return &s3.Error{Status: resp.StatusCode, Message: "upload " + key}
	}
	c.mu.Lock()
	delete(c.links, key)
	c.mu.Unlock()
	return nil
}

// Delete removes a file for good (not to the Disk's trash: it is replaced right away).
func (c *Client) Delete(ctx context.Context, key string) error {
	err := c.call(ctx, "DELETE", "/resources", url.Values{"path": {diskPath(key)}, "permanently": {"true"}}, nil)
	var e *s3.Error
	if errors.As(err, &e) && e.Status == 404 {
		return nil
	}
	return err
}

// The Disk has no multipart upload: the uploader is told so and sends every file whole.
var ErrNoMultipart = errors.New("Yandex Disk has no multipart upload")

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

// Info is the account behind the token and its space.
type Info struct {
	Login string `json:"login"`
	Name  string `json:"name"`
	Total int64  `json:"total"`
	Used  int64  `json:"used"`
}

func (c *Client) Info(ctx context.Context) (Info, error) {
	var r struct {
		User struct {
			Login       string `json:"login"`
			DisplayName string `json:"display_name"`
		} `json:"user"`
		Total int64 `json:"total_space"`
		Used  int64 `json:"used_space"`
	}
	if err := c.call(ctx, "GET", "", url.Values{}, &r); err != nil {
		return Info{}, err
	}
	return Info{Login: r.User.Login, Name: r.User.DisplayName, Total: r.Total, Used: r.Used}, nil
}
