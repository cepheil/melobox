# Melobox for Windows

Home program for Melobox: shows the whole collection (music folder + every connected storage),
uploads music to the storage the owner picks and makes the read-only QR of the whole collection
for the phone. Go + [Wails](https://wails.io) v2; the window is HTML/CSS
in WebView2 (built into Windows 10/11). One `melobox.exe`, no installer needed.

- `internal/yadisk` — Yandex Disk as a storage: REST API, sign-in with a code typed
  on oauth.yandex.ru/device. The app's OAuth ID and secret come from
  `-ldflags "-X melobox.app/desktop/internal/yadisk.clientID=… -X …clientSecret=…"` or from the
  `MELOBOX_YANDEX_ID` / `MELOBOX_YANDEX_SECRET` environment variables; without them the window offers
  only S3-compatible storages.
- `internal/gdrive` — Google Drive with the `drive.file` scope: the program sees only its own
  “Melobox” folder. Sign-in in the browser, back to `http://127.0.0.1:<port>` with PKCE. ID and secret:
  `-ldflags "-X melobox.app/desktop/internal/gdrive.clientID=… -X …clientSecret=…"` or
  `MELOBOX_GOOGLE_ID` / `MELOBOX_GOOGLE_SECRET`.
- `internal/onedrive` — OneDrive through Microsoft Graph, the whole drive (`Files.ReadWrite`), files
  addressed by path. Public client, no secret: `-ldflags "-X melobox.app/desktop/internal/onedrive.clientID=…"`
  or `MELOBOX_MICROSOFT_ID`.
- `internal/oauth` — the browser sign-in Google and Microsoft share (PKCE, back to a local address).
- `internal/s3` — list / get / put / delete / multipart against any S3-compatible storage (R2, B2,
  Yandex Object Storage…), AWS Signature V4 by hand (checked against the AWS examples, like `core/cloud`
  SigV4Test on the phone side). The signing region comes from the address (`endpoints.go`, same answers
  as `core/cloud` S3Endpoints: `../testdata/s3-endpoints.json`).
- `internal/library` — a dropped folder compared with the chosen storage: new, changed (same key, other
  size), already there. Audio the phone reads plus folder covers (cover.jpg, folder.jpg…); the key
  is the folder's name + the path inside it.
- `internal/upload` — 4 files at a time, retries, files from 64 MB in 16 MB parts; the parts
  done are journaled in `%APPDATA%\Melobox\upload.json`, so an upload continues after a pause,
  a lost connection or a restart. Stop aborts the unfinished parts.
- `internal/tags` — title, artist, album, track, duration from FLAC, MP3, M4A, Ogg, Opus, WAV. The
  same parsers as `core/cloud` …/tags on the phone, but cover art is never read: a file in the
  cloud costs a few small ranged requests.
- `internal/collection` — the collection: every audio file of the music folder and of every storage in
  one list, one state per track (both / cloud only / PC only). Same path = same file; otherwise the
  same artist + album + title (and length) pairs a PC file with a cloud one. Tags already read are
  kept in `%APPDATA%\Melobox\tags-cache.json`.
- `internal/playlists` — playlists added on top of the collection: Spotify's "Account data" export
  (the zip as it arrives; only Playlist*.json and YourLibrary.json are opened), matching every song
  with a file (same artist + title; "Remastered", "feat." and the like dropped as a looser match),
  and `Melobox/collection.json` in the main storage, which the phone reads. Its format is fixed by
  `../testdata/collection-v1.json`.
- `internal/settings`, `internal/secret` — the storages of the collection (`storages.json`: its code,
  name, main storage; per storage its code, kind, place, limit), keys that can write remembered only
  on request, secrets encrypted with Windows DPAPI under `%APPDATA%\Melobox`. A `cloud.json` from
  before several storages becomes the first, main storage. The music folder is in `prefs.json`.
- `internal/invite` — the QR strings. A single storage must match `core/cloud` `R2Invite` /
  `DriveLink` byte for byte (`../testdata/invite-vectors.json`, `drive-invites.json`); the
  collection QR (a header line + a line per storage with its code) matches `CollectionInvite`
  (`../testdata/collection-invites.json`).
- `frontend/` — the window (Vite, no framework). Fonts and logo are taken from `../site/assets`.
- `build/appicon.png` — rendered from `site/assets/logo.svg`; `icon.ico` is generated from it on build.

```bash
go test ./internal/...         # unit tests (the main package embeds frontend/dist, built by wails)
wails dev                      # live window with hot reload
wails build -clean -trimpath   # build/bin/melobox.exe
```

Requires Go (see `go.mod`), Node.js and the Wails CLI:
`go install github.com/wailsapp/wails/v2/cmd/wails@v2.17.1`.

## Sign-in registrations and releases

Yandex Disk, Google Drive and OneDrive need Melobox registered with each provider. These are the
app's identity, not anyone's account data; they are not kept in the source.

- **Yandex**: oauth.yandex.ru → new app, "Для доступа к API или отладки"; permissions
  `cloud_api:disk.read`, `cloud_api:disk.write`. Gives an ID and a secret.
- **Google**: Google Cloud project → enable Google Drive API → OAuth consent screen (External,
  scope `drive.file`; drive.file is not a restricted scope, so the app can be put "In production"
  without a security review) → OAuth client of type "Desktop app". Gives an ID and a secret.
- **Microsoft**: Entra → App registrations, any organizational directory and personal accounts,
  platform "Mobile and desktop applications" with redirect `http://localhost`, Graph delegated
  permissions `Files.ReadWrite`, `Files.Read` (the phone's token) and `offline_access`. A public
  client: only an ID. Not registered yet: without the ID the program doesn't offer OneDrive.

Local runs take them from `MELOBOX_YANDEX_ID`/`_SECRET`, `MELOBOX_GOOGLE_ID`/`_SECRET`,
`MELOBOX_MICROSOFT_ID`. CI takes the repository secrets of the same names and builds them in with
`-ldflags`; without them the program offers only S3-compatible storages.

A tag `desktop-vX.Y.Z` (equal to `productVersion` in `wails.json`) publishes
`melobox-windows-X.Y.Z.exe` and its SHA-256 as a GitHub pre-release. The guide for testers is
[STORAGES.md](STORAGES.md) ([по-русски](STORAGES.ru.md)); the site has the same at /storages.
