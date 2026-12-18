package invite

import (
	"encoding/json"
	"os"
	"testing"
)

// The same vectors core/cloud R2InviteVectorsTest checks on the phone side.
func TestSharedVectors(t *testing.T) {
	data, err := os.ReadFile("../../../testdata/invite-vectors.json")
	if err != nil {
		t.Fatal(err)
	}
	var doc struct {
		Vectors []struct {
			Endpoint, Bucket, AccessKey, SecretKey, Encoded string
			Name                                            *string
		}
	}
	if err := json.Unmarshal(data, &doc); err != nil {
		t.Fatal(err)
	}
	if len(doc.Vectors) < 3 {
		t.Fatalf("only %d vectors", len(doc.Vectors))
	}
	for _, v := range doc.Vectors {
		c := Config{Endpoint: v.Endpoint, Bucket: v.Bucket, AccessKey: v.AccessKey, SecretKey: v.SecretKey}
		if v.Name != nil {
			c.Name = *v.Name
		}
		if got := c.Encode(); got != v.Encoded {
			t.Errorf("encode\n got %s\nwant %s", got, v.Encoded)
		}
		back, err := Decode(v.Encoded)
		if err != nil || back != c {
			t.Errorf("decode %s: %+v, %v", v.Encoded, back, err)
		}
	}
}

func TestParseEndpointLikeThePhone(t *testing.T) {
	e, b, err := ParseEndpoint(" 0123456789ABCDEF0123456789ABCDEF ")
	if err != nil || e != "https://0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com" || b != "" {
		t.Errorf("account id: %q %q %v", e, b, err)
	}
	e, b, _ = ParseEndpoint("https://abc.r2.cloudflarestorage.com/melobox-music")
	if e != "https://abc.r2.cloudflarestorage.com" || b != "melobox-music" {
		t.Errorf("bucket url: %q %q", e, b)
	}
	if _, _, err := ParseEndpoint("http://evil"); err == nil {
		t.Error("http must be rejected")
	}
}

func TestValidate(t *testing.T) {
	ok := Config{Endpoint: "https://0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com", Bucket: "melobox-music", AccessKey: "fedcba9876543210fedcba9876543210", SecretKey: "ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12"}
	if err := ok.Validate(); err != nil {
		t.Error(err)
	}
	bad := ok
	bad.SecretKey = "Ab3_dE5-gH7iJ9kL1mN3oP5qR7sT9uV1wX3yZ5aB" // the API "Token value", a common mix-up
	if bad.Validate() == nil {
		t.Error("token value accepted as secret")
	}
}

func TestValidateOtherStorages(t *testing.T) {
	b2 := Config{Endpoint: "https://s3.us-west-004.backblazeb2.com", Bucket: "my.music", AccessKey: "004a1b2c3d4e5f60000000001", SecretKey: "K004abcdefghijklmnopqrstuvwxyz0"}
	if err := b2.Validate(); err != nil {
		t.Fatal(err)
	}
	b2.SecretKey = "short"
	if b2.Validate() == nil {
		t.Error("a 5-character secret passed")
	}
	ya := Config{Endpoint: "https://storage.yandexcloud.net", Bucket: "music", AccessKey: "YCAJE0123456789abcdef", SecretKey: "YCN0123456789abcdefghijklmnopqrstuvwxyzA"}
	if err := ya.Validate(); err != nil {
		t.Fatal(err)
	}
	ya.AccessKey = "has space"
	if ya.Validate() == nil {
		t.Error("a key with a space passed")
	}
}

func TestDriveInvitesMatchTheSharedVectors(t *testing.T) {
	b, err := os.ReadFile("../../../testdata/drive-invites.json")
	if err != nil {
		t.Fatal(err)
	}
	var f struct {
		Vectors []struct {
			Drive
			Encoded string `json:"encoded"`
		} `json:"vectors"`
	}
	if err := json.Unmarshal(b, &f); err != nil || len(f.Vectors) < 4 {
		t.Fatal(err, len(f.Vectors))
	}
	for _, v := range f.Vectors {
		if got := v.Drive.Encode(); got != v.Encoded {
			t.Errorf("%s:\n got %s\nwant %s", v.Kind, got, v.Encoded)
		}
	}
}

// The same vectors the phone's CollectionInviteTest checks.
func TestCollectionVectors(t *testing.T) {
	data, err := os.ReadFile("../../../testdata/collection-invites.json")
	if err != nil {
		t.Fatal(err)
	}
	var doc struct {
		Vectors []struct {
			Collection
			Encoded string `json:"encoded"`
		}
	}
	if err := json.Unmarshal(data, &doc); err != nil {
		t.Fatal(err)
	}
	if len(doc.Vectors) < 2 {
		t.Fatalf("only %d vectors", len(doc.Vectors))
	}
	for _, v := range doc.Vectors {
		if got := v.Collection.Encode(); got != v.Encoded {
			t.Errorf("encode\n got %s\nwant %s", got, v.Encoded)
		}
		back, err := DecodeCollection(v.Encoded)
		if err != nil || back.Encode() != v.Encoded || len(back.Storages) != len(v.Storages) {
			t.Errorf("decode %s: %+v, %v", v.Encoded, back, err)
		}
		for _, l := range back.Storages {
			if l.Text[:8] != "melobox:" {
				t.Errorf("line %q", l.Text)
			}
		}
	}
	if IsCollection(doc.Vectors[0].Storages[0].Text) || !IsCollection(" " + doc.Vectors[0].Encoded) {
		t.Error("IsCollection")
	}
	if _, err := DecodeCollection("melobox:collection?v=1&c=abc"); err == nil {
		t.Error("no storages must be an error")
	}
}
