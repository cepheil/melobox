package app.melobox.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class PlaylistRow(
    val id: Long,
    val name: String,
    val trackCount: Int,
)

data class PlaylistTrackRow(
    val entryId: Long,
    @Embedded val track: TrackEntity,
)

/**
 * Entry positions keep the order but may have gaps (e.g. after a track is deleted and its
 * entries cascade away). Callers work with list indexes, never with raw positions.
 */
@Dao
abstract class PlaylistDao {

    suspend fun create(name: String, now: Long): Long =
        insertPlaylist(PlaylistEntity(name = name, createdAt = now, updatedAt = now))

    @Query("UPDATE playlist SET name = :name, updated_at = :now WHERE id = :id")
    abstract suspend fun rename(id: Long, name: String, now: Long)

    @Query("DELETE FROM playlist WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Query(
        """
        SELECT p.id, p.name, COUNT(e.id) AS trackCount
        FROM playlist p LEFT JOIN playlist_entry e ON e.playlist_id = p.id
        GROUP BY p.id
        ORDER BY p.name COLLATE NOCASE
        """,
    )
    abstract fun observePlaylists(): Flow<List<PlaylistRow>>

    /** Includes unavailable tracks, so the UI can show them greyed out instead of hiding them. */
    @Query(
        """
        SELECT e.id AS entryId, t.* FROM playlist_entry e
        JOIN track t ON t.id = e.track_id
        WHERE e.playlist_id = :playlistId
        ORDER BY e.position, e.id
        """,
    )
    abstract fun observeTracks(playlistId: Long): Flow<List<PlaylistTrackRow>>

    @Query("SELECT * FROM playlist ORDER BY created_at, id")
    abstract suspend fun getAll(): List<PlaylistEntity>

    /** Track ids of a playlist in order, duplicates included. */
    @Query("SELECT track_id FROM playlist_entry WHERE playlist_id = :playlistId ORDER BY position, id")
    abstract suspend fun getTrackIds(playlistId: Long): List<Long>

    @Transaction
    open suspend fun addTracks(playlistId: Long, trackIds: List<Long>, now: Long) {
        val start = nextPosition(playlistId)
        insertEntries(
            trackIds.mapIndexed { i, trackId ->
                PlaylistEntryEntity(playlistId = playlistId, trackId = trackId, position = start + i)
            },
        )
        touch(playlistId, now)
    }

    /** Moves the entry at list index [from] to index [to]; out-of-range indexes are ignored. */
    @Transaction
    open suspend fun move(playlistId: Long, from: Int, to: Int, now: Long) {
        val ids = entryIds(playlistId).toMutableList()
        if (from !in ids.indices || to !in ids.indices || from == to) return
        ids.add(to, ids.removeAt(from))
        // Rewriting the affected range with index-based positions also closes any gaps in it.
        for (i in minOf(from, to)..maxOf(from, to)) setPosition(ids[i], i)
        touch(playlistId, now)
    }

    @Transaction
    open suspend fun removeEntry(playlistId: Long, entryId: Long, now: Long) {
        deleteEntry(playlistId, entryId)
        touch(playlistId, now)
    }

    @Insert
    protected abstract suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Insert
    protected abstract suspend fun insertEntries(entries: List<PlaylistEntryEntity>)

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM playlist_entry WHERE playlist_id = :playlistId")
    protected abstract suspend fun nextPosition(playlistId: Long): Int

    @Query("SELECT id FROM playlist_entry WHERE playlist_id = :playlistId ORDER BY position, id")
    protected abstract suspend fun entryIds(playlistId: Long): List<Long>

    @Query("UPDATE playlist_entry SET position = :position WHERE id = :entryId")
    protected abstract suspend fun setPosition(entryId: Long, position: Int)

    @Query("DELETE FROM playlist_entry WHERE id = :entryId AND playlist_id = :playlistId")
    protected abstract suspend fun deleteEntry(playlistId: Long, entryId: Long)

    @Query("UPDATE playlist SET updated_at = :now WHERE id = :playlistId")
    protected abstract suspend fun touch(playlistId: Long, now: Long)
}
