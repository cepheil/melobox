<p align="center">
  <img src="site/assets/logo.svg" width="96" alt="">
</p>

<h1 align="center">Melobox</h1>

<p align="center">
  <b>Вся коллекция без потерь — в кармане.</b><br>
  Плеер для Android для вашей собственной музыки: файлы на телефоне и ваше облако Cloudflare R2 — без подписки, аккаунтов и трекеров.
</p>

<p align="center">
  <a href="https://github.com/cepheil/melobox/actions/workflows/ci.yml"><img src="https://github.com/cepheil/melobox/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="https://github.com/cepheil/melobox/releases/latest"><img src="https://img.shields.io/github/v/release/cepheil/melobox?label=release" alt="Последний выпуск"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--only-blue" alt="GPL-3.0-only"></a>
  <a href="https://melobox.app/ru/"><img src="https://img.shields.io/badge/site-melobox.app-7D8BFF" alt="melobox.app"></a>
</p>

<p align="center"><a href="README.md">English</a></p>

<p align="center">
  <img src="site/assets/shots/player-ru-dark.webp" width="200" alt="Плеер">
  <img src="site/assets/shots/library-ru-dark.webp" width="200" alt="Библиотека">
  <img src="site/assets/shots/album-ru-dark.webp" width="200" alt="Альбом">
  <img src="site/assets/shots/eq-ru-dark.webp" width="200" alt="Эквалайзер">
</p>

## Что умеет

- **Ваше облако, ваши файлы.** FLAC и ALAC лежат в вашем бакете [Cloudflare R2](https://developers.cloudflare.com/r2/) (10 ГБ бесплатно, дальше $0,0185 за ГБ в месяц, скачивание бесплатно). Слушайте потоком или скачивайте на телефон.
- **Мало места на телефоне.** При скачивании треки пережимаются в Opus 160 прямо на устройстве — примерно в семь раз меньше FLAC. Можно оставить и оригинал.
- **Ключ только на чтение.** Телефон получает ключ только на чтение: он ничего не удалит в бакете. Ключи зашифрованы на устройстве. Подключение — QR-кодом со страницы [melobox.app/connect](https://melobox.app/connect), которая работает целиком в браузере.
- **Играет то, что у вас есть.** FLAC, ALAC (декодируется бит-в-бит, даже где Android не умеет), MP3, AAC, Ogg Vorbis, Opus, WAV — и музыка, которая уже на телефоне, в той же библиотеке.
- **Хороший звук.** Громкость по EBU R128 для трека и альбома, эквалайзер на 10 полос с пресетами.
- **Без сети.** Скачанное и уже прослушанное играет офлайн; храните на карте памяти или в своей папке, видной другим плеерам.
- **Радио и свободная музыка.** Интернет-радио из [Radio Browser](https://www.radio-browser.info/). Музыка со свободными лицензиями из [Jamendo](https://www.jamendo.com/) и [Internet Archive](https://archive.org/) — слушайте или скачивайте в библиотеку в исходном формате, автор и лицензия всегда под рукой.
- **Есть на что посмотреть.** Семь визуализаций в плеере — от осциллографа до феррожидкости и чернильных логограмм; звук берётся из самого плеера, без разрешения на микрофон.

## Скачать

APK — на странице [Releases](https://github.com/cepheil/melobox/releases). F-Droid — в планах.

Программа для Windows (`melobox-windows-<версия>.exe`, пока бета) — там же, с пометкой *Pre-release*. Как подключить каждое хранилище (R2, Backblaze B2, Yandex Object Storage, Яндекс Диск, Google Диск) и телефон: [desktop/STORAGES.ru.md](desktop/STORAGES.ru.md) или [melobox.app/ru/storages](https://melobox.app/ru/storages).

Выпуски собирает CI из исходников с тегом в этом репозитории и подписывает ключом проекта. Проверка APK перед установкой:

```
apksigner verify --print-certs melobox-full-X.Y.Z.apk
```

SHA-256 сертификата подписи должен быть
`d9badeeab8a21ac2a98bee63515b413d3c10230412c453831f5b87efb7020870`.

## Сборка из исходников

```
git clone --recurse-submodules https://github.com/cepheil/melobox.git
cd melobox
./gradlew assembleFullDebug
```

Нужны JDK 21 и Android SDK с NDK 30.0.16248370 и CMake 4.1.2: libopus собирается из исходников (подмодуль `core/transcode/src/main/cpp/opus`). Тесты: `./gradlew test`.

Сборок две: **full** (выпуски этого репозитория, F-Droid) и **play** (Google Play). В full нет ни одной закрытой зависимости; то, что нужно только Google Play, подключается через `playImplementation`.

Программа для Windows — в [`desktop/`](desktop/README.md) (Go + Wails).

## Конфиденциальность

У Melobox нет своих серверов, аккаунтов и аналитики. Приложение подключается к вашему бакету и, только когда вы ими пользуетесь, к каталогам радио и музыки; версия с GitHub раз в день проверяет обновления на GitHub (можно выключить). Подробности: [melobox.app/ru/privacy](https://melobox.app/ru/privacy).

## Обратная связь

Ошибки и идеи — в [issues](https://github.com/cepheil/melobox/issues). Вопросы — support@melobox.app. Изменения кода не принимаются — см. [CONTRIBUTING.md](CONTRIBUTING.md).

## Поддержать

Melobox делает один человек. Если он вам полезен:

<a href="https://ko-fi.com/C3L42BKZDR"><img src="https://ko-fi.com/img/githubbutton_sm.svg" alt="Поддержать на Ko-fi"></a>

Адреса криптокошельков и другие способы помочь: [melobox.app/ru/support](https://melobox.app/ru/support). Звезда этому репозиторию ⭐ тоже помогает.

## Лицензия

[GNU GPL v3.0, только эта версия](LICENSE) (SPDX: `GPL-3.0-only`). Сторонние компоненты и их лицензии: [THIRD_PARTY.md](THIRD_PARTY.md).
