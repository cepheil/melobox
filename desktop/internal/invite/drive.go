package invite

import "strconv"

// Drive is a personal drive's connection for the phone's QR (the phone's DriveLink):
//
//	melobox:yadisk?v=1&t=<OAuth token>&x=<expires, Unix seconds>&a=<login>&n=<name>
//	melobox:gdrive?v=1&r=<refresh token>&c=<client ID>&s=<client secret>&a=<e-mail>&n=<name>
//	melobox:onedrive?v=1&r=<refresh token>&c=<client ID>&a=<account>&n=<name>
//
// Yandex and OneDrive tokens given to the phone can only read. Google's drive.file can't be
// narrowed to reading; the phone has no code that writes. ../testdata/drive-invites.json holds
// strings both sides must produce.
type Drive struct {
	Kind         string `json:"kind"` // "yadisk", "gdrive", "onedrive"
	Token        string `json:"token,omitempty"`
	Expires      int64  `json:"expires,omitempty"`
	Refresh      string `json:"refresh,omitempty"`
	ClientID     string `json:"clientId,omitempty"`
	ClientSecret string `json:"clientSecret,omitempty"`
	Account      string `json:"account"`
	Name         string `json:"name,omitempty"`
}

func (d Drive) Encode() string {
	s := "melobox:" + d.Kind + "?v=1"
	add := func(k, v string) {
		if v != "" {
			s += "&" + k + "=" + enc(v)
		}
	}
	switch d.Kind {
	case "yadisk":
		add("t", d.Token)
		add("x", strconv.FormatInt(d.Expires, 10))
	case "gdrive":
		add("r", d.Refresh)
		add("c", d.ClientID)
		add("s", d.ClientSecret)
	case "onedrive":
		add("r", d.Refresh)
		add("c", d.ClientID)
	}
	add("a", d.Account)
	add("n", d.Name)
	return s
}
