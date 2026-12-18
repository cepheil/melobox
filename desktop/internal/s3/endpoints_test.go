package s3

import (
	"encoding/json"
	"os"
	"testing"
)

func TestEndpointsMatchTheSharedVectors(t *testing.T) {
	b, err := os.ReadFile("../../../testdata/s3-endpoints.json")
	if err != nil {
		t.Fatal(err)
	}
	var f struct {
		Vectors []struct {
			Endpoint string  `json:"endpoint"`
			Provider *string `json:"provider"`
			Region   string  `json:"region"`
		} `json:"vectors"`
	}
	if err := json.Unmarshal(b, &f); err != nil || len(f.Vectors) < 10 {
		t.Fatal(err, len(f.Vectors))
	}
	for _, v := range f.Vectors {
		want := ""
		if v.Provider != nil {
			want = *v.Provider
		}
		if got := Provider(v.Endpoint); got != want {
			t.Errorf("%s: provider %q, want %q", v.Endpoint, got, want)
		}
		if got := RegionOf(v.Endpoint); got != v.Region {
			t.Errorf("%s: region %q, want %q", v.Endpoint, got, v.Region)
		}
	}
}

func TestClientSignsForTheEndpointsRegion(t *testing.T) {
	if c := New("https://s3.us-west-004.backblazeb2.com", "b", "k", "s"); c.signer.region != "us-west-004" {
		t.Fatal(c.signer.region)
	}
}
