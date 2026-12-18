package s3

import (
	"net/url"
	"regexp"
	"strings"
)

// S3-compatible storages Melobox knows by their endpoint: the name to show and the region the
// signature needs. Must match core/cloud S3Endpoints on the phone (../testdata/s3-endpoints.json).
var known = []struct {
	host     *regexp.Regexp
	provider string
	region   string // "$1": the first group of host
}{
	{regexp.MustCompile(`\.r2\.cloudflarestorage\.com$`), "Cloudflare R2", "auto"},
	{regexp.MustCompile(`^s3\.([a-z0-9-]+)\.backblazeb2\.com$`), "Backblaze B2", "$1"},
	{regexp.MustCompile(`^storage\.yandexcloud\.net$`), "Yandex Object Storage", "ru-central1"},
	{regexp.MustCompile(`^s3\.wasabisys\.com$`), "Wasabi", "us-east-1"},
	{regexp.MustCompile(`^s3\.([a-z0-9-]+)\.wasabisys\.com$`), "Wasabi", "$1"},
	{regexp.MustCompile(`^([a-z0-9-]+)\.your-objectstorage\.com$`), "Hetzner Object Storage", "$1"},
	{regexp.MustCompile(`^s3\.([a-z0-9-]+)\.storage\.selcloud\.ru$`), "Selectel", "$1"},
	{regexp.MustCompile(`^s3\.amazonaws\.com$`), "Amazon S3", "us-east-1"},
	{regexp.MustCompile(`^s3[.-]([a-z0-9-]+)\.amazonaws\.com$`), "Amazon S3", "$1"},
}

const defaultRegion = "us-east-1"

func hostOf(endpoint string) string {
	u, err := url.Parse(strings.TrimSpace(endpoint))
	if err != nil {
		return ""
	}
	return strings.ToLower(u.Hostname())
}

// Provider is the storage's name, "" when unknown.
func Provider(endpoint string) string {
	h := hostOf(endpoint)
	for _, k := range known {
		if k.host.MatchString(h) {
			return k.provider
		}
	}
	return ""
}

// RegionOf is the region requests to endpoint are signed for.
func RegionOf(endpoint string) string {
	h := hostOf(endpoint)
	for _, k := range known {
		if m := k.host.FindStringSubmatch(h); m != nil {
			if k.region == "$1" {
				return m[1]
			}
			return k.region
		}
	}
	return defaultRegion
}

// IsR2 tells Cloudflare R2, whose keys have a fixed shape (32 and 64 hex characters).
func IsR2(endpoint string) bool { return RegionOf(endpoint) == "auto" }
