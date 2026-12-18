package main

import (
	"context"
	"encoding/json"
	"errors"
	"strings"
	"time"

	"github.com/wailsapp/wails/v2/pkg/runtime"

	"melobox.app/desktop/internal/gdrive"
	"melobox.app/desktop/internal/invite"
	"melobox.app/desktop/internal/oauth"
	"melobox.app/desktop/internal/onedrive"
	"melobox.app/desktop/internal/s3"
	"melobox.app/desktop/internal/settings"
	"melobox.app/desktop/internal/yadisk"
)

// ---------- The phone's QR: the whole collection, read-only ----------
//
// One QR holds read-only access to every storage of the collection. The program keeps none of
// it: the read-only keys live only in the QR and on the phone. Yandex and Microsoft give a
// separate token that can only read (the owner confirms on their page). Google's drive.file
// can't be narrowed, so the phone gets the program's own Google sign-in (it has no code that
// writes). OneDrive's token is too long to share a QR with the rest: it gets a QR of its own
// with the same collection code, and the phone joins it to the collection.

// ReadKey is a bucket's read-only key, typed in the window for the QR.
type ReadKey struct {
	ID        string `json:"id"`
	AccessKey string `json:"accessKey"`
	SecretKey string `json:"secretKey"`
}

// storage returns a copy of the storage with the code id.
func (a *App) storage(id string) (settings.Storage, error) {
	a.mu.Lock()
	defer a.mu.Unlock()
	st := a.cols.Find(id)
	if st == nil {
		return settings.Storage{}, errors.New("no such storage")
	}
	return *st, nil
}

// header is the collection part of the QR; the name is kept as the collection's name.
func (a *App) header(name string) (invite.Collection, error) {
	name = strings.TrimSpace(name)
	a.mu.Lock()
	changed := name != a.cols.Name
	a.cols.Name = name
	c := invite.Collection{ID: a.cols.CollectionID, Name: name}
	if m := a.cols.MainStorage(); m != nil {
		c.Main = m.ID
	}
	a.mu.Unlock()
	if changed {
		if err := a.save(); err != nil {
			return c, err
		}
	}
	return c, nil
}

// PhoneQR makes the collection's QR: a line per storage except OneDrive. keys are the read-only
// keys of the buckets; a Yandex Disk must have been confirmed (StartYandexPhone) first.
func (a *App) PhoneQR(name string, keys []ReadKey) (Invite, error) {
	c, err := a.header(name)
	if err != nil {
		return Invite{}, err
	}
	byID := map[string]ReadKey{}
	for _, k := range keys {
		byID[k.ID] = k
	}
	keep := map[string]string{} // storage → the read-only key to remember
	for _, st := range a.ordered() {
		var line string
		switch st.Kind {
		case "":
			k := byID[st.ID]
			if strings.TrimSpace(k.AccessKey) == "" && strings.TrimSpace(k.SecretKey) == "" && st.Phone != "" {
				_ = json.Unmarshal([]byte(st.Phone), &k) // nothing typed: the key remembered last time
			}
			cfg := invite.Config{Endpoint: st.Endpoint, Bucket: st.Bucket, AccessKey: strings.TrimSpace(k.AccessKey), SecretKey: strings.TrimSpace(k.SecretKey)}
			if err := cfg.Validate(); err != nil {
				return Invite{}, errors.New(st.Name + ": " + err.Error())
			}
			if err := a.checkReadKey(cfg); err != nil {
				return Invite{}, errors.New(st.Name + ": " + err.Error())
			}
			line = cfg.Encode()
			b, _ := json.Marshal(ReadKey{AccessKey: cfg.AccessKey, SecretKey: cfg.SecretKey})
			keep[st.ID] = string(b)
		case settings.YandexDisk:
			t, ok := a.phoneYandex(st)
			if !ok {
				return Invite{}, errors.New("yandex:" + st.ID)
			}
			line = invite.Drive{Kind: "yadisk", Token: t.Access, Expires: t.Expires.Unix(), Account: st.Bucket}.Encode()
		case settings.GoogleDrive:
			var t oauth.Token
			if err := json.Unmarshal([]byte(st.SecretKey), &t); err != nil || t.Refresh == "" {
				return Invite{}, errors.New("the Google sign-in is damaged: sign in again")
			}
			app := gdrive.Melobox
			line = invite.Drive{Kind: "gdrive", Refresh: t.Refresh, ClientID: app.ClientID, ClientSecret: app.ClientSecret, Account: st.Bucket}.Encode()
		default: // OneDrive: a QR of its own
			continue
		}
		c.Storages = append(c.Storages, invite.StorageLine{ID: st.ID, Text: line})
	}
	if len(c.Storages) == 0 {
		return Invite{}, errors.New("no storages")
	}
	if err := a.keepPhone(keep); err != nil {
		return Invite{}, err
	}
	return qrInvite(c.Encode())
}

// checkReadKey makes sure a bucket's read-only key is accepted: asking for a file that isn't
// there answers "not found" to a good key and "access denied" to a wrong one.
func (a *App) checkReadKey(cfg invite.Config) error {
	ctx, cancel := context.WithTimeout(a.ctx, 30*time.Second)
	defer cancel()
	_, err := s3.New(cfg.Endpoint, cfg.Bucket, cfg.AccessKey, cfg.SecretKey).GetRange(ctx, ".melobox-read-check", 0, 0)
	if err == nil || s3.IsNotFound(err) {
		return nil
	}
	var e *s3.Error
	if errors.As(err, &e) && e.Status == 416 {
		return nil
	}
	return err
}

// PhoneQRMicrosoft opens Microsoft's page for a reading-only sign-in and makes the OneDrive QR
// of the collection.
func (a *App) PhoneQRMicrosoft(id, name string) (Invite, error) {
	st, err := a.storage(id)
	if err != nil || st.Kind != settings.OneDrive {
		return Invite{}, errors.New("not connected")
	}
	c, err := a.header(name)
	if err != nil {
		return Invite{}, err
	}
	ctx, cancel := context.WithTimeout(a.ctx, 10*time.Minute)
	a.mu.Lock()
	a.gcancel = cancel
	a.mu.Unlock()
	defer cancel()
	t, err := onedrive.Melobox.SignInRead(ctx, func(u string) { runtime.BrowserOpenURL(a.ctx, u) })
	if err != nil {
		return Invite{}, signInError(err)
	}
	line := invite.Drive{Kind: "onedrive", Refresh: t.Refresh, ClientID: onedrive.Melobox.ClientID, Account: st.Bucket}.Encode()
	c.Storages = []invite.StorageLine{{ID: st.ID, Text: line}}
	return qrInvite(c.Encode())
}

// keepPhone remembers the phone's read-only access of storages (by id), so the next QR doesn't
// ask for it again. It is saved like the storages' own keys (encrypted; only remembered storages).
func (a *App) keepPhone(phone map[string]string) error {
	if len(phone) == 0 {
		return nil
	}
	a.mu.Lock()
	changed := false
	for i := range a.cols.List {
		if v, ok := phone[a.cols.List[i].ID]; ok && a.cols.List[i].Phone != v {
			a.cols.List[i].Phone, changed = v, true
		}
	}
	a.mu.Unlock()
	if !changed {
		return nil
	}
	return a.save()
}

// phoneYandex is the Disk's read-only token for the phone: confirmed in this run or remembered,
// while it has more than a week left.
func (a *App) phoneYandex(st settings.Storage) (yadisk.Token, bool) {
	a.mu.Lock()
	t, ok := a.phoneYd[st.ID]
	a.mu.Unlock()
	if ok {
		return t, true
	}
	if st.Phone == "" || json.Unmarshal([]byte(st.Phone), &t) != nil || t.Access == "" {
		return t, false
	}
	return t, time.Until(t.Expires) > 7*24*time.Hour
}

// StartYandexPhone asks Yandex for a code for a reading-only token of the Disk id;
// WaitYandexPhone keeps the token for the QR (and remembers it with the storage).
func (a *App) StartYandexPhone(id string) (yadisk.Code, error) {
	if st, err := a.storage(id); err != nil || st.Kind != settings.YandexDisk {
		return yadisk.Code{}, errors.New("not connected")
	}
	return a.startYandex(yadisk.ScopeRead, "Melobox (phone)")
}

func (a *App) WaitYandexPhone(id string) error {
	a.mu.Lock()
	code := a.ycode
	ctx, cancel := context.WithCancel(a.ctx)
	a.ycancel = cancel
	a.mu.Unlock()
	defer cancel()
	if code == nil {
		return errors.New("no code")
	}
	t, err := yadisk.Melobox.Wait(ctx, *code)
	a.mu.Lock()
	a.ycode = nil
	if err == nil {
		a.phoneYd[id] = t
	}
	a.mu.Unlock()
	if err != nil {
		return err
	}
	b, _ := json.Marshal(t)
	return a.keepPhone(map[string]string{id: string(b)})
}

// YandexPhoneReady tells which Yandex Disks already have a read-only token for the QR.
func (a *App) YandexPhoneReady() []string {
	out := []string{}
	for _, st := range a.ordered() {
		if st.Kind == settings.YandexDisk {
			if _, ok := a.phoneYandex(st); ok {
				out = append(out, st.ID)
			}
		}
	}
	return out
}

func signInError(err error) error {
	switch {
	case errors.Is(err, context.DeadlineExceeded):
		return errors.New("expired")
	case errors.Is(err, oauth.ErrDenied):
		return errors.New("denied")
	}
	return err
}
