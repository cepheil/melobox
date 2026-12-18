<p align="center">
  <img src="site/assets/logo.svg" width="96" alt="">
</p>

<h1 align="center">Melobox</h1>

<p align="center">
  <b>Your whole lossless collection, in your pocket.</b><br>
  An Android player for the music you own: local files and your own Cloudflare R2 bucket — no subscription, no accounts, no trackers.
</p>

<p align="center">
  <a href="https://github.com/cepheil/melobox/actions/workflows/ci.yml"><img src="https://github.com/cepheil/melobox/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="https://github.com/cepheil/melobox/releases/latest"><img src="https://img.shields.io/github/v/release/cepheil/melobox?label=release" alt="Latest release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--only-blue" alt="GPL-3.0-only"></a>
  <a href="https://melobox.app"><img src="https://img.shields.io/badge/site-melobox.app-7D8BFF" alt="melobox.app"></a>
</p>

<p align="center"><a href="README.ru.md">Русский</a></p>

<p align="center">
  <img src="site/assets/shots/player-en-dark.webp" width="200" alt="Player">
  <img src="site/assets/shots/library-en-dark.webp" width="200" alt="Library">
  <img src="site/assets/shots/album-en-dark.webp" width="200" alt="Album">
  <img src="site/assets/shots/eq-en-dark.webp" width="200" alt="Equalizer">
</p>

## What it does

- **Your cloud, your files.** FLAC and ALAC live in your own [Cloudflare R2](https://developers.cloudflare.com/r2/) bucket (10 GB free, then $0.0185 per GB a month, downloads free). Stream them, or download to the phone.
- **Small on the phone.** Downloads are converted to Opus 160 on the device as they arrive — about seven times smaller than FLAC — or kept as the original.
- **Read-only key.** The phone only ever gets a read-only key: it can't delete anything in your bucket. Keys are encrypted on the device. Connect by scanning a QR code from [melobox.app/connect](https://melobox.app/connect), a page that works entirely in your browser.
- **Plays what you have.** FLAC, ALAC (decoded bit-exact even where Android can't), MP3, AAC, Ogg Vorbis, Opus, WAV — and the music already on the phone, in the same library.
- **Sounds right.** EBU R128 loudness per track and album, a 10-band equalizer with presets.
- **Offline.** Downloads and recently played tracks play without a network; keep them on an SD card or in a folder other players see.
- **Radio and free music.** Internet radio from [Radio Browser](https://www.radio-browser.info/). Freely licensed music from [Jamendo](https://www.jamendo.com/) and [Internet Archive](https://archive.org/) — listen, or download to the library in the original format, with the author and license at hand.
- **Something to look at.** Seven visualizations for the player, from an oscilloscope to ferrofluid and ink logograms; the sound comes from the player itself, no microphone permission.

## Download

APKs are on the [Releases](https://github.com/cepheil/melobox/releases) page. F-Droid is planned.

The program for Windows (`melobox-windows-<version>.exe`, a beta for now) is on the same page, marked *Pre-release*. How to connect each storage (R2, Backblaze B2, Yandex Object Storage, Yandex Disk, Google Drive) and the phone: [desktop/STORAGES.md](desktop/STORAGES.md) or [melobox.app/storages](https://melobox.app/storages).

Releases are built by CI from the tagged source in this repository and signed with the project key. Check an APK before installing:

```
apksigner verify --print-certs melobox-full-X.Y.Z.apk
```

The signer certificate SHA-256 must be
`d9badeeab8a21ac2a98bee63515b413d3c10230412c453831f5b87efb7020870`.

## Build from source

```
git clone --recurse-submodules https://github.com/cepheil/melobox.git
cd melobox
./gradlew assembleFullDebug
```

You need JDK 21 and the Android SDK with NDK 30.0.16248370 and CMake 4.1.2: libopus is built from source (the `core/transcode/src/main/cpp/opus` submodule). Tests: `./gradlew test`.

There are two flavors: **full** (this repository's releases, F-Droid) and **play** (Google Play). The full build has no proprietary dependencies at all; code that only Google Play needs goes in through `playImplementation`.

The Windows companion program lives in [`desktop/`](desktop/README.md) (Go + Wails).

## Privacy

Melobox has no servers, accounts or analytics. It connects to the bucket you configure and, only when you use them, to the radio and music catalogs; the GitHub build also checks GitHub for updates once a day (can be turned off). Details: [melobox.app/privacy](https://melobox.app/privacy).

## Feedback

Bugs and ideas: [issues](https://github.com/cepheil/melobox/issues). Questions: support@melobox.app. Code contributions aren't accepted — see [CONTRIBUTING.md](CONTRIBUTING.md).

## Support

Melobox is made by one person. If it's useful to you:

<a href="https://ko-fi.com/C3L42BKZDR"><img src="https://ko-fi.com/img/githubbutton_sm.svg" alt="Support on Ko-fi"></a>

Crypto addresses and other ways to help: [melobox.app/support](https://melobox.app/support). A ⭐ on this repository helps too.

## License

[GNU GPL v3.0 only](LICENSE) (SPDX: `GPL-3.0-only`). Third-party components and their licenses: [THIRD_PARTY.md](THIRD_PARTY.md).
