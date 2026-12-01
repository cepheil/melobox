// Package invite builds the connection string the phone scans as a QR code. It must match
// R2Invite in core/cloud (Android) byte for byte: both are checked against
// testdata/invite-vectors.json at the repository root.
package invite

import (
	"errors"
	"net/url"
	"regexp"
	"strings"
)

const prefix = "melobox:r2?"

// Config is a read-only R2 connection.
type Config struct {
	Endpoint  string // https://<account>.r2.cloudflarestorage.com, no trailing slash
	Bucket    string
	AccessKey string
	SecretKey string
	Name      string // optional label of the collection
}

var (
	hex32  = regexp.MustCompile(`^[0-9a-fA-F]{32}$`)
	hex64  = regexp.MustCompile(`^[0-9a-fA-F]{64}$`)
	bucket = regexp.MustCompile(`^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$`)
)

// ParseEndpoint accepts an account ID, the account S3 URL or the bucket S3 URL as Cloudflare
// shows it ("…/bucket"). Returns the endpoint and the bucket found in the URL, if any.
func ParseEndpoint(input string) (endpoint, bucketFromURL string, err error) {
	t := strings.TrimSpace(input)
	if t == "" {
		return "", "", errors.New("empty address")
	}
	if hex32.MatchString(t) {
		return "https://" + strings.ToLower(t) + ".r2.cloudflarestorage.com", "", nil
	}
	if !strings.Contains(t, "://") {
		t = "https://" + t
	}
	u, err := url.Parse(t)
	if err != nil || u.Host == "" {
		return "", "", errors.New("not an address")
	}
	if strings.ToLower(u.Scheme) != "https" {
		return "", "", errors.New("the address must start with https://")
	}
	b := strings.SplitN(strings.Trim(u.Path, "/"), "/", 2)[0]
	return "https://" + strings.ToLower(u.Host), b, nil
}

// Validate checks the shapes the phone expects (32/64 hex keys, R2 bucket naming).
func (c Config) Validate() error {
	switch {
	case !bucket.MatchString(c.Bucket):
		return errors.New("bucket: lowercase letters, digits and hyphens, 3–63 characters")
	case !hex32.MatchString(c.AccessKey):
		return errors.New("Access Key ID is 32 characters (0–9, a–f)")
	case !hex64.MatchString(c.SecretKey):
		return errors.New("Secret Access Key is 64 characters (0–9, a–f)")
	}
	return nil
}

// enc matches java.net.URLEncoder.encode(s, UTF-8) with "+" written as "%20" (what the phone does):
// letters, digits and . - * _ stay; everything else is %XX in upper case.
func enc(s string) string {
	var b strings.Builder
	for _, c := range []byte(s) {
		if c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '.' || c == '-' || c == '*' || c == '_' {
			b.WriteByte(c)
		} else {
			const hexDigits = "0123456789ABCDEF"
			b.WriteByte('%')
			b.WriteByte(hexDigits[c>>4])
			b.WriteByte(hexDigits[c&15])
		}
	}
	return b.String()
}

// Encode returns melobox:r2?v=1&e=…&b=…&k=…&s=…[&n=…].
func (c Config) Encode() string {
	s := prefix + "v=1&e=" + enc(c.Endpoint) + "&b=" + enc(c.Bucket) + "&k=" + enc(c.AccessKey) + "&s=" + enc(c.SecretKey)
	if c.Name != "" {
		s += "&n=" + enc(c.Name)
	}
	return s
}

// Decode parses an invite; unknown parameters are ignored, other versions rejected.
func Decode(text string) (Config, error) {
	t := strings.TrimSpace(text)
	if !strings.HasPrefix(strings.ToLower(t), prefix) {
		return Config{}, errors.New("not a Melobox invite")
	}
	q := map[string]string{}
	for _, pair := range strings.Split(t[len(prefix):], "&") {
		k, v, ok := strings.Cut(pair, "=")
		if !ok || k == "" {
			continue
		}
		if d, err := url.PathUnescape(strings.ReplaceAll(v, "+", "%20")); err == nil {
			q[k] = d
		}
	}
	if q["v"] != "1" {
		return Config{}, errors.New("unsupported invite version")
	}
	endpoint, b, err := ParseEndpoint(q["e"])
	if err != nil {
		return Config{}, err
	}
	if q["b"] != "" {
		b = strings.TrimSpace(q["b"])
	}
	c := Config{Endpoint: endpoint, Bucket: b, AccessKey: strings.TrimSpace(q["k"]), SecretKey: strings.TrimSpace(q["s"]), Name: strings.TrimSpace(q["n"])}
	if c.Bucket == "" || c.AccessKey == "" || c.SecretKey == "" {
		return Config{}, errors.New("incomplete invite")
	}
	return c, nil
}
