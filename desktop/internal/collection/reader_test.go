package collection

import (
	"context"
	"encoding/binary"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"melobox.app/desktop/internal/s3"
)

// A FLAC with a comment block and 5 MB of audio: the tags come from two small ranged requests.
func TestFilesReadsCloudTagsByRange(t *testing.T) {
	comment := func(kv ...string) []byte {
		b := binary.LittleEndian.AppendUint32(nil, 0)
		b = binary.LittleEndian.AppendUint32(b, uint32(len(kv)))
		for _, s := range kv {
			b = binary.LittleEndian.AppendUint32(b, uint32(len(s)))
			b = append(b, s...)
		}
		return b
	}
	c := comment("TITLE=Кукушка", "ARTIST=Кино")
	file := append([]byte("fLaC"), 0x80|4, byte(len(c)>>16), byte(len(c)>>8), byte(len(c)))
	file = append(file, c...)
	file = append(file, make([]byte, 5<<20)...)

	served := 0
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var a, b int
		if _, err := fmt.Sscanf(r.Header.Get("Range"), "bytes=%d-%d", &a, &b); err != nil || !strings.HasSuffix(r.URL.Path, "/a.flac") {
			w.WriteHeader(400)
			return
		}
		if b >= len(file) {
			b = len(file) - 1
		}
		served += b - a + 1
		w.WriteHeader(206)
		w.Write(file[a : b+1])
	}))
	defer srv.Close()
	f := Files{Storages: map[string]Ranged{"music": s3.New(srv.URL, "music", strings.Repeat("a", 32), strings.Repeat("b", 64))}}
	tg, err := f.Cloud(context.Background(), "music", "a.flac", int64(len(file)))
	if err != nil || tg == nil || tg.Title != "Кукушка" || tg.Artist != "Кино" {
		t.Fatalf("%+v %v", tg, err)
	}
	if served > 300<<10 {
		t.Errorf("downloaded %d of %d bytes", served, len(file))
	}
}
