// Melobox plugin: groups the collection by the decade of each track's year.
// Decades with fewer than 3 songs are left out; inside a decade: by year, then album, then track.

exports.generate = async function (mb) {
  const all = await mb.collection.tracks();
  const byDecade = new Map();
  for (const t of all) {
    if (!t.year) continue;
    const d = Math.floor(t.year / 10) * 10;
    if (!byDecade.has(d)) byDecade.set(d, []);
    byDecade.get(d).push(t);
  }
  const playlists = [...byDecade.entries()]
    .filter(([, tracks]) => tracks.length >= 3)
    .sort(([a], [b]) => a - b)
    .map(([d, tracks]) => ({
      name: mb.lang === "ru" ? `${d}-е` : `${d}s`,
      tracks: tracks
        .sort((a, b) => a.year - b.year || (a.album || "").localeCompare(b.album || "") || (a.disc || 0) - (b.disc || 0) || (a.track || 0) - (b.track || 0))
        .map((t) => ({ file: t.file, artist: t.artist, title: t.title, album: t.album, durationMs: t.durationMs })),
    }));
  mb.log(`${all.length} tracks, ${playlists.length} decades`);
  if (!playlists.length) {
    throw new Error(mb.lang === "ru" ? "В тегах почти нет годов — плейлисты не из чего собрать." : "Hardly any years in the tags — nothing to build from.");
  }
  return { playlists };
};
