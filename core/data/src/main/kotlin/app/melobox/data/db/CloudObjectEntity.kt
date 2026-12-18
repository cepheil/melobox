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
    /** "<storage code>/<path>", see CloudKeys. */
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

    /** The objects of one storage: [prefix] is "<storage code>/". */
    @Query("SELECT * FROM cloud_object WHERE substr(`key`, 1, length(:prefix)) = :prefix")
    suspend fun getByPrefix(prefix: String): List<CloudObjectEntity>

    @Query("DELETE FROM cloud_object WHERE substr(`key`, 1, length(:prefix)) = :prefix")
    suspend fun deleteByPrefix(prefix: String)

    /** Which of [keys] are known (a blocking call for the player's loader thread). */
    @Query("SELECT `key` FROM cloud_object WHERE `key` IN (:keys)")
    fun knownKeys(keys: List<String>): List<String>

    @Upsert
    suspend fun upsert(objects: List<CloudObjectEntity>)

    /** Keep [keys] under SQLite's 999 bound-parameter limit (API 26). */
    @Query("DELETE FROM cloud_object WHERE `key` IN (:keys)")
    suspend fun delete(keys: List<String>)

    @Query("DELETE FROM cloud_object")
    suspend fun clear()
}
