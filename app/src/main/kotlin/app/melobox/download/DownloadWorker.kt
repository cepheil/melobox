package app.melobox.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.melobox.MainActivity
import app.melobox.MeloboxApp
import app.melobox.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Works through the download queue one track at a time, as a foreground job with progress. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val manager get() = (applicationContext as MeloboxApp).container.downloads
    private val dao get() = (applicationContext as MeloboxApp).container.database.downloadDao()

    override suspend fun doWork(): Result = coroutineScope {
        val generation = manager.workerStarted()
        dao.requeueRunning()
        var title: String? = null
        var doneCount = 0
        // The notification follows the in-memory progress of the running track.
        val notifier: Job = launch {
            var last = 0L
            manager.progress.collect { p ->
                // At most once a second: the system rate-limits notification updates anyway.
                val t = System.currentTimeMillis()
                if (p != null && t - last >= 1000) {
                    last = t
                    runCatching { setForeground(foregroundInfo(title, doneCount, p.done to p.total)) }
                }
            }
        }
        try {
            while (!isStopped) {
                if (manager.settings.paused.first()) return@coroutineScope Result.success()
                val task = manager.nextTaskOrFinish(generation) ?: return@coroutineScope Result.success()
                title = (applicationContext as MeloboxApp).container.database.trackDao().get(task.trackId)?.title
                runCatching { setForeground(foregroundInfo(title, doneCount, null)) }
                when (manager.downloadOne(task)) {
                    is DownloadManager.Outcome.Done -> doneCount++
                    is DownloadManager.Outcome.Retry -> return@coroutineScope Result.retry()
                    else -> Unit
                }
            }
            Result.retry()
        } finally {
            // Runs after a cancellation too (the system stopped the work, or REPLACE): the lock
            // inside must not throw there, or the manager believes a worker is still running and
            // never schedules a new one.
            withContext(NonCancellable) { manager.workerStopped(generation) }
            notifier.cancel()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(null, 0, null)

    private fun foregroundInfo(title: String?, done: Int, bytes: Pair<Long, Long>?): ForegroundInfo {
        val ctx = applicationContext
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.dl_channel), NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(ctx.getString(R.string.dl_notification_title))
            .setContentText(title ?: ctx.getString(R.string.dl_notification_preparing))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
        if (done > 0) b.setSubText(ctx.resources.getQuantityString(R.plurals.dl_notification_done, done, done))
        if (bytes != null && bytes.second > 0) {
            b.setProgress(1000, (bytes.first * 1000 / bytes.second).toInt(), false)
        } else {
            b.setProgress(0, 0, true)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, b.build())
        }
    }

    private companion object {
        const val CHANNEL = "downloads"
        const val NOTIFICATION_ID = 4201
    }
}
