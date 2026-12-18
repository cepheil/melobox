package app.melobox.data.catalog

import java.net.URLEncoder
import org.json.JSONObject

/**
 * Client of the Jamendo API v3.0 (read-only, a public client id). Tracks come with their
 * Creative Commons licence; most forbid commercial use, which is why only the full build offers
 * the catalogs. [fetch] does the HTTP GET (the app passes its OkHttp client).
 */
class Jamendo(private val clientId: String, private val fetch: suspend (String) -> String) {

    /** Popular this week; [tag] limits to a genre ("electronic", "lofi"). */
    suspend fun popularTracks(tag: String? = null, format: CatalogFormat = CatalogFormat.MP3, limit: Int = 30, offset: Int = 0) =
        parseTracks(fetch(tracksUrl(format, limit, "order" to "popularity_week", "tags" to tag, "offset" to offset.takeIf { it > 0 }?.toString())))

    suspend fun searchTracks(query: String, tag: String? = null, format: CatalogFormat = CatalogFormat.MP3, limit: Int = 50) =
        parseTracks(fetch(tracksUrl(format, limit, "search" to query.trim(), "tags" to tag, "order" to "relevance")))

    suspend fun albumTracks(albumId: String, format: CatalogFormat = CatalogFormat.MP3) =
        parseTracks(fetch(tracksUrl(format, 100, "album_id" to albumId.removePrefix(PREFIX))))
            .sortedBy { it.trackNumber ?: Int.MAX_VALUE }

    suspend fun popularAlbums(limit: Int = 12, offset: Int = 0) =
        parseAlbums(fetch(albumsUrl(limit, "order" to "popularity_week", "offset" to offset.takeIf { it > 0 }?.toString())))

    suspend fun searchAlbums(query: String, limit: Int = 12, offset: Int = 0) =
        parseAlbums(fetch(albumsUrl(limit, "namesearch" to query.trim(), "order" to "popularity_total", "offset" to offset.takeIf { it > 0 }?.toString())))

    /**
     * Albums of a genre: Jamendo has no genre filter for albums, so they come from that genre's
     * popular tracks ([offset] counts tracks). Callers drop albums they have already shown.
     */
    suspend fun genreAlbums(tag: String, limit: Int = 50, offset: Int = 0): Pair<List<CatalogAlbum>, Boolean> {
        val tracks = popularTracks(tag, CatalogFormat.MP3, limit, offset)
        val albums = tracks.filter { it.albumId != null }.distinctBy { it.albumId }
            .map { CatalogAlbum(it.albumId!!, it.album ?: it.title, it.artist, it.year, null, it.artworkUrl, null) }
        return albums to (tracks.size >= limit)
    }

    private fun tracksUrl(format: CatalogFormat, limit: Int, vararg q: Pair<String, String?>) = url(
        "tracks", limit,
        "include" to "licenses musicinfo stats",
        "audioformat" to "mp32",
        "audiodlformat" to if (format == CatalogFormat.FLAC) "flac" else "mp32",
        "imagesize" to "300",
        *q,
    )

    private fun albumsUrl(limit: Int, vararg q: Pair<String, String?>) = url("albums", limit, "imagesize" to "300", *q)

    private fun url(path: String, limit: Int, vararg q: Pair<String, String?>): String =
        "$BASE/$path/?client_id=${enc(clientId)}&format=json&limit=$limit" +
            q.filter { !it.second.isNullOrBlank() }.joinToString("") { "&${it.first}=${enc(it.second!!)}" }

    companion object {
        const val BASE = "https://api.jamendo.com/v3.0"
        private const val PREFIX = "jamendo:"

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        private fun results(json: String) = runCatching { JSONObject(json).optJSONArray("results") }.getOrNull()

        fun parseTracks(json: String): List<CatalogTrack> {
            val a = results(json) ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").ifBlank { return@mapNotNull null }
                val stream = o.optString("audio").ifBlank { return@mapNotNull null }
                val durationMs = o.optLong("duration") * 1000
                val download = o.optString("audiodownload").takeIf { it.isNotBlank() && o.optBoolean("audiodownload_allowed", true) }
                val format = if (download?.contains("/flac") == true) "FLAC" else "MP3"
                CatalogTrack(
                    id = PREFIX + id,
                    title = o.optString("name").trim().ifBlank { return@mapNotNull null },
                    artist = o.optString("artist_name").trim().ifBlank { null },
                    album = o.optString("album_name").trim().ifBlank { null },
                    albumId = o.optString("album_id").ifBlank { null }?.let { PREFIX + it },
                    trackNumber = o.optString("position").toIntOrNull()?.takeIf { it > 0 },
                    durationMs = durationMs,
                    year = o.optString("releasedate").take(4).toIntOrNull(),
                    genres = o.optJSONObject("musicinfo")?.optJSONObject("tags")?.optJSONArray("genres")
                        ?.let { g -> (0 until g.length()).map { g.optString(it) }.filter { it.isNotBlank() } }.orEmpty(),
                    license = License.parse(o.optString("license_ccurl")),
                    pageUrl = o.optString("shareurl").ifBlank { null },
                    streamUrl = stream,
                    downloadUrl = download,
                    format = format,
                    sizeBytes = estimateBytes(durationMs, format),
                    artworkUrl = (o.optString("album_image").ifBlank { o.optString("image") }).ifBlank { null },
                    plays = o.optJSONObject("stats")?.optLong("listened_all") ?: 0,
                )
            }.distinctBy { it.id }
        }

        fun parseAlbums(json: String): List<CatalogAlbum> {
            val a = results(json) ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                CatalogAlbum(
                    id = PREFIX + o.optString("id").ifBlank { return@mapNotNull null },
                    title = o.optString("name").trim().ifBlank { return@mapNotNull null },
                    artist = o.optString("artist_name").trim().ifBlank { null },
                    year = o.optString("releasedate").take(4).toIntOrNull(),
                    license = null,
                    artworkUrl = o.optString("image").ifBlank { null },
                    pageUrl = o.optString("shareurl").ifBlank { null },
                )
            }.distinctBy { it.id }
        }
    }
}
