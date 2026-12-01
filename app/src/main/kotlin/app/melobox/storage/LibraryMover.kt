package app.melobox.storage

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.melobox.MeloboxApp
import app.melobox.R
import app.melobox.data.db.MeloboxDatabase
import app.melobox.data.db.TrackEntity
import app.melobox.model.TrackSource
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class MoveProgress(val done: Int, val total: Int, val bytesDone: Long, val bytesTotal: Long)

/**
 * Moves downloaded music to the selected place (an app folder or the user's own folder). Per
 * track: copy, check the size, put it in place, update the track's path in one UPDATE, delete the
 * source. Interrupted at any point, the next run carries on: what is already there is skipped.
 */
class LibraryMover(
    private val context: Context,
    private val db: MeloboxDatabase,
    private val storage: MusicStorage,
    /** A track's file now lives at a new URI: the player's queue must follow. */
    private val onMoved: (trackId: Long, uri: String) -> Unit = { _, _ -> },
) {
    private val _progress = MutableStateFlow<MoveProgress?>(null)
    val progress: StateFlow<MoveProgress?> = _progress.asStateFlow()

    fun start() {
        val request = OneTimeWorkRequestBuilder<MoveWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    /** Downloaded tracks (with a file present) that are not in [target] yet. */
    suspend fun pending(target: DownloadTarget? = null): List<TrackEntity> = withContext(Dispatchers.IO) {
        val dest = target ?: storage.downloadTarget() ?: return@withContext emptyList()
        db.trackDao().getBySource(TrackSource.DOWNLOADED).filter { t ->
            val uri = t.localUri ?: return@filter false
            !storage.isIn(uri, dest) && storage.exists(uri)
        }
    }

    /** Returns false if the target is not available (the worker retries later). */
    internal suspend fun run(): Boolean = withContext(Dispatchers.IO) {
        val dest = storage.downloadTarget() ?: return@withContext false
        (dest as? DownloadTarget.Dir)?.dir?.listFiles { f -> f.name.endsWith(".moving") }?.forEach { it.delete() }
        // Downloads finishing during the move may land in the old place: a few passes catch them.
        repeat(3) {
            val todo = pending(dest)
            if (todo.isEmpty()) return@repeat
            val sizes = todo.map { t -> storage.length(t.localUri!!).coerceAtLeast(0) }
            val bytesTotal = sizes.sum()
            var bytesDone = 0L
            todo.forEachIndexed { i, t ->
                coroutineContext.ensureActive()
                _progress.value = MoveProgress(i, todo.size, bytesDone, bytesTotal)
                moveOne(t, t.localUri!!, sizes[i], dest)
                bytesDone += sizes[i]
            }
        }
        _progress.value = null
        storage.refreshMissing()
        true
    }

    private suspend fun moveOne(t: TrackEntity, src: String, size: Long, dest: DownloadTarget) {
        val ext = MusicStorage.extensionOf(src)
        val uri = when (dest) {
            is DownloadTarget.Dir -> {
                val dst = File(dest.dir, "${t.id}.$ext")
                if (!(dst.exists() && dst.length() == size)) {
                    if (storage.allocatable(dest.dir) < size + RESERVE_BYTES) throw IOException("not enough space on the target")
                    val tmp = File(dest.dir, dst.name + ".moving")
                    storage.openInput(src).use { input ->
                        FileOutputStream(tmp).use { out ->
                            copy(input, out)
                            out.fd.sync() // the card may be pulled right after
                        }
                    }
                    if (tmp.length() != size) { tmp.delete(); throw IOException("copy of ${dst.name} is incomplete") }
                    dst.delete()
                    if (!tmp.renameTo(dst)) { tmp.delete(); throw IOException("cannot place ${dst.name}") }
                }
                Uri.fromFile(dst)
            }
            is DownloadTarget.Saf -> {
                // Through a local copy: placeInSaf checks the size and names the file for people.
                val tmp = File(storage.stagingDir(), "${t.id}.$ext")
                storage.openInput(src).use { input -> FileOutputStream(tmp).use { copy(input, it) } }
                try {
                    if (tmp.length() != size) throw IOException("copy of ${t.id} is incomplete")
                    storage.placeInSaf(dest.root, t, tmp, ext)
                } finally {
                    tmp.delete()
                }
            }
        }
        db.trackDao().setLocalUri(t.id, uri.toString())
        onMoved(t.id, uri.toString())
        storage.delete(src)
    }

    private suspend fun copy(input: java.io.InputStream, out: java.io.OutputStream) {
        val buf = ByteArray(256 * 1024)
        while (true) {
            coroutineContext.ensureActive()
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
    }

    companion object {
        const val WORK_NAME = "move-library"
        private const val RESERVE_BYTES = 200L * 1024 * 1024
    }
}

/** Foreground job for [LibraryMover]: copying gigabytes to a card can take a while. */
class MoveWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val mover get() = (applicationContext as MeloboxApp).container.libraryMover

    override suspend fun doWork(): Result {
        runCatching { setForeground(getForegroundInfo()) }
        return try {
            if (mover.run()) Result.success() else Result.retry()
        } catch (e: IOException) {
            Result.retry()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val ctx = applicationContext
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.dl_channel), NotificationManager.IMPORTANCE_LOW))
        }
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(ctx.getString(R.string.st_moving_notification))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, n)
        }
    }

    private companion object {
        const val CHANNEL = "downloads"
        const val NOTIFICATION_ID = 4202
    }
}
