// Melobox plugin: one song per line, "Artist — Title" (any dash, or " - ").
// Lines that don't look like a song are reported back as skipped.

exports.importFrom = async function (input, mb) {
  const text = await input.text();
  const tracks = [];
  const skipped = [];
  for (const line of mb.text.lines(text)) {
    const song = mb.text.artistTitle(line);
    if (song) tracks.push(song);
    else skipped.push(line);
  }
  if (!tracks.length) {
    throw new Error(mb.lang === "ru"
      ? "Не нашлось ни одной строки «Исполнитель — Название»."
      : "No “Artist — Title” lines found.");
  }
  mb.log(`${tracks.length} songs, ${skipped.length} lines skipped`);
  const name = input.kind === "file"
    ? input.name.replace(/\.[^.]+$/, "")
    : (mb.lang === "ru" ? "Мой список" : "My list");
  return { playlists: [{ name, tracks }], skipped };
};
