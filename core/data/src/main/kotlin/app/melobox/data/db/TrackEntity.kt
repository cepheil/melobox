package app.melobox.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import app.melobox.model.TrackSource

/**
 * One logical track. Artist and album names are stored on the track itself; albums and artists
 * are derived by grouping on the `*_key` columns (see [TrackDao]). This keeps sync with
 * MediaStore and the cloud simple.
 *
 * A track downloaded from the cloud keeps its [cloudKey]; deleting the download turns it back
 * into a [TrackSource.CLOUD] track instead of removing it from the library.
 */
@Entity(
    tableName = "track",
    indices = [
        Index(value = ["media_store_id"], unique = true),
        Index(value = ["cloud_key"], unique = true),
        Index(value = ["album_artist_key", "album_key"]),
        Index(value = ["title_key"]),
        Index(value = ["artwork_id"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = ArtworkEntity::class,
            parentColumns = ["id"],
            childColumns = ["artwork_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: TrackSource,
    /** MediaStore `_ID`; set only for [TrackSource.MEDIASTORE]. */
    @ColumnInfo(name = "media_store_id") val mediaStoreId: Long? = null,
    /** Object key in the user's bucket; kept after download. */
    @ColumnInfo(name = "cloud_key") val cloudKey: String? = null,
    /** content:// URI (MediaStore, SAF) or file path (app storage); null for cloud-only tracks. */
    @ColumnInfo(name = "local_uri") val localUri: String? = null,
    /** Folder relative to its storage volume, e.g. "Music/Кино/1988/"; null when unknown. */
    val folder: String? = null,
    val title: String,
    val artist: String? = null,
    /** Falls back to [artist] when grouping albums. */
    @ColumnInfo(name = "album_artist") val albumArtist: String? = null,
    val album: String? = null,
    @ColumnInfo(name = "track_number") val trackNumber: Int? = null,
    @ColumnInfo(name = "disc_number") val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "mime_type") val mimeType: String? = null,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long? = null,
    /**
     * Loudness gains in dB relative to the ReplayGain 2.0 reference (-18 LUFS).
     * Opus R128 tags use -23 LUFS and must be converted (+5 dB) before storing.
     */
    @ColumnInfo(name = "track_gain_db") val trackGainDb: Float? = null,
    @ColumnInfo(name = "album_gain_db") val albumGainDb: Float? = null,
    /**
     * Sample peaks as linear amplitude (1.0 = full scale). Normalization never applies more
     * gain than the peak allows; the limiter handles tracks without peak data.
     */
    @ColumnInfo(name = "track_peak") val trackPeak: Float? = null,
    @ColumnInfo(name = "album_peak") val albumPeak: Float? = null,
    @ColumnInfo(name = "artwork_id") val artworkId: Long? = null,
    /** Epoch milliseconds. */
    @ColumnInfo(name = "date_added") val dateAdded: Long,
    @ColumnInfo(name = "date_modified") val dateModified: Long,
    /** False while the storage holding the file is unavailable, e.g. an SD card was removed. */
    val available: Boolean = true,

    // Derived by TextKey from the names above. TrackDao.upsert recomputes them on every write,
    // so values passed here (including stale ones after copy()) never reach the database.
    @ColumnInfo(name = "title_key") val titleKey: String = "",
    @ColumnInfo(name = "artist_key") val artistKey: String? = null,
    @ColumnInfo(name = "album_artist_key") val albumArtistKey: String? = null,
    @ColumnInfo(name = "album_key") val albumKey: String? = null,
) {
    /** What the UI loads a cover from: the file's own (MediaStore) or a stored one ("artwork:<id>"). */
    val coverUri: String? get() = if (source == TrackSource.MEDIASTORE) localUri ?: artwork else artwork ?: localUri

    private val artwork: String? get() = artworkId?.let { "artwork:$it" }

    fun withKeys(): TrackEntity = copy(
        titleKey = TextKey.of(title).orEmpty(),
        artistKey = TextKey.of(artist),
        albumArtistKey = TextKey.of(albumArtist ?: artist),
        albumKey = TextKey.of(album),
    )
}
