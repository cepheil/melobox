package app.melobox.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// SQLite on API 26 predates INSERT ... ON CONFLICT DO UPDATE (3.24), hence read-modify-write.
@Dao
abstract class UserDataDao {

    /** Liking a track takes back its "Don't like". */
    @Transaction
    open suspend fun setFavorite(trackId: Long, favorite: Boolean, now: Long) {
        val current = get(trackId) ?: TrackUserDataEntity(trackId = trackId, favoriteChangedAt = now)
        val cleared = if (favorite && current.disliked) current.copy(disliked = false, dislikedChangedAt = now) else current
        save(cleared.copy(favorite = favorite, favoriteChangedAt = now))
    }

    /** "Don't like" a track; it also leaves Favorites. */
    @Transaction
    open suspend fun setDisliked(trackId: Long, disliked: Boolean, now: Long) {
        val current = get(trackId) ?: TrackUserDataEntity(trackId = trackId, favoriteChangedAt = now)
        val cleared = if (disliked && current.favorite) current.copy(favorite = false, favoriteChangedAt = now) else current
        save(cleared.copy(disliked = disliked, dislikedChangedAt = now))
    }

    @Query("SELECT * FROM track_user_data WHERE track_id = :trackId")
    abstract suspend fun get(trackId: Long): TrackUserDataEntity?

    @Query("SELECT COALESCE((SELECT favorite FROM track_user_data WHERE track_id = :trackId), 0)")
    abstract fun observeIsFavorite(trackId: Long): Flow<Boolean>

    /** Ids of liked tracks, for marking them in lists. */
    @Query("SELECT track_id FROM track_user_data WHERE favorite")
    abstract fun observeFavoriteIds(): Flow<List<Long>>

    @Query("SELECT COUNT(*) FROM track_user_data u JOIN track t ON t.id = u.track_id WHERE u.favorite")
    abstract fun observeFavoriteCount(): Flow<Int>

    /**
     * The "Favorites" smart playlist: most recently liked first. Includes unavailable tracks,
     * shown greyed out: a like must not vanish because a file is gone for a while.
     */
    @Query(
        """
        SELECT t.* FROM track t
        JOIN track_user_data u ON u.track_id = t.id
        WHERE u.favorite
        ORDER BY u.favorite_changed_at DESC, t.id
        """,
    )
    abstract fun observeFavorites(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM track_user_data WHERE favorite")
    abstract suspend fun getFavorites(): List<TrackUserDataEntity>

    @Query("SELECT COALESCE((SELECT disliked FROM track_user_data WHERE track_id = :trackId), 0)")
    abstract fun observeIsDisliked(trackId: Long): Flow<Boolean>

    /** Ids of "Don't like" tracks: dimmed in lists, left out of shuffle and "play all". */
    @Query("SELECT track_id FROM track_user_data WHERE disliked")
    abstract fun observeDislikedIds(): Flow<List<Long>>

    @Query("SELECT COUNT(*) FROM track_user_data u JOIN track t ON t.id = u.track_id WHERE u.disliked")
    abstract fun observeDislikeCount(): Flow<Int>

    /** The "Don't like" smart playlist: most recently marked first. */
    @Query(
        """
        SELECT t.* FROM track t
        JOIN track_user_data u ON u.track_id = t.id
        WHERE u.disliked
        ORDER BY u.disliked_changed_at DESC, t.id
        """,
    )
    abstract fun observeDislikes(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM track_user_data WHERE disliked")
    abstract suspend fun getDislikes(): List<TrackUserDataEntity>

    @Upsert
    protected abstract suspend fun save(data: TrackUserDataEntity)
}
