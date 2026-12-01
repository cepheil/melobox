package app.melobox.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// SQLite on API 26 predates INSERT ... ON CONFLICT DO UPDATE (3.24), hence read-modify-write.
@Dao
abstract class UserDataDao {

    @Transaction
    open suspend fun setFavorite(trackId: Long, favorite: Boolean, now: Long) {
        val current = get(trackId) ?: TrackUserDataEntity(trackId = trackId, favoriteChangedAt = now)
        save(current.copy(favorite = favorite, favoriteChangedAt = now))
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

    @Upsert
    protected abstract suspend fun save(data: TrackUserDataEntity)
}
