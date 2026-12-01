package app.melobox.data.mediastore

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** App-wide entry point for rescans, so every screen sees the same progress and last result. */
class LibraryRefresher(
    private val sync: suspend () -> SyncResult,
    private val scope: CoroutineScope,
) {
    constructor(sync: MediaStoreSync, scope: CoroutineScope) : this(sync::sync, scope)

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _lastResult = MutableStateFlow<SyncResult?>(null)
    val lastResult: StateFlow<SyncResult?> = _lastResult.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private var job: Job? = null

    /** A change arrived while a scan was running: that scan may have missed it. */
    private var dirty = false

    /**
     * Starts a rescan. If one is running, another runs right after it, so no change is lost;
     * any number of requests during a scan collapse into that one extra pass.
     */
    fun rescan() {
        if (job?.isActive == true) {
            dirty = true
            return
        }
        job = scope.launch {
            _scanning.value = true
            try {
                do {
                    dirty = false
                    _lastError.value = null
                    try {
                        _lastResult.value = sync()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _lastError.value = e.message ?: e.javaClass.simpleName
                    }
                } while (dirty)
            } finally {
                _scanning.value = false
            }
        }
    }
}
