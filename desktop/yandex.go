package main

import (
	"context"
	"encoding/json"
	"errors"
	"time"

	"melobox.app/desktop/internal/s3"
	"melobox.app/desktop/internal/settings"
	"melobox.app/desktop/internal/yadisk"
)

// ---------- Yandex Disk sign-in (a code typed on Yandex's page) ----------

// YandexAvailable: Melobox is registered in Yandex OAuth (see internal/yadisk/registration.go).
func (a *App) YandexAvailable() bool { return yadisk.Registered() }

// StartYandex asks Yandex for a code; the window shows it and the page to type it in.
func (a *App) StartYandex() (yadisk.Code, error) {
	return a.startYandex(yadisk.ScopeRead+" "+yadisk.ScopeWrite, "Melobox")
}

// startYandex asks for a code for scope.
func (a *App) startYandex(scope, device string) (yadisk.Code, error) {
	ctx, cancel := context.WithTimeout(a.ctx, 30*time.Second)
	defer cancel()
	code, err := yadisk.Melobox.Start(ctx, scope, device)
	if err != nil {
		return yadisk.Code{}, err
	}
	a.mu.Lock()
	a.ycode = &code
	a.mu.Unlock()
	// The window shows the code and the page to copy or open: the user picks the browser.
	return code, nil
}

// WaitYandex waits until the code is typed, then adds the Disk to the storages (and remembers it
// if asked).
func (a *App) WaitYandex(remember bool) (StorageView, error) {
	a.mu.Lock()
	code := a.ycode
	ctx, cancel := context.WithCancel(a.ctx)
	a.ycancel = cancel
	a.mu.Unlock()
	defer cancel()
	if code == nil {
		return StorageView{}, errors.New("no code")
	}
	tok, err := yadisk.Melobox.Wait(ctx, *code)
	a.mu.Lock()
	a.ycode = nil
	a.mu.Unlock()
	if err != nil {
		return StorageView{}, err
	}
	disk := yadisk.New(tok.Access)
	info, err := disk.Info(ctx)
	if s3.IsAccessDenied(err) {
		// Signed in, but the Disk refuses: a "lite" account (made on another mail, no Yandex
		// login or phone) has no Disk until the account is completed.
		return StorageView{}, errors.New("nodisk")
	}
	if err != nil {
		return StorageView{}, err
	}
	secret, _ := json.Marshal(tok)
	return a.addStorage(settings.Storage{Cloud: settings.Cloud{Kind: settings.YandexDisk, Bucket: info.Login, SecretKey: string(secret)}, Saved: remember})
}

// CancelYandex stops waiting for the code.
func (a *App) CancelYandex() {
	a.mu.Lock()
	if a.ycancel != nil {
		a.ycancel()
	}
	a.ycode = nil
	a.mu.Unlock()
}

// renewYandex refreshes tokens that expire within a month (Yandex tokens live about a year).
func (a *App) renewYandex() {
	if !yadisk.Registered() {
		return
	}
	for _, st := range a.ordered() {
		if st.Kind != settings.YandexDisk {
			continue
		}
		var t yadisk.Token
		if json.Unmarshal([]byte(st.SecretKey), &t) != nil || t.Refresh == "" || time.Until(t.Expires) > 30*24*time.Hour {
			continue
		}
		ctx, cancel := context.WithTimeout(a.ctx, 30*time.Second)
		n, err := yadisk.Melobox.Renew(ctx, t)
		cancel()
		if err != nil {
			continue // the old token still works until it expires; next start tries again
		}
		b, _ := json.Marshal(n)
		a.mu.Lock()
		if x := a.cols.Find(st.ID); x != nil {
			x.SecretKey = string(b)
			delete(a.clients, st.ID)
		}
		a.mu.Unlock()
		_ = a.save()
	}
}
