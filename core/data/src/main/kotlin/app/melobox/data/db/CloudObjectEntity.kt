package app.melobox.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

/**
 * The last seen state of an audio object in the bucket. The cloud scanner reads tags only for
 * objects whose [etag] changed, so a rescan of an unchanged bucket is one listing and no reads.
 */
@Entity(tableName = "cloud_object")
data class CloudObjectEntity(
    @PrimaryKey val key: String,
    val etag: String,
    val size: Long,
    /** Epoch milliseconds. */
    @ColumnInfo(name = "last_modified") val lastModified: Long,
    /** The library track made from it; null when the object could not be read as audio. */
    @ColumnInfo(name = "track_id") val trackId: Long?,
)

@Dao
interface CloudObjectDao {
    @Query("SELECT * FROM cloud_object")
    suspend fun getAll(): List<CloudObjectEntity>

    @Upsert
    suspend fun upsert(objects: List<CloudObjectEntity>)

    /** Keep [keys] under SQLite's 999 bound-parameter limit (API 26). */
    @Query("DELETE FROM cloud_object WHERE `key` IN (:keys)")
    suspend fun delete(keys: List<String>)

    @Query("DELETE FROM cloud_object")
    suspend fun clear()
}
