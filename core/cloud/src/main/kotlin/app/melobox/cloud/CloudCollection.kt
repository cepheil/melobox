package app.melobox.cloud

/** A song of a playlist from the cloud; [key] is set when the file is in the cloud. */
data class CloudSong(
    val artist: String,
    val title: String,
    val album: String?,
    val durationMs: Long?,
    val key: String?,
    /** The storage (its code in the collection) that holds [key]; null in files of one storage. */
    val store: String? = null,
)

/** A playlist that Melobox for Windows keeps in the cloud. */
data class CloudPlaylist(
    val id: String,
    val name: String,
    val source: String,
    val kind: String?,
    val songs: List<CloudSong>,
)

/**
 * `Melobox/collection.json`, written by Melobox for Windows (desktop/internal/playlists store.go).
 * The phone only reads it. testdata/collection-v1.json is checked by both sides.
 */
object CloudCollection {
    const val KEY = "Melobox/collection.json"
    const val FORMAT = 1

    /** A bigger file is not read: tens of thousands of songs fit in a few MB. */
    const val MAX_BYTES = 32L shl 20

    sealed interface Parsed {
        data class Playlists(val playlists: List<CloudPlaylist>) : Parsed

        /** Written by a newer Melobox: the phone keeps what it had instead of misreading it. */
        data object NewerFormat : Parsed
    }

    /** Throws a [RuntimeException] on a malformed file. */
    fun parse(bytes: ByteArray): Parsed {
        val m = Json.obj(String(bytes, Charsets.UTF_8))
        val format = m.long("format") ?: error("no format")
        if (format > FORMAT) return Parsed.NewerFormat
        val playlists = m.list("playlists").mapNotNull { p ->
            val id = p.str("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            CloudPlaylist(
                id = id,
                name = p.str("name")?.takeIf { it.isNotBlank() } ?: id,
                source = p.str("source").orEmpty(),
                kind = p.str("kind")?.takeIf { it.isNotEmpty() },
                songs = p.list("tracks").map { s ->
                    CloudSong(
                        artist = s.str("artist").orEmpty(),
                        title = s.str("title").orEmpty(),
                        album = s.str("album")?.takeIf { it.isNotEmpty() },
                        durationMs = s.long("durationMs")?.takeIf { it > 0 },
                        key = s.str("key")?.takeIf { it.isNotEmpty() },
                        store = s.str("store")?.takeIf { it.isNotEmpty() },
                    )
                },
            )
        }
        return Parsed.Playlists(playlists.distinctBy { it.id })
    }
}
