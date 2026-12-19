# Brief for AI agents: writing a Melobox plugin

You are asked to write a plugin for **Melobox for Windows** — a program that keeps a music collection
(files on the PC and in the user's cloud) and playlists on top of it. A plugin gets playlists *into*
Melobox. The full contract is [README.md](README.md); this page is what you need to do the job right.

## The job in one sentence

Write a folder `<id>/` with `plugin.json` and `main.js` whose function turns the user's input (a file,
pasted text, a link) — or the collection — into `{ playlists: [{ name, tracks: [{ artist, title, … }] }] }`.

## Decide first

1. **Kind.** The user gives something → `importer` (`exports.importFrom(input, mb)`).
   It's built from the collection → `generator` (`exports.generate(mb)`, needs `"collection": "read"`).
2. **Input** (importer): `"file"` (and which extensions), `"text"` (pasted), `"url"` (and which hosts).
3. **Network.** Only if the data must be downloaded. List exact hosts in `permissions.net`. No API keys
   from the user unless the service has no other way — and then say so in the README.
4. **id**: short, lowercase, hyphens: `aimp-playlist`, `deezer-public`, `bandcamp-collection`.

## Rules (the sandbox enforces most of them; the rest make a good plugin)

- One file, `main.js`, no `import`/`export`/`require`. Functions go on `exports`. ES2022 works;
  there's no `fetch` (use `mb.fetch`), no `setTimeout` (use `mb.sleep`), no `Intl`, no `TextDecoder`.
- Read files with `await input.text()` (it handles UTF-8, UTF-16 and Windows-1251) — don't decode bytes yourself.
- Use the helpers instead of writing your own: `mb.text.lines`, `mb.text.artistTitle`, `mb.text.duration`,
  `mb.text.csv`. They match how Melobox's built-in import behaves.
- **Don't match songs against the collection** and don't drop songs: return what the source says, in its
  order. Melobox does the matching, the "uncertain" checks and the "no file" marks.
- Keep `artist`/`title` as the source writes them (feat., Remastered and all). Add `album` and `durationMs`
  when the source has them; add `file` when the source has a path (playlists of other players).
- Put lines you couldn't read into `skipped` rather than failing. Throw `new Error(message)` only when
  nothing useful came out; write the message in `mb.lang` (`"ru"` or `"en"`).
- Network: check `res.status`, call `mb.progress(done, total)` on long jobs, `await mb.sleep(…)` between pages
  of a free API, respect the service's terms. Never send the user's data anywhere but the listed hosts.
- Name and description in both languages: `{ "en": …, "ru": … }`.

## Template

`plugin.json`:

```json
{
  "id": "my-format",
  "api": 1,
  "kind": "importer",
  "version": "0.1.0",
  "name": { "en": "My format", "ru": "Мой формат" },
  "description": { "en": "Playlists from … files.", "ru": "Плейлисты из файлов …" },
  "icon": "🎵",
  "author": "",
  "input": ["file"],
  "files": ["xyz"],
  "permissions": {}
}
```

`main.js`:

```js
exports.importFrom = async function (input, mb) {
  const text = await input.text();
  const tracks = [];
  const skipped = [];
  for (const line of mb.text.lines(text)) {
    const song = mb.text.artistTitle(line); // replace with the format's own parsing
    if (song) tracks.push(song);
    else skipped.push(line);
  }
  if (!tracks.length) throw new Error(mb.lang === "ru" ? "В файле нет песен." : "No songs in the file.");
  return { playlists: [{ name: input.name.replace(/\.[^.]+$/, ""), tracks }], skipped };
};
```

Working examples: [examples/text-list](examples/text-list), [examples/decades](examples/decades).

## Check your work

Make a small sample input next to the plugin (`sample.<ext>`: a few normal lines, an empty line, a line
that isn't a song, non-Latin text) and run:

```
melobox.exe plugin check <folder>
melobox.exe plugin run <folder> --file <folder>\sample.<ext>
```

Done when:

- [ ] `check` and `run` print `"ok": true`;
- [ ] every song of the sample is in the result, in order, with the right artist and title; junk lines are in `skipped`;
- [ ] Cyrillic (or other non-Latin) text comes out readable;
- [ ] `permissions` ask for nothing that isn't used;
- [ ] `name` and `description` exist in English and Russian;
- [ ] a `README.md` says what the plugin reads, where the user gets that file or link, and which sites it contacts;
- [ ] `melobox.exe plugin pack <folder>` made `<id>-<version>.melobox-plugin`.

If `melobox.exe` isn't available to you, say so and leave the sample with the expected result
(`sample.expected.json`) so the user can run the check.
