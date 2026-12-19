# Third-party components

Melobox itself is licensed under the [GNU GPL v3.0 only](LICENSE). It includes or links to:

| Component | Where | License |
|---|---|---|
| [libopus](https://opus-codec.org) | built from source, `core/transcode/src/main/cpp/opus` (submodule) | BSD 3-Clause |
| Apple ALAC decoder (ported to Kotlin) | `core/player/src/main/kotlin/app/melobox/player/alac` | Apache 2.0 |
| AndroidX: Media3, Compose, Material 3, Room, WorkManager, DataStore, CameraX, Core, Activity, DocumentFile | Gradle dependencies | Apache 2.0 |
| [Kotlin coroutines](https://github.com/Kotlin/kotlinx.coroutines) | Gradle dependency | Apache 2.0 |
| [OkHttp](https://square.github.io/okhttp/) | Gradle dependency | Apache 2.0 |
| [ZXing](https://github.com/zxing/zxing) (QR scanner) | Gradle dependency | Apache 2.0 |
| [Haze](https://github.com/chrisbanes/haze) (glass panels) | Gradle dependency | Apache 2.0 |
| [Reorderable](https://github.com/Calvin-LL/Reorderable) (playlist drag and drop) | Gradle dependency | Apache 2.0 |
| [Material Icons](https://fonts.google.com/icons) | `app/src/main/res/drawable` | Apache 2.0 |
| [Manrope](https://github.com/sharanda/manrope) | `app/src/main/res/font`, `site/assets/fonts` | SIL OFL 1.1 ([text](site/assets/fonts/OFL.txt)) |
| [Onest](https://github.com/simpals/onest), [JetBrains Mono](https://github.com/JetBrains/JetBrainsMono) | `site/assets/fonts` (Windows program) | SIL OFL 1.1 ([text](site/assets/fonts/OFL.txt)) |
| [Wails](https://wails.io) | Windows program (`desktop/`) | MIT |
| [go-qrcode](https://github.com/skip2/go-qrcode) | Windows program (`desktop/`) | MIT |
| [goja](https://github.com/dop251/goja) with [regexp2](https://github.com/dlclark/regexp2), [sourcemap](https://github.com/go-sourcemap/sourcemap), [pprof/profile](https://github.com/google/pprof) | Windows program: the plugins' JavaScript sandbox | MIT; regexp2 MIT; sourcemap BSD-2-Clause; pprof Apache 2.0 |

Test-only dependencies (JUnit, Robolectric, AndroidX Test) are not part of the app.
