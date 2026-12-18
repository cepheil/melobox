package app.melobox.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A playlist read from `Melobox/collection.json` in the cloud. Read-only on the phone: every
 * refresh from the cloud rewrites it; "Make a copy" turns it into an ordinary [PlaylistEntity].
 * The row id stays the same across refreshes (matched by [cloudId]), so an open screen survives.
 */
@Entity(tableName = "cloud_playlist", indices = [Index(value = ["collection", "cloud_id"], unique = true)])
data class CloudPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The code of the collection whose collection.json it came from. */
    @ColumnInfo(defaultValue = "''") val collection: String = "",
    /** The playlist's id in collection.json, e.g. "spotify::Summer 2025". */
    @ColumnInfo(name = "cloud_id") val cloudId: String,
    val name: String,
    /** Where the desktop program got it: "spotify", "melobox", … */
    val source: String,
    /** "liked" for a service's favourites. */
    val kind: String? = null,
    /** Order in collection.json. */
    val position: Int,
)

/**
 * A song of a cloud playlist. It points at a file by [cloudKey] (see CloudKeys), not at a track row: the track
 * is found by that key when the list is shown, so a song becomes playable as soon as the cloud
 * scan finds the file, and songs without a file are kept (shown grey) with their own names.
 */
@Entity(
    tableName = "cloud_playlist_item",
    indices = [
        Index(value = ["playlist_id", "position"]),
        Index(value = ["cloud_key"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = CloudPlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlist_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CloudPlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "playlist_id") val playlistId: Long,
    val position: Int,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    @ColumnInfo(name = "duration_ms") val durationMs: Long? = null,
    @ColumnInfo(name = "cloud_key") val cloudKey: String? = null,
)
