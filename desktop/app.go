package main

import (
	"context"
	"encoding/base64"

	qrcode "github.com/skip2/go-qrcode"

	"melobox.app/desktop/internal/invite"
)

// App holds the methods the window calls (bound by Wails, see frontend/wailsjs).
type App struct {
	ctx context.Context
}

func NewApp() *App { return &App{} }

func (a *App) startup(ctx context.Context) { a.ctx = ctx }

// Invite is what the window shows: the string itself and the QR as a data: URL.
type Invite struct {
	Text string `json:"text"`
	QR   string `json:"qr"`
}

// MakeInvite builds the phone's connection QR from a read-only key. Nothing is written to disk:
// the keys live only in this call and in the window until it is closed.
func (a *App) MakeInvite(address, bucket, accessKey, secretKey, name string) (Invite, error) {
	endpoint, fromURL, err := invite.ParseEndpoint(address)
	if err != nil {
		return Invite{}, err
	}
	if bucket == "" {
		bucket = fromURL
	}
	c := invite.Config{Endpoint: endpoint, Bucket: bucket, AccessKey: accessKey, SecretKey: secretKey, Name: name}
	if err := c.Validate(); err != nil {
		return Invite{}, err
	}
	text := c.Encode()
	png, err := qrcode.Encode(text, qrcode.Medium, 640)
	if err != nil {
		return Invite{}, err
	}
	return Invite{Text: text, QR: "data:image/png;base64," + base64.StdEncoding.EncodeToString(png)}, nil
}
