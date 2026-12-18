package secret

import (
	"bytes"
	"testing"
)

func TestRoundTrip(t *testing.T) {
	plain := []byte("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
	enc, err := Protect(plain)
	if err != nil {
		t.Fatal(err)
	}
	if bytes.Contains(enc, plain) {
		t.Fatal("not encrypted")
	}
	dec, err := Unprotect(enc)
	if err != nil || !bytes.Equal(dec, plain) {
		t.Fatal(string(dec), err)
	}
	if _, err := Unprotect(append(enc[:len(enc)-1], enc[len(enc)-1]^1)); err == nil {
		t.Fatal("tampered blob decrypted")
	}
}
