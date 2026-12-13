package app.melobox.data.radio

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// SQLite on API 26 predates INSERT ... ON CONFLICT DO UPDATE (3.24), hence read-modify-write.
@Dao
abstract class RadioDao {

    /** "My stations": most recently starred first. */
    @Query("SELECT * FROM radio_station WHERE starred ORDER BY starred_at DESC")
    abstract fun observeStarred(): Flow<List<RadioStationEntity>>

    /** "Recent": played, not starred (those are in My stations already), newest first. */
    @Query("SELECT * FROM radio_station WHERE played_at > 0 AND NOT starred ORDER BY played_at DESC LIMIT :limit")
    abstract fun observeRecent(limit: Int = 8): Flow<List<RadioStationEntity>>

    @Query("SELECT * FROM radio_station WHERE uuid = :uuid")
    abstract fun observe(uuid: String): Flow<RadioStationEntity?>

    @Query("SELECT * FROM radio_station WHERE uuid = :uuid")
    abstract suspend fun get(uuid: String): RadioStationEntity?

    /** Stars or unstars [station]; its details are refreshed from the catalogue copy. */
    @Transaction
    open suspend fun setStarred(station: RadioStationEntity, starred: Boolean, now: Long) {
        val current = get(station.uuid)
        save(fresh(station, current).copy(starred = starred, starredAt = if (starred) now else 0))
    }

    @Transaction
    open suspend fun markPlayed(station: RadioStationEntity, now: Long) {
        save(fresh(station, get(station.uuid)).copy(playedAt = now))
    }

    /** Catalogue details with what the user set (star, last play) kept. */
    private fun fresh(station: RadioStationEntity, current: RadioStationEntity?) =
        station.copy(starred = current?.starred ?: false, starredAt = current?.starredAt ?: 0, playedAt = current?.playedAt ?: 0)

    @Upsert
    protected abstract suspend fun save(station: RadioStationEntity)
}
