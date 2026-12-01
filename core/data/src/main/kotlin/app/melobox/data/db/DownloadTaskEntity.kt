package app.melobox.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * A cloud track in the download queue, or (state DONE) in the download history. The track
 * itself becomes [app.melobox.model.TrackSource.DOWNLOADED] with a local file when done.
 */
@Entity(
    tableName = "download_task",
    foreignKeys = [ForeignKey(entity = TrackEntity::class, parentColumns = ["id"], childColumns = ["track_id"], onDelete = ForeignKey.CASCADE)],
)
data class DownloadTaskEntity(
    @PrimaryKey @ColumnInfo(name = "track_id") val trackId: Long,
    val state: DownloadState,
    @ColumnInfo(name = "bytes_done") val bytesDone: Long = 0,
    @ColumnInfo(name = "bytes_total") val bytesTotal: Long = 0,
    /** Short reason of the last failure, shown in the queue. */
    val error: String? = null,
    /** Epoch milliseconds; the queue runs oldest first. */
    @ColumnInfo(name = "added_at") val addedAt: Long,
    /** Opus kbps for lossless sources; 0 keeps the original file. */
    @ColumnInfo(defaultValue = "0") val quality: Int = 0,
    @ColumnInfo(name = "finished_at") val finishedAt: Long? = null,
    /** Size of the file on the phone, for "saved N MB" in the history. */
    @ColumnInfo(name = "result_bytes") val resultBytes: Long? = null,
    /** What was stored: "Opus 160", or the original format such as "FLAC". */
    @ColumnInfo(name = "result_format") val resultFormat: String? = null,
)

enum class DownloadState { QUEUED, RUNNING, FAILED, DONE }

data class DownloadWithTrack(
    @Embedded val task: DownloadTaskEntity,
    @Relation(parentColumn = "track_id", entityColumn = "id") val track: TrackEntity,
)

@Dao
interface DownloadDao {
    /** Already queued tracks keep their place. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(tasks: List<DownloadTaskEntity>)

    @Transaction
    @Query("SELECT * FROM download_task WHERE state != 'DONE' ORDER BY state = 'FAILED', added_at, track_id")
    fun observeQueue(): Flow<List<DownloadWithTrack>>

    @Transaction
    @Query("SELECT * FROM download_task WHERE state = 'DONE' ORDER BY finished_at DESC, track_id LIMIT 500")
    fun observeHistory(): Flow<List<DownloadWithTrack>>

    /** Queued, running or failed (not finished). */
    @Query("SELECT track_id FROM download_task WHERE state != 'DONE'")
    fun observeIds(): Flow<List<Long>>

    @Query("UPDATE download_task SET state = 'DONE', error = NULL, finished_at = :at, result_bytes = :bytes, result_format = :format WHERE track_id = :trackId")
    suspend fun markDone(trackId: Long, at: Long, bytes: Long, format: String)

    @Query("DELETE FROM download_task WHERE state = 'DONE'")
    suspend fun clearHistory()

    /** Before queuing a track again: its old history row would block the insert. */
    @Query("DELETE FROM download_task WHERE state = 'DONE' AND track_id IN (:trackIds)")
    suspend fun deleteDone(trackIds: List<Long>)

    /** Cancel: leaves the history alone. */
    @Query("DELETE FROM download_task WHERE state != 'DONE' AND track_id IN (:trackIds)")
    suspend fun cancel(trackIds: List<Long>)

    @Query("SELECT * FROM download_task WHERE state = 'QUEUED' ORDER BY added_at, track_id LIMIT 1")
    suspend fun nextQueued(): DownloadTaskEntity?

    @Query("SELECT * FROM download_task WHERE track_id = :trackId")
    suspend fun get(trackId: Long): DownloadTaskEntity?

    @Query("UPDATE download_task SET state = :state, error = :error WHERE track_id = :trackId")
    suspend fun setState(trackId: Long, state: DownloadState, error: String? = null)

    @Query("UPDATE download_task SET bytes_done = :done, bytes_total = :total WHERE track_id = :trackId")
    suspend fun setProgress(trackId: Long, done: Long, total: Long)

    /** After a crash or a stopped worker nothing is really running. */
    @Query("UPDATE download_task SET state = 'QUEUED' WHERE state = 'RUNNING'")
    suspend fun requeueRunning()

    @Query("UPDATE download_task SET state = 'QUEUED', error = NULL WHERE state = 'FAILED'")
    suspend fun retryFailed()

    @Query("DELETE FROM download_task WHERE track_id IN (:trackIds)")
    suspend fun delete(trackIds: List<Long>)

    @Query("SELECT COUNT(*) FROM download_task WHERE state IN ('QUEUED', 'RUNNING')")
    suspend fun pendingCount(): Int
}
