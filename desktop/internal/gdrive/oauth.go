package gdrive

import (
	"context"
	"net/http"
	"net/url"
	"os"

	"melobox.app/desktop/internal/oauth"
)

// Sign-in the way Google wants it from a desktop program (see package oauth).
// https://developers.google.com/identity/protocols/oauth2/native-app
const (
	AuthURL  = "https://accounts.google.com/o/oauth2/v2/auth"
	TokenURL = "https://oauth2.googleapis.com/token"
	// Only the files Melobox itself created (or the user opened with it): not a restricted
	// scope, so no paid security review is needed.
	Scope = "https://www.googleapis.com/auth/drive.file"
)

// App is Melobox's OAuth client in Google Cloud (type "Desktop app"). Google says outright that
// a desktop client's secret isn't a secret. The ID and secret still aren't kept in the source:
//
//	-ldflags "-X melobox.app/desktop/internal/gdrive.clientID=… -X melobox.app/desktop/internal/gdrive.clientSecret=…"
//
// or MELOBOX_GOOGLE_ID / MELOBOX_GOOGLE_SECRET in the environment.
type App struct {
	ClientID, ClientSecret string
	AuthURL, TokenURL      string // the real ones when empty; test servers in tests
	HTTP                   *http.Client
}

type Token = oauth.Token

var ErrDenied = oauth.ErrDenied

var clientID, clientSecret string

var Melobox = func() App {
	id, secret := clientID, clientSecret
	if id == "" {
		id, secret = os.Getenv("MELOBOX_GOOGLE_ID"), os.Getenv("MELOBOX_GOOGLE_SECRET")
	}
	return App{ClientID: id, ClientSecret: secret}
}()

func Registered() bool { return Melobox.ClientID != "" }

func or(s, def string) string {
	if s != "" {
		return s
	}
	return def
}

func (a App) client() oauth.Client {
	return oauth.Client{ClientID: a.ClientID, ClientSecret: a.ClientSecret, AuthURL: or(a.AuthURL, AuthURL),
		TokenURL: or(a.TokenURL, TokenURL), Scope: Scope, Host: "127.0.0.1", HTTP: a.HTTP,
		Extra: url.Values{"access_type": {"offline"}, "prompt": {"consent"}}}
}

// SignIn opens Google's page with open(url) and waits for the browser to come back.
func (a App) SignIn(ctx context.Context, open func(string)) (Token, error) {
	return a.client().SignIn(ctx, open)
}

// Renew gets a fresh access token.
func (a App) Renew(ctx context.Context, t Token) (Token, error) { return a.client().Renew(ctx, t) }
