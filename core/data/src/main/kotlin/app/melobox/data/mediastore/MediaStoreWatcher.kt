package app.melobox.data.mediastore

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/**
 * Rescans the library when MediaStore reports audio changes (files copied over USB, deleted,
 * downloaded by another app). Changes come in bursts, so a rescan waits for [quietMs] of silence.
 * Start only after the audio permission is granted; safe to call [start] more than once.
 */
class MediaStoreWatcher(
    context: Context,
    private val refresher: LibraryRefresher,
    private val scope: CoroutineScope,
    private val quietMs: Long = 3_000,
) {
    private val resolver = context.applicationContext.contentResolver
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var job: Job? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            changes.tryEmit(Unit)
        }
    }

    @OptIn(FlowPreview::class)
    fun start() {
        if (job != null) return
        // "external" covers every external volume, SD cards included.
        resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        job = scope.launch { changes.debounce(quietMs).collect { refresher.rescan() } }
    }

    fun stop() {
        job?.cancel()
        job = null
        resolver.unregisterContentObserver(observer)
    }
}
