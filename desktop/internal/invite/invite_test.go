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
	ok := Config{Bucket: "melobox-music", AccessKey: "fedcba9876543210fedcba9876543210", SecretKey: "ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12"}
	if err := ok.Validate(); err != nil {
		t.Error(err)
	}
	bad := ok
	bad.SecretKey = "Ab3_dE5-gH7iJ9kL1mN3oP5qR7sT9uV1wX3yZ5aB" // the API "Token value", a common mix-up
	if bad.Validate() == nil {
		t.Error("token value accepted as secret")
	}
}
