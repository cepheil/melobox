package app.melobox.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ArtworkDao {
    @Query("SELECT * FROM artwork WHERE hash = :hash")
    suspend fun byHash(hash: String): ArtworkEntity?

    @Query("SELECT * FROM artwork WHERE id = :id")
    suspend fun get(id: Long): ArtworkEntity?

    /** Returns -1 if a row with this hash already exists. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(artwork: ArtworkEntity): Long
}
