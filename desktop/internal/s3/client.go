package s3

import (
	"bytes"
	"context"
	"encoding/xml"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"
)

// Client talks to one bucket of an S3-compatible storage (R2, B2, Yandex Object Storage…), path
// style: Endpoint + "/" + bucket + "/" + key, signed for the endpoint's region (RegionOf).
type Client struct {
	Endpoint, Bucket string
	HTTP             *http.Client
	Now              func() time.Time
	signer           signer
}

func New(endpoint, bucket, accessKey, secretKey string) *Client {
	return &Client{
		Endpoint: strings.TrimRight(endpoint, "/"), Bucket: bucket,
		HTTP:   &http.Client{Timeout: 0}, // uploads of big files: no overall timeout; contexts cancel
		Now:    time.Now,
		signer: signer{accessKey: accessKey, secretKey: secretKey, region: RegionOf(endpoint)},
	}
}

// Object is one entry of a listing.
type Object struct {
	Key  string
	Size int64
	ETag string
}

// Error is what S3 answered with a non-2xx status.
type Error struct {
	Status  int
	Code    string
	Message string
}

func (e *Error) Error() string {
	if e.Code == "" {
		return fmt.Sprintf("HTTP %d", e.Status)
	}
	return fmt.Sprintf("%s (HTTP %d): %s", e.Code, e.Status, e.Message)
}

// IsAccessDenied reports a key that may not do this (a read-only key trying to write).
func IsAccessDenied(err error) bool {
	var e *Error
	return errors.As(err, &e) && (e.Status == 403 || e.Code == "AccessDenied")
}

// do sends a signed request. body may be nil; size is its length.
func (c *Client) do(ctx context.Context, method, key string, query map[string]string, body io.Reader, size int64, header map[string]string) (*http.Response, error) {
	u, err := url.Parse(c.Endpoint)
	if err != nil {
		return nil, err
	}
	path := "/" + c.Bucket
	if key != "" {
		path += "/" + key
	}
	u.Opaque = "//" + u.Host + encodePath(path)
	u.RawQuery = canonicalQuery(query)
	req, err := http.NewRequestWithContext(ctx, method, u.String(), body)
	if err != nil {
		return nil, err
	}
	req.URL.Opaque = "//" + u.Host + encodePath(path)
	for k, v := range header {
		req.Header.Set(k, v)
	}
	payload := EmptySHA256
	if body != nil {
		req.ContentLength = size
		payload = UnsignedPayload
		if size == 0 {
			req.Body = http.NoBody
		}
	}
	c.signer.sign(req, path, query, payload, c.Now())
	resp, err := c.HTTP.Do(req)
	if err != nil {
		return nil, err
	}
	if resp.StatusCode/100 != 2 {
		defer resp.Body.Close()
		b, _ := io.ReadAll(io.LimitReader(resp.Body, 64<<10))
		var x struct {
			Code    string `xml:"Code"`
			Message string `xml:"Message"`
		}
		_ = xml.Unmarshal(b, &x)
		return nil, &Error{Status: resp.StatusCode, Code: x.Code, Message: x.Message}
	}
	return resp, nil
}

func (c *Client) drain(resp *http.Response, err error) error {
	if err != nil {
		return err
	}
	_, _ = io.Copy(io.Discard, resp.Body)
	return resp.Body.Close()
}

// List returns every object of the bucket, page by page.
func (c *Client) List(ctx context.Context) ([]Object, error) {
	var all []Object
	token := ""
	for {
		q := map[string]string{"list-type": "2", "max-keys": "1000"}
		if token != "" {
			q["continuation-token"] = token
		}
		resp, err := c.do(ctx, "GET", "", q, nil, 0, nil)
		if err != nil {
			return nil, err
		}
		var page struct {
			Contents []struct {
				Key  string `xml:"Key"`
				Size int64  `xml:"Size"`
				ETag string `xml:"ETag"`
			} `xml:"Contents"`
			IsTruncated bool   `xml:"IsTruncated"`
			Next        string `xml:"NextContinuationToken"`
		}
		err = xml.NewDecoder(resp.Body).Decode(&page)
		resp.Body.Close()
		if err != nil {
			return nil, err
		}
		for _, o := range page.Contents {
			all = append(all, Object{Key: o.Key, Size: o.Size, ETag: strings.Trim(o.ETag, `"`)})
		}
		if !page.IsTruncated || page.Next == "" {
			return all, nil
		}
		token = page.Next
	}
}

// Put uploads one object in a single request.
func (c *Client) Put(ctx context.Context, key string, body io.Reader, size int64, contentType string) error {
	h := map[string]string{}
	if contentType != "" {
		h["Content-Type"] = contentType
	}
	if body == nil {
		body = bytes.NewReader(nil)
	}
	return c.drain(c.do(ctx, "PUT", key, nil, body, size, h))
}

// GetRange returns bytes start..end (inclusive) of an object: tags are read without downloading the file.
func (c *Client) GetRange(ctx context.Context, key string, start, end int64) ([]byte, error) {
	resp, err := c.do(ctx, "GET", key, nil, nil, 0, map[string]string{"Range": fmt.Sprintf("bytes=%d-%d", start, end)})
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	return io.ReadAll(io.LimitReader(resp.Body, end-start+1))
}

// Get downloads a whole small object (Melobox/collection.json); limit guards against a wrong key.
func (c *Client) Get(ctx context.Context, key string, limit int64) ([]byte, error) {
	resp, err := c.do(ctx, "GET", key, nil, nil, 0, nil)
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

// IsNotFound reports a key that isn't in the bucket.
func IsNotFound(err error) bool {
	var e *Error
	return errors.As(err, &e) && (e.Status == 404 || e.Code == "NoSuchKey")
}

func (c *Client) Delete(ctx context.Context, key string) error {
	return c.drain(c.do(ctx, "DELETE", key, nil, nil, 0, nil))
}

// CreateMultipart starts a multipart upload and returns its id.
func (c *Client) CreateMultipart(ctx context.Context, key, contentType string) (string, error) {
	h := map[string]string{}
	if contentType != "" {
		h["Content-Type"] = contentType
	}
	resp, err := c.do(ctx, "POST", key, map[string]string{"uploads": ""}, nil, 0, h)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	var x struct {
		UploadID string `xml:"UploadId"`
	}
	if err := xml.NewDecoder(resp.Body).Decode(&x); err != nil {
		return "", err
	}
	if x.UploadID == "" {
		return "", errors.New("no UploadId in the answer")
	}
	return x.UploadID, nil
}

// Part is an uploaded part of a multipart upload.
type Part struct {
	Number int    `json:"n"`
	ETag   string `json:"etag"`
	Size   int64  `json:"size"`
}

// UploadPart sends part number n (from 1) and returns its ETag.
func (c *Client) UploadPart(ctx context.Context, key, uploadID string, n int, body io.Reader, size int64) (string, error) {
	q := map[string]string{"partNumber": strconv.Itoa(n), "uploadId": uploadID}
	resp, err := c.do(ctx, "PUT", key, q, body, size, nil)
	if err != nil {
		return "", err
	}
	etag := resp.Header.Get("ETag")
	_ = c.drain(resp, nil)
	return etag, nil
}

// ListParts returns the parts already uploaded (to continue after a break).
func (c *Client) ListParts(ctx context.Context, key, uploadID string) ([]Part, error) {
	var all []Part
	marker := ""
	for {
		q := map[string]string{"uploadId": uploadID}
		if marker != "" {
			q["part-number-marker"] = marker
		}
		resp, err := c.do(ctx, "GET", key, q, nil, 0, nil)
		if err != nil {
			return nil, err
		}
		var x struct {
			Parts []struct {
				Number int    `xml:"PartNumber"`
				ETag   string `xml:"ETag"`
				Size   int64  `xml:"Size"`
			} `xml:"Part"`
			IsTruncated bool   `xml:"IsTruncated"`
			Next        string `xml:"NextPartNumberMarker"`
		}
		err = xml.NewDecoder(resp.Body).Decode(&x)
		resp.Body.Close()
		if err != nil {
			return nil, err
		}
		for _, p := range x.Parts {
			all = append(all, Part{Number: p.Number, ETag: p.ETag, Size: p.Size})
		}
		if !x.IsTruncated || x.Next == "" {
			return all, nil
		}
		marker = x.Next
	}
}

// CompleteMultipart joins the parts (in order) into the object.
func (c *Client) CompleteMultipart(ctx context.Context, key, uploadID string, parts []Part) error {
	var b strings.Builder
	b.WriteString("<CompleteMultipartUpload>")
	for _, p := range parts {
		fmt.Fprintf(&b, "<Part><PartNumber>%d</PartNumber><ETag>%s</ETag></Part>", p.Number, xmlEscape(p.ETag))
	}
	b.WriteString("</CompleteMultipartUpload>")
	body := b.String()
	return c.drain(c.do(ctx, "POST", key, map[string]string{"uploadId": uploadID}, strings.NewReader(body), int64(len(body)),
		map[string]string{"Content-Type": "application/xml"}))
}

func (c *Client) AbortMultipart(ctx context.Context, key, uploadID string) error {
	return c.drain(c.do(ctx, "DELETE", key, map[string]string{"uploadId": uploadID}, nil, 0, nil))
}

func xmlEscape(s string) string {
	var b bytes.Buffer
	_ = xml.EscapeText(&b, []byte(s))
	return b.String()
}
