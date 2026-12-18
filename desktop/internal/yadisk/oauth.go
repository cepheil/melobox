package yadisk

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/url"
	"strings"
	"time"
)

// Sign-in without a browser redirect: the program shows a short code, the user opens
// https://oauth.yandex.ru/device and types it ("device code" flow,
// https://yandex.ru/dev/id/doc/ru/codes/screen-code-oauth).
const OAuth = "https://oauth.yandex.ru"

// Scopes. The program asks for both; the phone's token gets only reading.
const (
	ScopeRead  = "cloud_api:disk.read"
	ScopeWrite = "cloud_api:disk.write"
)

// App is Melobox's registration in Yandex OAuth (oauth.yandex.ru, "Для доступа к API или
// отладки"). A desktop program can't keep a secret from its user; Yandex still asks for it.
type App struct {
	ClientID, ClientSecret string
	Base                   string // OAuth; a test server in tests
	HTTP                   *http.Client
}

// Code is what the window shows: open URL, type UserCode.
type Code struct {
	DeviceCode string `json:"-"`
	UserCode   string `json:"userCode"`
	URL        string `json:"url"`
	Interval   int    `json:"-"` // seconds between token requests
	ExpiresIn  int    `json:"expiresIn"`
}

// Token is what is kept (encrypted) to work with the Disk; Refresh renews it before it expires.
type Token struct {
	Access  string    `json:"access"`
	Refresh string    `json:"refresh"`
	Expires time.Time `json:"expires"`
}

func (a App) base() string {
	if a.Base != "" {
		return a.Base
	}
	return OAuth
}

func (a App) client() *http.Client {
	if a.HTTP != nil {
		return a.HTTP
	}
	return &http.Client{Timeout: 30 * time.Second}
}

func (a App) post(ctx context.Context, endpoint string, form url.Values, out any) (int, error) {
	req, err := http.NewRequestWithContext(ctx, "POST", a.base()+endpoint, strings.NewReader(form.Encode()))
	if err != nil {
		return 0, err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	resp, err := a.client().Do(req)
	if err != nil {
		return 0, err
	}
	defer resp.Body.Close()
	b, _ := io.ReadAll(io.LimitReader(resp.Body, 64<<10))
	if resp.StatusCode/100 != 2 {
		var e struct {
			Error       string `json:"error"`
			Description string `json:"error_description"`
		}
		_ = json.Unmarshal(b, &e)
		if e.Error == "" {
			e.Error = resp.Status
		}
		return resp.StatusCode, &OAuthError{Code: e.Error, Description: e.Description}
	}
	return resp.StatusCode, json.Unmarshal(b, out)
}

type OAuthError struct{ Code, Description string }

func (e *OAuthError) Error() string {
	if e.Description != "" {
		return e.Code + ": " + e.Description
	}
	return e.Code
}

// ErrDenied: the user declined on Yandex's page. ErrExpired: the code wasn't typed in time.
var (
	ErrDenied  = errors.New("access denied on the Yandex page")
	ErrExpired = errors.New("the code expired")
)

// Start asks Yandex for a code; scope "" means everything the app is registered for.
func (a App) Start(ctx context.Context, scope, deviceName string) (Code, error) {
	var r struct {
		DeviceCode      string `json:"device_code"`
		UserCode        string `json:"user_code"`
		VerificationURL string `json:"verification_url"`
		Interval        int    `json:"interval"`
		ExpiresIn       int    `json:"expires_in"`
	}
	form := url.Values{"client_id": {a.ClientID}, "device_name": {deviceName}}
	if scope != "" {
		form.Set("scope", scope)
	}
	if _, err := a.post(ctx, "/device/code", form, &r); err != nil {
		return Code{}, err
	}
	if r.Interval < 1 {
		r.Interval = 5
	}
	return Code{DeviceCode: r.DeviceCode, UserCode: r.UserCode, URL: r.VerificationURL, Interval: r.Interval, ExpiresIn: r.ExpiresIn}, nil
}

type tokenResponse struct {
	AccessToken  string `json:"access_token"`
	RefreshToken string `json:"refresh_token"`
	ExpiresIn    int64  `json:"expires_in"`
}

func (t tokenResponse) token(now time.Time) Token {
	return Token{Access: t.AccessToken, Refresh: t.RefreshToken, Expires: now.Add(time.Duration(t.ExpiresIn) * time.Second)}
}

// Wait asks for the token every few seconds until the user has typed the code (or ctx ends).
func (a App) Wait(ctx context.Context, code Code) (Token, error) {
	deadline := time.Now().Add(time.Duration(code.ExpiresIn) * time.Second)
	for {
		var r tokenResponse
		_, err := a.post(ctx, "/token", url.Values{"grant_type": {"device_code"}, "code": {code.DeviceCode},
			"client_id": {a.ClientID}, "client_secret": {a.ClientSecret}}, &r)
		if err == nil {
			return r.token(time.Now()), nil
		}
		var oe *OAuthError
		if !errors.As(err, &oe) {
			return Token{}, err
		}
		switch oe.Code {
		case "authorization_pending", "slow_down":
		case "access_denied":
			return Token{}, ErrDenied
		case "expired_token":
			return Token{}, ErrExpired
		default:
			return Token{}, err
		}
		if code.ExpiresIn > 0 && time.Now().After(deadline) {
			return Token{}, ErrExpired
		}
		select {
		case <-ctx.Done():
			return Token{}, ctx.Err()
		case <-time.After(time.Duration(code.Interval) * time.Second):
		}
	}
}

// Renew gets a fresh token with the refresh token (Yandex tokens live about a year).
func (a App) Renew(ctx context.Context, t Token) (Token, error) {
	var r tokenResponse
	if _, err := a.post(ctx, "/token", url.Values{"grant_type": {"refresh_token"}, "refresh_token": {t.Refresh},
		"client_id": {a.ClientID}, "client_secret": {a.ClientSecret}}, &r); err != nil {
		return Token{}, err
	}
	n := r.token(time.Now())
	if n.Refresh == "" {
		n.Refresh = t.Refresh
	}
	return n, nil
}
