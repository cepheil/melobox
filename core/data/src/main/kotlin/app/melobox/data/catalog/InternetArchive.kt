package app.melobox.data.catalog

import java.net.URLEncoder
import org.json.JSONObject

/**
 * Client of the Internet Archive (archive.org): netlabel releases and the Live Music Archive,
 * only items that state a Creative Commons or public-domain licence. No key needed. An item is an
 * album; its audio files come in the uploaded original and copies the Archive derived from it —
 * we offer the originals (and MP3 copies to stream).
 */
class InternetArchive(private val fetch: suspend (String) -> String) {

    /** Most downloaded albums; [query] and [tag] narrow them down. [page] counts from 1. */
    suspend fun albums(query: String? = null, tag: String? = null, limit: Int = 12, page: Int = 1): List<CatalogAlbum> =
        albumPage(query, tag, limit, page).first

    /** One page of [albums] and whether the search has more after it. */
    suspend fun albumPage(query: String? = null, tag: String? = null, limit: Int = 12, page: Int = 1): Pair<List<CatalogAlbum>, Boolean> {
        val q = buildString {
            append("mediatype:audio AND (collection:netlabels OR collection:etree)")
            append(" AND (licenseurl:*creativecommons.org* )")
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" AND (title:(${clean(it)}) OR creator:(${clean(it)}))") }
            tag?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" AND subject:(${clean(it)})") }
        }
        val fields = listOf("identifier", "title", "creator", "licenseurl", "year", "date")
        val url = "$BASE/advancedsearch.php?q=${enc(q)}" + fields.joinToString("") { "&fl%5B%5D=$it" } +
            "&sort%5B%5D=downloads+desc&rows=$limit&page=$page&output=json"
        val json = fetch(url)
        return parseSearch(json) to (page.toLong() * limit < totalOf(json))
    }

    suspend fun albumTracks(albumId: String, format: CatalogFormat = CatalogFormat.MP3): List<CatalogTrack> =
        parseItem(fetch("$BASE/metadata/${albumId.removePrefix(PREFIX)}"), format)

    companion object {
        const val BASE = "https://archive.org"
        private const val PREFIX = "archive:"

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        /** Keeps search words, drops Lucene syntax the user didn't mean. */
        private fun clean(s: String) = s.replace(Regex("""[^\p{L}\p{N}\s'-]"""), " ").trim()

        private fun JSONObject.text(name: String): String? {
            // Archive fields are a string or an array of strings.
            optJSONArray(name)?.let { a -> return (0 until a.length()).map { a.optString(it) }.firstOrNull { it.isNotBlank() }?.trim() }
            return optString(name).trim().ifBlank { null }
        }

        private fun yearOf(o: JSONObject) = (o.text("year") ?: o.text("date"))?.take(4)?.toIntOrNull()

        fun artwork(identifier: String) = "$BASE/services/img/$identifier"

        /** How many items the whole search found. */
        fun totalOf(json: String): Long = runCatching { JSONObject(json).getJSONObject("response").getLong("numFound") }.getOrDefault(0L)

        fun parseSearch(json: String): List<CatalogAlbum> {
            val docs = runCatching { JSONObject(json).getJSONObject("response").getJSONArray("docs") }.getOrNull() ?: return emptyList()
            return (0 until docs.length()).mapNotNull { i ->
                val o = docs.optJSONObject(i) ?: return@mapNotNull null
                val id = o.text("identifier") ?: return@mapNotNull null
                val license = License.parse(o.text("licenseurl"))
                if (!license.known) return@mapNotNull null
                CatalogAlbum(
                    id = PREFIX + id,
                    title = o.text("title") ?: return@mapNotNull null,
                    artist = o.text("creator"),
                    year = yearOf(o),
                    license = license,
                    artworkUrl = artwork(id),
                    pageUrl = "$BASE/details/$id",
                )
            }
        }

        /** "262.28" or "04:22" or "1:02:03" → ms. */
        internal fun lengthMs(s: String?): Long {
            if (s.isNullOrBlank()) return 0
            if (':' in s) return s.split(':').fold(0.0) { acc, p -> acc * 60 + (p.toDoubleOrNull() ?: 0.0) }.times(1000).toLong()
            return ((s.toDoubleOrNull() ?: 0.0) * 1000).toLong()
        }

        private fun formatOf(f: String): String? = when {
            f.equals("Flac", true) || f.startsWith("24bit Flac", true) -> "FLAC"
            f.contains("MP3", true) -> "MP3"
            f.equals("Ogg Vorbis", true) -> "Ogg"
            else -> null
        }

        fun parseItem(json: String, format: CatalogFormat): List<CatalogTrack> {
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
            val meta = root.optJSONObject("metadata") ?: return emptyList()
            val id = meta.text("identifier") ?: return emptyList()
            val license = License.parse(meta.text("licenseurl"))
            if (!license.known) return emptyList()
            val files = root.optJSONArray("files") ?: return emptyList()
            data class F(val name: String, val format: String, val original: String?, val o: JSONObject)
            val audio = (0 until files.length()).mapNotNull { i ->
                val o = files.optJSONObject(i) ?: return@mapNotNull null
                val fmt = formatOf(o.optString("format")) ?: return@mapNotNull null
                F(o.optString("name").ifBlank { return@mapNotNull null }, fmt, o.optString("original").ifBlank { null }, o)
            }
            // One group per uploaded original: the original plus the copies derived from it.
            val groups = audio.groupBy { it.original ?: it.name }.filterKeys { key -> audio.any { it.name == key && it.original == null } }
            val album = meta.text("title")
            val albumArtist = meta.text("creator")
            return groups.values.mapNotNull { g ->
                val original = g.first { it.original == null }
                val mp3 = g.firstOrNull { it.format == "MP3" }
                val flac = g.firstOrNull { it.format == "FLAC" && it.original == null }
                val stream = mp3 ?: g.firstOrNull { it.format == "Ogg" } ?: original
                // Keep the uploaded format; FLAC only when asked for and uploaded as such.
                val dl = if (format == CatalogFormat.FLAC && flac != null) flac else if (original.format == "FLAC") (mp3 ?: original) else original
                val o = original.o
                val ms = lengthMs(o.text("length") ?: mp3?.o?.text("length"))
                CatalogTrack(
                    id = "$PREFIX$id/${original.name}",
                    title = o.text("title") ?: original.name.substringAfterLast('/').substringBeforeLast('.'),
                    artist = o.text("creator") ?: o.text("artist") ?: albumArtist,
                    album = album,
                    albumId = PREFIX + id,
                    trackNumber = o.text("track")?.substringBefore('/')?.trim()?.toIntOrNull(),
                    durationMs = ms,
                    year = yearOf(meta),
                    genres = emptyList(),
                    license = license,
                    pageUrl = "$BASE/details/$id",
                    streamUrl = fileUrl(id, stream.name),
                    downloadUrl = fileUrl(id, dl.name),
                    format = dl.format,
                    sizeBytes = dl.o.optString("size").toLongOrNull() ?: estimateBytes(ms, dl.format),
                    artworkUrl = artwork(id),
                    albumArtist = albumArtist,
                )
            }.sortedWith(compareBy({ it.trackNumber ?: Int.MAX_VALUE }, { it.id }))
        }

        private fun fileUrl(id: String, name: String) =
            "$BASE/download/$id/" + name.split('/').joinToString("/") { enc(it).replace("+", "%20") }
    }
}
