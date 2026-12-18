package app.melobox.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class CloudPlaylistRow(
    val id: Long,
    /** The collection it came from (its badge on the phone). */
    val collection: String,
    val name: String,
    val kind: String?,
    val trackCount: Int,
    /** Songs that can't play: no file in the cloud, or the file isn't in the library (yet). */
    val missing: Int,
)

/** A song of a cloud playlist and, when its file is known, the library track to play. */
data class CloudPlaylistItemRow(
    @Embedded(prefix = "item_") val item: CloudPlaylistItemEntity,
    @Embedded val track: TrackEntity?,
)

@Dao
abstract class CloudPlaylistDao {

    @Query(
        """
        SELECT p.id, p.collection, p.name, p.kind, COUNT(i.id) AS trackCount,
            SUM(CASE WHEN i.id IS NOT NULL AND (t.id IS NULL OR t.available = 0) THEN 1 ELSE 0 END) AS missing
        FROM cloud_playlist p
        LEFT JOIN cloud_playlist_item i ON i.playlist_id = p.id
        LEFT JOIN track t ON t.cloud_key = i.cloud_key
        GROUP BY p.id
        ORDER BY p.position, p.id
        """,
    )
    abstract fun observePlaylists(): Flow<List<CloudPlaylistRow>>

    @Query("SELECT * FROM cloud_playlist WHERE id = :id")
    abstract fun observePlaylist(id: Long): Flow<CloudPlaylistEntity?>

    @Query(
        """
        SELECT i.id AS item_id, i.playlist_id AS item_playlist_id, i.position AS item_position, i.title AS item_title,
            i.artist AS item_artist, i.album AS item_album, i.duration_ms AS item_duration_ms, i.cloud_key AS item_cloud_key,
            t.*
        FROM cloud_playlist_item i
        LEFT JOIN track t ON t.cloud_key = i.cloud_key
        WHERE i.playlist_id = :playlistId
        ORDER BY i.position, i.id
        """,
    )
    abstract fun observeItems(playlistId: Long): Flow<List<CloudPlaylistItemRow>>

    /**
     * Makes the playlists of [collection] match its cloud: playlists keep their row ids (by cloud
     * id), their songs are written anew, playlists gone from the cloud are removed.
     */
    @Transaction
    open suspend fun replaceAll(collection: String, playlists: List<Pair<CloudPlaylistEntity, List<CloudPlaylistItemEntity>>>) {
        val existing = getAll(collection).associateBy { it.cloudId }
        val keep = HashSet<Long>()
        for ((p, items) in playlists) {
            val old = existing[p.cloudId]
            val id = if (old != null) {
                update(p.copy(id = old.id, collection = collection))
                deleteItems(old.id)
                old.id
            } else {
                insert(p.copy(id = 0, collection = collection))
            }
            keep += id
            insertItems(items.mapIndexed { i, it -> it.copy(id = 0, playlistId = id, position = i) })
        }
        existing.values.filter { it.id !in keep }.forEach { delete(it.id) }
    }

    @Query("DELETE FROM cloud_playlist")
    abstract suspend fun clear()

    @Query("DELETE FROM cloud_playlist WHERE collection = :collection")
    abstract suspend fun clear(collection: String)

    /** Drops the playlists of collections that aren't connected any more. */
    @Query("DELETE FROM cloud_playlist WHERE collection NOT IN (:connected)")
    abstract suspend fun keepOnly(connected: List<String>)

    @Query("SELECT * FROM cloud_playlist WHERE collection = :collection")
    protected abstract suspend fun getAll(collection: String): List<CloudPlaylistEntity>

    @Insert
    protected abstract suspend fun insert(p: CloudPlaylistEntity): Long

    @Update
    protected abstract suspend fun update(p: CloudPlaylistEntity)

    @Query("DELETE FROM cloud_playlist WHERE id = :id")
    protected abstract suspend fun delete(id: Long)

    @Query("DELETE FROM cloud_playlist_item WHERE playlist_id = :playlistId")
    protected abstract suspend fun deleteItems(playlistId: Long)

    @Insert
    protected abstract suspend fun insertItems(items: List<CloudPlaylistItemEntity>)
}
