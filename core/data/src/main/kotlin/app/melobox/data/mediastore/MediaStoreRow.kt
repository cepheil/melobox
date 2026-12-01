package app.melobox.data.mediastore

import app.melobox.data.db.TrackEntity
import app.melobox.model.TrackSource

/** Raw values of one MediaStore audio row, as read from the cursor. */
data class MediaStoreRow(
    val id: Long,
    /** content:// URI of the file, including its volume. */
    val uri: String,
    val title: String?,
    val displayName: String?,
    val artist: String?,
    val albumArtist: String?,
    val album: String?,
    /** AudioColumns.TRACK; many devices pack the disc into thousands (1003 = disc 1, track 3). */
    val track: Int?,
    val discNumber: Int?,
    val year: Int?,
    val genre: String?,
    val durationMs: Long?,
    val mimeType: String?,
    val sizeBytes: Long?,
    /** MediaStore stores these in seconds. */
    val dateAddedSec: Long?,
    val dateModifiedSec: Long?,
    /** Folder relative to the volume ("Music/Album/"), from RELATIVE_PATH or the legacy DATA path. */
    val folder: String? = null,
    /** MediaStore IS_RECORDING (API 31+): voice recorder output. */
    val isRecording: Boolean = false,
)

object MediaStoreMapper {

    /** MediaStore.UNKNOWN_STRING: what MediaStore writes when a tag is missing. */
    private const val UNKNOWN = "<unknown>"

    fun toTrack(row: MediaStoreRow): TrackEntity {
        val (disc, number) = splitTrack(row.track, row.discNumber)
        return TrackEntity(
            source = TrackSource.MEDIASTORE,
            mediaStoreId = row.id,
            localUri = row.uri,
            folder = row.folder,
            title = clean(row.title)
                ?: clean(row.displayName?.substringBeforeLast('.'))
                ?: "",
            artist = clean(row.artist),
            albumArtist = clean(row.albumArtist),
            album = clean(row.album),
            trackNumber = number,
            discNumber = disc,
            year = row.year?.takeIf { it > 0 },
            genre = clean(row.genre),
            durationMs = row.durationMs?.coerceAtLeast(0) ?: 0,
            mimeType = clean(row.mimeType),
            sizeBytes = row.sizeBytes?.takeIf { it >= 0 },
            dateAdded = (row.dateAddedSec ?: 0) * 1000,
            dateModified = (row.dateModifiedSec ?: 0) * 1000,
        )
    }

    private val volumeRoot = Regex("""^/storage/(?:emulated/\d+|[^/]+)/""")

    /**
     * Folder of a legacy absolute DATA path relative to its volume:
     * "/storage/emulated/0/Music/a.mp3" → "Music/", "/storage/1A2B-3C4D/x.mp3" → "".
     */
    fun folderFromDataPath(path: String?): String? {
        if (path.isNullOrEmpty()) return null
        val relative = path.replaceFirst(volumeRoot, "").takeIf { it != path } ?: return null
        val slash = relative.lastIndexOf('/')
        return if (slash < 0) "" else relative.substring(0, slash + 1)
    }

    fun clean(text: String?): String? = text?.trim()?.takeIf { it.isNotEmpty() && it != UNKNOWN }

    /** Returns (disc, track). An explicit disc number wins over the packed one. */
    fun splitTrack(track: Int?, disc: Int?): Pair<Int?, Int?> {
        val explicitDisc = disc?.takeIf { it > 0 }
        if (track == null || track <= 0) return explicitDisc to null
        if (track < 1000) return explicitDisc to track
        return (explicitDisc ?: (track / 1000)) to (track % 1000).takeIf { it > 0 }
    }
}
