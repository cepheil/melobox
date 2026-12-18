package main

import (
	"context"
	"encoding/json"
	"time"

	"github.com/wailsapp/wails/v2/pkg/runtime"

	"melobox.app/desktop/internal/gdrive"
	"melobox.app/desktop/internal/oauth"
	"melobox.app/desktop/internal/onedrive"
	"melobox.app/desktop/internal/settings"
)

// ---------- Google Drive and OneDrive sign-in (the provider's page in the browser) ----------

// GoogleAvailable / MicrosoftAvailable: Melobox is registered there (see the packages' oauth.go).
func (a *App) GoogleAvailable() bool    { return gdrive.Registered() }
func (a *App) MicrosoftAvailable() bool { return onedrive.Registered() }

func (a *App) SignInGoogle(remember bool) (StorageView, error) {
	return a.signIn(remember, settings.GoogleDrive, gdrive.Melobox.SignIn, func(ctx context.Context, t oauth.Token) (string, error) {
		i, err := gdrive.New(gdrive.Melobox, t).Info(ctx)
		return i.Email, err
	})
}

func (a *App) SignInMicrosoft(remember bool) (StorageView, error) {
	return a.signIn(remember, settings.OneDrive, onedrive.Melobox.SignIn, func(ctx context.Context, t oauth.Token) (string, error) {
		i, err := onedrive.New(onedrive.Melobox, t).Info(ctx)
		return i.Name, err
	})
}

// signIn opens the page, waits (up to 10 minutes) for the user to allow access, asks whose
// account it is and connects to it.
func (a *App) signIn(remember bool, kind string,
	open func(context.Context, func(string)) (oauth.Token, error),
	whose func(context.Context, oauth.Token) (string, error)) (StorageView, error) {
	ctx, cancel := context.WithTimeout(a.ctx, 10*time.Minute)
	a.mu.Lock()
	a.gcancel = cancel
	a.mu.Unlock()
	defer cancel()
	// The window shows the address to copy or open: the user picks the browser (and the account).
	tok, err := open(ctx, func(u string) { runtime.EventsEmit(a.ctx, "signin-url", u) })
	if err != nil {
		return StorageView{}, signInError(err)
	}
	name, err := whose(ctx, tok)
	if err != nil {
		return StorageView{}, err
	}
	secret, _ := json.Marshal(tok)
	return a.addStorage(settings.Storage{Cloud: settings.Cloud{Kind: kind, Bucket: name, SecretKey: string(secret)}, Saved: remember})
}

// CancelSignIn stops waiting for the browser.
func (a *App) CancelSignIn() {
	a.mu.Lock()
	if a.gcancel != nil {
		a.gcancel()
	}
	a.mu.Unlock()
}
