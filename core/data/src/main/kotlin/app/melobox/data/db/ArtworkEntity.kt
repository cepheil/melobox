package app.melobox.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Cover art is kept by the app, never embedded into audio files. Image bytes live in a file
 * named after [hash]; identical covers (every track of an album) share one row.
 */
@Entity(
    tableName = "artwork",
    indices = [Index(value = ["hash"], unique = true)],
)
data class ArtworkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** SHA-256 of the image bytes, lowercase hex. */
    val hash: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
)
