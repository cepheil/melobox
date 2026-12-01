# Melobox for Windows

Home program for Melobox: uploads the collection to the owner's Cloudflare R2 bucket and makes
the read-only connection QR for the phone. Go + [Wails](https://wails.io) v2; the window is HTML/CSS
in WebView2 (built into Windows 10/11). One `melobox.exe`, no installer needed.

- `internal/invite` — the QR string. Must match `core/cloud` `R2Invite` byte for byte: both sides
  are tested against `../testdata/invite-vectors.json`.
- `frontend/` — the window (Vite, no framework). Fonts and logo are taken from `../site/assets`.
- `build/appicon.png` — rendered from `site/assets/logo.svg`; `icon.ico` is generated from it on build.

```bash
go test ./internal/...         # unit tests (the main package embeds frontend/dist, built by wails)
wails dev                      # live window with hot reload
wails build -clean -trimpath   # build/bin/melobox.exe
```

Requires Go (see `go.mod`), Node.js and the Wails CLI:
`go install github.com/wailsapp/wails/v2/cmd/wails@v2.17.1`.
