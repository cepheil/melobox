package app.melobox.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions

/**
 * Full-text index over the normalized name keys of [TrackEntity]; Room keeps it in sync with
 * triggers. Indexing keys (not raw names) makes search fold case and ё→е the same way
 * grouping does; [FtsQuery] normalizes user input with the same [TextKey].
 */
@Fts4(contentEntity = TrackEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "track_fts")
data class TrackFts(
    @ColumnInfo(name = "title_key") val titleKey: String,
    @ColumnInfo(name = "artist_key") val artistKey: String?,
    @ColumnInfo(name = "album_artist_key") val albumArtistKey: String?,
    @ColumnInfo(name = "album_key") val albumKey: String?,
)
