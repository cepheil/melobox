package app.melobox.data.catalog

/** A free-licence music catalog. */
enum class Catalog(val label: String, val key: String) {
    JAMENDO("Jamendo", "jamendo"),
    ARCHIVE("Internet Archive", "archive");

    companion object {
        fun of(key: String): Catalog? = entries.firstOrNull { it.key == key }

        /** "jamendo:2069449" → JAMENDO. */
        fun ofId(id: String): Catalog? = of(id.substringBefore(':'))
    }
}

/**
 * A Creative Commons licence (or public domain), from its URL. What the user may do is shown in
 * plain words from [nonCommercial], [noDerivatives], [shareAlike].
 */
data class License(val url: String?, val code: String, val version: String?) {
    val publicDomain: Boolean get() = code == "pd" || code == "cc0"
    val nonCommercial: Boolean get() = "nc" in parts
    val noDerivatives: Boolean get() = "nd" in parts
    val shareAlike: Boolean get() = "sa" in parts
    val known: Boolean get() = code != UNKNOWN

    private val parts get() = code.split('-')

    /** "CC BY-NC-SA 3.0", "CC0", "Public Domain"; null when unknown. */
    val name: String?
        get() = when {
            code == "cc0" -> "CC0"
            code == "pd" -> "Public Domain"
            !known -> null
            else -> "CC " + code.uppercase() + (version?.let { " $it" } ?: "")
        }

    companion object {
        const val UNKNOWN = "unknown"

        private val CC = Regex("""creativecommons\.org/licenses/([a-z-]+)/(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
        private val CODES = setOf("by", "by-sa", "by-nd", "by-nc", "by-nc-sa", "by-nc-nd")

        fun parse(url: String?): License {
            val u = url?.trim()?.ifEmpty { null } ?: return License(null, UNKNOWN, null)
            CC.find(u)?.let { m ->
                val code = m.groupValues[1].lowercase()
                if (code in CODES) return License(u, code, m.groupValues[2])
            }
            return when {
                "publicdomain/zero" in u -> License(u, "cc0", null)
                "publicdomain/mark" in u -> License(u, "pd", null)
                else -> License(u, UNKNOWN, null)
            }
        }
    }
}

/** A track in a catalog. [id] is "<catalog>:<its id>", stable across runs. */
data class CatalogTrack(
    val id: String,
    val title: String,
    val artist: String?,
    val album: String?,
    /** The album's id in the same form, to open it. */
    val albumId: String?,
    val trackNumber: Int?,
    val durationMs: Long,
    val year: Int?,
    val genres: List<String>,
    val license: License,
    /** The track's page on the catalog's site (attribution, "open on …"). */
    val pageUrl: String?,
    val streamUrl: String,
    /** Null when the author doesn't allow downloads: it can only be streamed. */
    val downloadUrl: String?,
    /** "MP3", "FLAC", "Ogg". */
    val format: String,
    /** Exact when the catalog says it, otherwise estimated from the duration and format. */
    val sizeBytes: Long?,
    val artworkUrl: String?,
    /** How often it was listened to or downloaded, to sort by popularity. */
    val plays: Long = 0,
    /** The album's artist when it differs from the track's (a compilation). */
    val albumArtist: String? = null,
) {
    val catalog: Catalog? get() = Catalog.ofId(id)
}

data class CatalogAlbum(
    val id: String,
    val title: String,
    val artist: String?,
    val year: Int?,
    /** Unknown in a list from Jamendo (its licences are per track). */
    val license: License?,
    val artworkUrl: String?,
    val pageUrl: String?,
) {
    val catalog: Catalog? get() = Catalog.ofId(id)
}

/** Download format: MP3 by default, FLAC when the user asks for it and the catalog has it. */
enum class CatalogFormat { MP3, FLAC }

/** Bytes per second, for a size estimate before the download starts. */
internal fun estimateBytes(durationMs: Long, format: String): Long =
    durationMs / 1000 * when (format) {
        "FLAC" -> 130_000L
        "Ogg" -> 20_000L
        else -> 24_000L // MP3 around 190 kbps VBR, as Jamendo serves it
    }
