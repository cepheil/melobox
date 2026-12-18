package onedrive

import (
	"context"
	"net/http"
	"net/url"
	"os"

	"melobox.app/desktop/internal/oauth"
)

// Microsoft identity platform, any account (personal OneDrive and work / school).
// https://learn.microsoft.com/entra/identity-platform/v2-oauth2-auth-code-flow
const (
	AuthURL  = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize"
	TokenURL = "https://login.microsoftonline.com/common/oauth2/v2.0/token"
	// The whole drive (music already there is seen); offline_access gives a refresh token.
	Scope = "Files.ReadWrite offline_access"
	// What the phone gets: reading only.
	ScopeRead = "Files.Read offline_access"
)

// App is Melobox's registration in Microsoft Entra (platform "Mobile and desktop applications",
// redirect URI http://localhost). It is a public client: there is no secret. The ID comes from
//
//	-ldflags "-X melobox.app/desktop/internal/onedrive.clientID=…"
//
// or MELOBOX_MICROSOFT_ID in the environment.
type App struct {
	ClientID          string
	AuthURL, TokenURL string // the real ones when empty; test servers in tests
	HTTP              *http.Client
}

var clientID string

var Melobox = func() App {
	id := clientID
	if id == "" {
		id = os.Getenv("MELOBOX_MICROSOFT_ID")
	}
	return App{ClientID: id}
}()

func Registered() bool { return Melobox.ClientID != "" }

func or(s, def string) string {
	if s != "" {
		return s
	}
	return def
}

func (a App) client() oauth.Client { return a.clientFor(Scope) }

func (a App) clientFor(scope string) oauth.Client {
	return oauth.Client{ClientID: a.ClientID, AuthURL: or(a.AuthURL, AuthURL), TokenURL: or(a.TokenURL, TokenURL),
		Scope: scope, Host: "localhost", RenewScope: true, HTTP: a.HTTP,
		Extra: url.Values{"prompt": {"select_account"}}}
}

// SignInRead is a second sign-in for the phone's token, which can only read.
func (a App) SignInRead(ctx context.Context, open func(string)) (oauth.Token, error) {
	return a.clientFor(ScopeRead).SignIn(ctx, open)
}

func (a App) SignIn(ctx context.Context, open func(string)) (oauth.Token, error) {
	return a.client().SignIn(ctx, open)
}

func (a App) Renew(ctx context.Context, t oauth.Token) (oauth.Token, error) {
	return a.client().Renew(ctx, t)
}
