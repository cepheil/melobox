// Package oauth is the sign-in desktop programs use with Google and Microsoft: the browser opens
// the provider's page and comes back to a one-time address on this computer, with PKCE (RFC 8252).
package oauth

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"strings"
	"time"
)

// Client is a registered app at one provider.
type Client struct {
	ClientID     string
	ClientSecret string // "" for public clients (Microsoft)
	AuthURL      string
	TokenURL     string
	Scope        string
	Host         string     // in the return address: "127.0.0.1" (Google) or "localhost" (Microsoft)
	Extra        url.Values // more parameters for the page (access_type=offline…)
	RenewScope   bool       // send the scope again when renewing (Microsoft)
	HTTP         *http.Client
}

// Token: Access lives about an hour, Refresh gets new ones.
type Token struct {
	Access  string    `json:"access"`
	Refresh string    `json:"refresh"`
	Expires time.Time `json:"expires"`
}

// ErrDenied: the user declined on the provider's page.
var ErrDenied = errors.New("access denied on the sign-in page")

func (c Client) http() *http.Client {
	if c.HTTP != nil {
		return c.HTTP
	}
	return &http.Client{Timeout: 30 * time.Second}
}

func random() string {
	b := make([]byte, 32)
	_, _ = rand.Read(b)
	return base64.RawURLEncoding.EncodeToString(b)
}

// SignIn opens the provider's page with open(url) and waits for the browser to come back.
func (c Client) SignIn(ctx context.Context, open func(string)) (Token, error) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return Token{}, err
	}
	defer ln.Close()
	host := c.Host
	if host == "" {
		host = "127.0.0.1"
	}
	redirect := fmt.Sprintf("http://%s:%d", host, ln.Addr().(*net.TCPAddr).Port)
	verifier, state := random(), random()
	sum := sha256.Sum256([]byte(verifier))
	q := url.Values{
		"client_id": {c.ClientID}, "redirect_uri": {redirect}, "response_type": {"code"}, "scope": {c.Scope},
		"code_challenge": {base64.RawURLEncoding.EncodeToString(sum[:])}, "code_challenge_method": {"S256"},
		"state": {state},
	}
	for k, v := range c.Extra {
		q[k] = v
	}
	type result struct {
		code string
		err  error
	}
	got := make(chan result, 1)
	srv := &http.Server{Handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		v := r.URL.Query()
		if v.Get("state") != state {
			http.Error(w, "unexpected request", http.StatusBadRequest)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		var res result
		switch {
		case v.Get("code") != "":
			res.code = v.Get("code")
			io.WriteString(w, page("Можно вернуться в Melobox. / You can go back to Melobox."))
		case v.Get("error") == "access_denied":
			res.err = ErrDenied
			io.WriteString(w, page("Доступ не разрешён. / Access wasn't allowed."))
		default:
			res.err = fmt.Errorf("sign-in: %s %s", v.Get("error"), v.Get("error_description"))
			io.WriteString(w, page("Ошибка / Error: "+v.Get("error")))
		}
		select {
		case got <- res:
		default:
		}
	})}
	go srv.Serve(ln)
	defer srv.Close()
	open(c.AuthURL + "?" + q.Encode())
	var res result
	select {
	case <-ctx.Done():
		return Token{}, ctx.Err()
	case res = <-got:
	}
	if res.err != nil {
		return Token{}, res.err
	}
	return c.token(ctx, url.Values{"grant_type": {"authorization_code"}, "code": {res.code},
		"redirect_uri": {redirect}, "code_verifier": {verifier}}, Token{})
}

func page(text string) string {
	return `<!DOCTYPE html><meta charset="utf-8"><title>Melobox</title>` +
		`<body style="font:18px system-ui;display:grid;place-items:center;height:90vh"><p>` + text + `</p>`
}

// Renew gets a fresh access token (and, at Microsoft, a fresh refresh token: keep it).
func (c Client) Renew(ctx context.Context, t Token) (Token, error) {
	return c.token(ctx, url.Values{"grant_type": {"refresh_token"}, "refresh_token": {t.Refresh}}, t)
}

func (c Client) token(ctx context.Context, form url.Values, old Token) (Token, error) {
	form.Set("client_id", c.ClientID)
	if c.ClientSecret != "" {
		form.Set("client_secret", c.ClientSecret)
	}
	if c.RenewScope && form.Get("grant_type") == "refresh_token" {
		form.Set("scope", c.Scope)
	}
	req, err := http.NewRequestWithContext(ctx, "POST", c.TokenURL, strings.NewReader(form.Encode()))
	if err != nil {
		return Token{}, err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	resp, err := c.http().Do(req)
	if err != nil {
		return Token{}, err
	}
	defer resp.Body.Close()
	var r struct {
		AccessToken  string `json:"access_token"`
		RefreshToken string `json:"refresh_token"`
		ExpiresIn    int64  `json:"expires_in"`
		Error        string `json:"error"`
		Description  string `json:"error_description"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 64<<10)).Decode(&r); err != nil {
		return Token{}, fmt.Errorf("token: %s", resp.Status)
	}
	if resp.StatusCode/100 != 2 || r.AccessToken == "" {
		return Token{}, fmt.Errorf("token: %s %s", r.Error, r.Description)
	}
	refresh := r.RefreshToken
	if refresh == "" {
		refresh = old.Refresh
	}
	return Token{Access: r.AccessToken, Refresh: refresh, Expires: time.Now().Add(time.Duration(r.ExpiresIn) * time.Second)}, nil
}
