# Melobox plugins (Windows program) — API 1

A plugin adds a new way to **get playlists into Melobox**: read a file another app made, read a page of a
web service, or build a playlist from the collection. Melobox matches every song with the user's files,
shows what it found, and the playlist goes to the phone like any other.

> **API 1**, Melobox for Windows 0.6 and later. This document is the contract: the program implements
> exactly what is written here. Russian summary: [README.ru.md](README.ru.md).
> **AI agents:** start with [AGENTS.md](AGENTS.md) — a short brief with the rules and a checklist.

- [What a plugin is](#what-a-plugin-is)
- [plugin.json](#pluginjson)
- [main.js: the functions Melobox calls](#mainjs-the-functions-melobox-calls)
- [What a plugin returns](#what-a-plugin-returns)
- [The `mb` object](#the-mb-object)
- [JavaScript that works](#javascript-that-works)
- [Limits](#limits)
- [Try it, debug it](#try-it-debug-it)
- [Package and share](#package-and-share)
- [Examples](#examples)

## What a plugin is

A folder with two files:

```
my-plugin/
  plugin.json   what it is, what it may do
  main.js       the code
  README.md     optional: how to use it (shown in the program)
  icon.png      optional: 64×64
```

Melobox runs `main.js` in its own JavaScript sandbox (no Node.js, no browser). The plugin sees only:

- the file the user picked, the text they pasted or the link they entered;
- the sites listed in `permissions.net`;
- the collection's track list, if it asks for `permissions.collection`.

It never sees the cloud keys or sign-in tokens, the user's other files or the file system, and it can't
upload, delete or change anything. It only **returns playlists**; the user sees them and decides.

There are two kinds:

| kind | the user… | Melobox calls | needs |
|---|---|---|---|
| `importer` | picks a file, pastes text or enters a link | `exports.importFrom(input, mb)` | — |
| `generator` | presses the plugin's button | `exports.generate(mb)` | `"collection": "read"` |

Other kinds (tags and covers, lyrics) are not in API 1.

## plugin.json

```json
{
  "id": "text-list",
  "api": 1,
  "kind": "importer",
  "version": "1.0.0",
  "name": { "en": "Song list", "ru": "Список песен" },
  "description": { "en": "A text file with “Artist — Title” lines.", "ru": "Текстовый файл со строками «Исполнитель — Название»." },
  "icon": "📄",
  "author": "Your name",
  "homepage": "https://example.com/text-list",
  "input": ["file", "text"],
  "files": ["txt", "lst"],
  "permissions": {}
}
```

| field | required | meaning |
|---|---|---|
| `id` | yes | `a-z`, `0-9`, `-`; 3–40 characters; starts and ends with a letter or digit. The plugin's folder has the same name. |
| `api` | yes | `1`. A plugin for a newer API isn't loaded (the program says it's too old). |
| `kind` | yes | `importer` or `generator`. |
| `version` | yes | `MAJOR.MINOR.PATCH`. A package with a higher version updates the installed plugin. |
| `name` | yes | A string, or `{ "en": …, "ru": … }`. Up to 40 characters. |
| `description` | yes | One sentence, same form as `name`. Up to 160 characters. |
| `icon` | no | One emoji. `icon.png` in the folder wins over it. |
| `author`, `homepage` | no | Shown in the plugin's details. `homepage` must be `https://`. |
| `input` | importer | What the user can give: any of `"file"`, `"text"`, `"url"`. |
| `files` | if `input` has `"file"` | Extensions without the dot, lowercase: `["txt", "lst"]`. The file dialog shows only these. |
| `urls` | if `input` has `"url"` | Hosts the link may point to: `["open.example.com"]`. The plugin also needs them in `permissions.net` to download the page. |
| `permissions.net` | no | Hosts the plugin may request: `"api.example.com"` or `"*.example.com"` (subdomains only). HTTPS only. |
| `permissions.collection` | generator | `"read"`: the plugin gets the track list (titles, artists, albums, years, genres, lengths). |
| `main` | no | Defaults to `main.js`. |

Before installing, the user sees what the plugin may do, word for word from `permissions`, `files` and `urls`.
Ask for as little as possible.

## main.js: the functions Melobox calls

`main.js` is one script without `import`/`require`. It puts its functions on `exports`:

```js
// importer
exports.importFrom = async function (input, mb) {
  const text = await input.text();
  // …
  return { playlists: [{ name: input.name, tracks }] };
};
```

```js
// generator
exports.generate = async function (mb) {
  const tracks = await mb.collection.tracks();
  // …
  return { playlists: [{ name: "From the 90s", tracks: picked }] };
};
```

Both may be `async` or return a plain object. To stop with a message for the user, `throw new Error("…")`:
the message is shown as is (write it in `mb.lang`, see below).

### `input` (importer)

| `input.kind` | fields |
|---|---|
| `"file"` | `name` (`"Rock 90s.m3u8"`), `ext` (`"m3u8"`), `size` (bytes), `text()`, `bytes()` |
| `"text"` | `text()`: what the user pasted |
| `"url"` | `url`: the link, already checked against `urls` |

- `await input.text()` decodes the file for you: UTF-8 (with or without BOM), UTF-16 with BOM, otherwise
  Windows-1251. Line ends stay as they are; split with `/\r?\n/`.
- `await input.bytes()` gives a `Uint8Array`, for binary formats.

## What a plugin returns

```js
{
  playlists: [
    {
      name: "Rock 90s",                 // up to 200 characters; the user can change it before adding
      tracks: [
        { artist: "Radiohead", title: "Paranoid Android", album: "OK Computer", durationMs: 383000 },
        { file: "D:\\Music\\Pixies\\Surfer Rosa\\07 Where Is My Mind.flac" },
      ],
    },
  ],
  skipped: ["Explicit", "1 234 567 plays"],  // optional: lines you couldn't read, shown to the user
}
```

A track needs `artist` + `title`, or `file`; everything else helps matching:

| field | meaning |
|---|---|
| `artist` | As the source has it; `"A feat. B"`, `"A, B"`, `"A & B"` are fine: Melobox splits them. |
| `title` | As the source has it; `"Song (Remastered 2011)"` is fine: Melobox knows version words. |
| `album` | Optional: picks the right file when there are several versions. |
| `durationMs` | Optional, milliseconds: same. |
| `file` | Optional: a path or a file name from the source (an M3U line). Melobox looks for a collection file whose path ends the same way, before matching by tags. |

Keep the order of the source. Don't match against the collection yourself, and don't drop songs the user
doesn't have: Melobox marks them "no file", and the user sees what's missing.

## The `mb` object

| | |
|---|---|
| `mb.api` | `1` |
| `mb.lang` | `"en"` or `"ru"`: the program's language, for your messages and playlist names. |
| `mb.log(...values)` | A line in the developer log. `console.log` does the same. |
| `mb.progress(done, total)` | Shows progress for long work (several requests, big files). |
| `await mb.fetch(url, options)` | An HTTPS request to a host from `permissions.net`. See below. |
| `await mb.sleep(ms)` | Waits up to 10 000 ms: for a service's rate limit. There's no `setTimeout`. |
| `await mb.collection.tracks()` | The collection's tracks (needs `"collection": "read"`). See below. |
| `await mb.store.get(key)` / `await mb.store.set(key, value)` | The plugin's own small storage (JSON values, 64 KB in all), e.g. the last link. |
| `mb.text.lines(text)` | Lines without blanks, numbering (`"1."`, `"01)"`), bullets and surrounding spaces. |
| `mb.text.artistTitle(line)` | `"Artist — Title"` (any dash, or `" - "`) → `{ artist, title }` (plus `durationMs` when the line ends with a length like `"4:12"`), or `null`. The same rules as Melobox's own list import. |
| `mb.text.duration(s)` | `"4:12"`, `"1:02:03"`, `"252"` (seconds) → milliseconds, or `null`. |
| `mb.text.csv(text, { delimiter })` | Rows as arrays of strings. Quotes and line breaks in quotes are handled; the delimiter (`,` `;` tab) is guessed when not given. |

### `mb.fetch(url, options)`

```js
const res = await mb.fetch("https://api.example.com/playlist/42", { headers: { Accept: "application/json" } });
if (res.status !== 200) throw new Error(`The service answered ${res.status}`);
const data = await res.json();
```

- `options`: `method` (`"GET"` or `"POST"`), `headers` (an object), `body` (a string), `timeoutMs` (default and
  maximum 20 000).
- The answer: `status`, `headers` (lowercase names), `url` (after redirects), `text()`, `json()`, `bytes()`.
- A host outside `permissions.net` (also after a redirect), plain `http://` or an answer over 10 MB throws an
  error. No cookies are kept. Melobox sends `User-Agent: Melobox/<version> (plugin <id>)`.
- At most 4 requests at a time. Be kind to free services: `await mb.sleep(…)` between pages.

### `mb.collection.tracks()`

```js
[
  { id: "c:Music/Radiohead/OK Computer/02 Paranoid Android.flac",
    artist: "Radiohead", albumArtist: "Radiohead", title: "Paranoid Android", album: "OK Computer",
    year: 1997, genre: "Alternative", track: 2, disc: 1, durationMs: 383000, format: "flac",
    where: "both",  // "both" (cloud and this computer), "cloud" or "pc" (only here: the phone can't play it yet)
    file: "Music/Radiohead/OK Computer/02 Paranoid Android.flac" },
]
```

Missing tags are absent (not `""`). Return tracks of a generator with their `file`: then Melobox takes
exactly that file.

## JavaScript that works

Modern JavaScript up to about ES2022: `let`/`const`, arrow functions, classes (with fields), `async`/`await`,
destructuring, spread, template strings, `Map`/`Set`, generators, `?.` and `??`, regular expressions with
named groups, lookbehind and `\p{L}`, `String.prototype.replaceAll`, `Array.prototype.flat`/`at`,
`Object.fromEntries`, `BigInt`, `JSON`.

Not there: `import`/`export`, `require`, Node.js and browser objects (`fs`, `window`, `document`,
`fetch` — use `mb.fetch`), `setTimeout` (use `mb.sleep`), `Intl` (format numbers yourself),
`TextDecoder` (use `input.text()`).

One file only. To use npm packages, bundle them:
`npx esbuild src/index.js --bundle --format=cjs --platform=neutral --target=es2020 --outfile=main.js`.

## Limits

| | |
|---|---|
| One call (`importFrom`, `generate`) | 120 s, then it's stopped |
| Playlists in one result | 500 |
| Tracks in one playlist | 20 000 |
| A string in a track | 500 characters (longer is cut) |
| A request | 20 s, 10 MB |
| `mb.store` | 64 KB |
| The plugin folder / package | 5 MB |

## Try it, debug it

1. Put the folder in `%APPDATA%\Melobox\plugins\` (its name is the `id`).
   Or keep it anywhere and drop the folder onto the **Plugins** screen: Melobox runs it from there.
2. Melobox → **Plugins** → turn on **Developer mode**. The plugin appears with the label "yours". It is
   read from disk on every run (save the file, run it again); `mb.log` lines and errors (with the line
   number) show in the log on that screen. A plugin that can't load shows why, in red.
3. Use it like any other: Playlists → **+ Add playlists** → your plugin.

From the command line (for scripts and AI agents; prints JSON, exit code 0 when everything is fine):

```
melobox.exe plugin check <folder>                     checks plugin.json and loads main.js
melobox.exe plugin run <folder> --file <path>         runs importFrom with a file
melobox.exe plugin run <folder> --text "<text>"       … with pasted text
melobox.exe plugin run <folder> --url <link>          … with a link
melobox.exe plugin run <folder> --tracks <tracks.json>  runs generate with these tracks (the format of mb.collection.tracks())
melobox.exe plugin pack <folder>                      makes <id>-<version>.melobox-plugin next to the folder
```

`run` prints `{ "ok": true, "result": …, "log": [...] }` or `{ "ok": false, "error": "…", "line": 12, "log": [...] }`;
exit code 1 when the plugin fails, 2 for a wrong command. It uses the same sandbox, limits and permission
checks as the window (`mb.store` lives in memory for one run).

`melobox.exe` is a window program: when its output goes to a pipe or a file (scripts, AI agents, `| more`)
everything works as usual. Typed in a plain `cmd.exe` window, the prompt comes back before the JSON
is printed; add `| more` there, or use PowerShell: `.\melobox.exe plugin check my-plugin | Out-String`.

## Package and share

`melobox.exe plugin pack <folder>`, or by hand: zip the folder's **contents** (`plugin.json` at the root of the
zip) and rename it to `<id>-<version>.melobox-plugin`. A package may hold `plugin.json`, `main.js`,
`README.md`, `LICENSE`, `icon.png` — anything else is refused.

The user installs it by dropping it onto the Melobox window or choosing it on the **Plugins** screen. Melobox has no plugin
catalogue: publish it where you like (GitHub releases work well). Write in your README what the plugin
reads and which sites it talks to.

## Examples

- [`examples/text-list`](examples/text-list) — importer: a text file or pasted text, one “Artist — Title” per line.
- [`examples/decades`](examples/decades) — generator: one playlist per decade from the collection's years.

Melobox's own tests run both (with `sample.txt` and `tracks.json`); copy one as a start.
