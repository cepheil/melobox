package s3

import (
	"context"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"
)

// Worked examples from the AWS S3 documentation ("Signature Calculations for the Authorization
// Header"), the same ones core/cloud SigV4Test checks on the phone side.
var aws = signer{accessKey: "AKIAIOSFODNN7EXAMPLE", secretKey: "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY", region: "us-east-1"}
var awsTime = time.Date(2013, 5, 24, 0, 0, 0, 0, time.UTC)

func signature(req *http.Request) string {
	a := req.Header.Get("Authorization")
	return a[strings.Index(a, "Signature=")+len("Signature="):]
}

func TestGetObjectWithRangeMatchesAwsExample(t *testing.T) {
	req, _ := http.NewRequest("GET", "https://examplebucket.s3.amazonaws.com/test.txt", nil)
	req.Header.Set("Range", "bytes=0-9")
	aws.sign(req, "/test.txt", nil, EmptySHA256, awsTime)
	if got := signature(req); got != "f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41" {
		t.Fatalf("signature %s", got)
	}
	if !strings.Contains(req.Header.Get("Authorization"), "SignedHeaders=host;range;x-amz-content-sha256;x-amz-date") {
		t.Fatal(req.Header.Get("Authorization"))
	}
}

func TestListObjectsMatchesAwsExample(t *testing.T) {
	req, _ := http.NewRequest("GET", "https://examplebucket.s3.amazonaws.com/?max-keys=2&prefix=J", nil)
	aws.sign(req, "/", map[string]string{"max-keys": "2", "prefix": "J"}, EmptySHA256, awsTime)
	if got := signature(req); got != "34b48302e7b5fa45bde8084f4b7868a86f0a534bc59db6670ed5711ef69dc6f7" {
		t.Fatalf("signature %s", got)
	}
}

func TestPathEncodingKeepsSlashesAndEncodesEverythingElse(t *testing.T) {
	if got := encodePath("/music/Кино/01 Track (1).mp3"); got != "/music/%D0%9A%D0%B8%D0%BD%D0%BE/01%20Track%20%281%29.mp3" {
		t.Fatal(got)
	}
	if encode("a/b") != "a%2Fb" || encode("-_.~") != "-_.~" {
		t.Fatal("encode")
	}
}

// fake is a tiny in-memory S3: enough to check what the client sends and parses.
type fake struct {
	mu      sync.Mutex
	objects map[string][]byte
	parts   map[int][]byte
	paths   []string
	deny    bool
}

func (f *fake) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.paths = append(f.paths, r.Method+" "+r.URL.EscapedPath()+"?"+r.URL.RawQuery)
	if !strings.HasPrefix(r.Header.Get("Authorization"), "AWS4-HMAC-SHA256 Credential=") {
		w.WriteHeader(403)
		return
	}
	if f.deny && r.Method != "GET" {
		w.WriteHeader(403)
		io.WriteString(w, `<Error><Code>AccessDenied</Code><Message>Access Denied</Message></Error>`)
		return
	}
	key := strings.TrimPrefix(r.URL.Path, "/music/")
	q := r.URL.Query()
	switch {
	case r.Method == "GET" && r.URL.Path == "/music":
		if q.Get("continuation-token") == "" {
			io.WriteString(w, `<ListBucketResult><Contents><Key>a/1.flac</Key><Size>10</Size><ETag>"e1"</ETag></Contents><IsTruncated>true</IsTruncated><NextContinuationToken>t2</NextContinuationToken></ListBucketResult>`)
		} else {
			io.WriteString(w, `<ListBucketResult><Contents><Key>b/2.mp3</Key><Size>20</Size></Contents><IsTruncated>false</IsTruncated></ListBucketResult>`)
		}
	case r.Method == "PUT" && q.Get("uploadId") != "":
		b, _ := io.ReadAll(r.Body)
		n := 0
		for _, c := range q.Get("partNumber") {
			n = n*10 + int(c-'0')
		}
		f.parts[n] = b
		w.Header().Set("ETag", `"p`+q.Get("partNumber")+`"`)
	case r.Method == "PUT":
		b, _ := io.ReadAll(r.Body)
		f.objects[key] = b
	case r.Method == "POST" && q.Has("uploads"):
		io.WriteString(w, `<InitiateMultipartUploadResult><UploadId>U1</UploadId></InitiateMultipartUploadResult>`)
	case r.Method == "GET" && r.Header.Get("Range") != "":
		var a, b int
		fmt.Sscanf(r.Header.Get("Range"), "bytes=%d-%d", &a, &b)
		obj := f.objects[key]
		if b >= len(obj) {
			b = len(obj) - 1
		}
		w.WriteHeader(206)
		w.Write(obj[a : b+1])
	case r.Method == "GET" && q.Get("uploadId") == "":
		obj, ok := f.objects[key]
		if !ok {
			w.WriteHeader(404)
			io.WriteString(w, `<Error><Code>NoSuchKey</Code><Message>no</Message></Error>`)
			return
		}
		w.Write(obj)
	case r.Method == "GET" && q.Get("uploadId") != "":
		io.WriteString(w, `<ListPartsResult><Part><PartNumber>1</PartNumber><ETag>"p1"</ETag><Size>3</Size></Part><IsTruncated>false</IsTruncated></ListPartsResult>`)
	case r.Method == "POST" && q.Get("uploadId") != "":
		body, _ := io.ReadAll(r.Body)
		if !strings.Contains(string(body), `<PartNumber>2</PartNumber><ETag>&#34;p2&#34;</ETag>`) {
			w.WriteHeader(400)
			return
		}
		f.objects[key] = append(append([]byte{}, f.parts[1]...), f.parts[2]...)
	case r.Method == "DELETE":
		delete(f.objects, key)
		w.WriteHeader(204)
	}
}

func newFake(t *testing.T) (*fake, *Client) {
	f := &fake{objects: map[string][]byte{}, parts: map[int][]byte{}}
	srv := httptest.NewServer(f)
	t.Cleanup(srv.Close)
	return f, New(srv.URL, "music", strings.Repeat("a", 32), strings.Repeat("b", 64))
}

func TestGetRangeReadsPartOfAnObject(t *testing.T) {
	f, c := newFake(t)
	f.objects["a/1.flac"] = []byte("0123456789")
	b, err := c.GetRange(context.Background(), "a/1.flac", 2, 5)
	if err != nil || string(b) != "2345" {
		t.Fatalf("got %q, %v", b, err)
	}
	if !strings.HasPrefix(f.paths[len(f.paths)-1], "GET /music/a/1.flac") {
		t.Errorf("request %s", f.paths[len(f.paths)-1])
	}
}

func TestGetReadsAWholeObjectAndReportsAMissingOne(t *testing.T) {
	f, c := newFake(t)
	f.objects["Melobox/collection.json"] = []byte(`{}`)
	if b, err := c.Get(context.Background(), "Melobox/collection.json", 10); err != nil || string(b) != "{}" {
		t.Fatalf("got %q, %v", b, err)
	}
	if _, err := c.Get(context.Background(), "Melobox/collection.json", 1); err == nil {
		t.Error("the limit is ignored")
	}
	if _, err := c.Get(context.Background(), "nope.json", 10); !IsNotFound(err) {
		t.Errorf("missing object: %v", err)
	}
}

func TestListFollowsPages(t *testing.T) {
	_, c := newFake(t)
	objs, err := c.List(context.Background())
	if err != nil || len(objs) != 2 || objs[0] != (Object{"a/1.flac", 10, "e1"}) || objs[1].Key != "b/2.mp3" {
		t.Fatal(objs, err)
	}
}

func TestPutSendsEncodedKey(t *testing.T) {
	f, c := newFake(t)
	if err := c.Put(context.Background(), "Кино/01 Группа крови.mp3", strings.NewReader("abc"), 3, "audio/mpeg"); err != nil {
		t.Fatal(err)
	}
	if string(f.objects["Кино/01 Группа крови.mp3"]) != "abc" {
		t.Fatal(f.objects)
	}
	if !strings.Contains(f.paths[0], "/music/%D0%9A%D0%B8%D0%BD%D0%BE/01%20") {
		t.Fatal(f.paths[0])
	}
}

func TestMultipartFlow(t *testing.T) {
	f, c := newFake(t)
	ctx := context.Background()
	id, err := c.CreateMultipart(ctx, "big.flac", "audio/flac")
	if err != nil || id != "U1" {
		t.Fatal(id, err)
	}
	e1, _ := c.UploadPart(ctx, "big.flac", id, 1, strings.NewReader("abc"), 3)
	e2, _ := c.UploadPart(ctx, "big.flac", id, 2, strings.NewReader("de"), 2)
	done, _ := c.ListParts(ctx, "big.flac", id)
	if len(done) != 1 || done[0].Number != 1 || done[0].Size != 3 {
		t.Fatal(done)
	}
	if err := c.CompleteMultipart(ctx, "big.flac", id, []Part{{1, e1, 3}, {2, e2, 2}}); err != nil {
		t.Fatal(err)
	}
	if string(f.objects["big.flac"]) != "abcde" {
		t.Fatal(string(f.objects["big.flac"]))
	}
}

func TestReadOnlyKeyIsAccessDenied(t *testing.T) {
	f, c := newFake(t)
	f.deny = true
	err := c.Put(context.Background(), "x", strings.NewReader("1"), 1, "")
	if !IsAccessDenied(err) {
		t.Fatal(err)
	}
}
