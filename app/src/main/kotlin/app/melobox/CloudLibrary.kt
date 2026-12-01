package app.melobox

import android.content.Context
import android.net.ConnectivityManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.melobox.cloud.HttpTransport
import app.melobox.cloud.R2Config
import app.melobox.cloud.S3Client
import app.melobox.cloud.S3Object
import app.melobox.data.cloud.CloudAccountStore
import app.melobox.data.cloud.CloudBucket
import app.melobox.data.cloud.CloudScanner
import app.melobox.data.db.MeloboxDatabase
import app.melobox.model.TrackSource
import app.melobox.player.StreamHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

data class StreamConfig(
    /** Stream over mobile data too (on by default: R2 costs nothing to download from). */
    val mobileData: Boolean = true,
    /** Cache of streamed tracks; 0 = off. Takes effect the next time playback starts. */
    val cacheMb: Int = 500,
) {
    companion object {
        val CACHE_OPTIONS_MB = listOf(0, 500, 1024, 2048)
    }
}

private val Context.streamDataStore: DataStore<Preferences> by preferencesDataStore(name = "streaming")

class StreamSettings(context: Context) {
    private val store = context.applicationContext.streamDataStore

    val config: Flow<StreamConfig> = store.data.map { p ->
        val d = StreamConfig()
        StreamConfig(mobileData = p[MOBILE_DATA] ?: d.mobileData, cacheMb = p[CACHE_MB] ?: d.cacheMb)
    }

    suspend fun update(transform: (StreamConfig) -> StreamConfig) {
        store.edit { p ->
            val d = StreamConfig()
            val next = transform(StreamConfig(p[MOBILE_DATA] ?: d.mobileData, p[CACHE_MB] ?: d.cacheMb))
            p[MOBILE_DATA] = next.mobileData
            p[CACHE_MB] = next.cacheMb
        }
    }

    private companion object {
        val MOBILE_DATA = booleanPreferencesKey("mobile_data")
        val CACHE_MB = intPreferencesKey("cache_mb")
    }
}

/**
 * The cloud half of the library: scanning the bucket and streaming from it. Holds the account
 * and the streaming settings in memory, because the player asks for them on its loader thread.
 */
class CloudLibrary(
    private val context: Context,
    private val db: MeloboxDatabase,
    private val account: CloudAccountStore,
    private val streamSettings: StreamSettings,
    private val http: HttpTransport,
    val scanner: CloudScanner,
    private val scope: CoroutineScope,
) : StreamHost {
    val config: StateFlow<R2Config?> = account.config.stateIn(scope, SharingStarted.Eagerly, null)
    val stream: StateFlow<StreamConfig?> = streamSettings.config.stateIn(scope, SharingStarted.Eagerly, null)

    private var scanJob: Job? = null

    /** Rescans the bucket in the background; a scan already running is not started twice. */
    fun refresh(onlyUnmetered: Boolean = false): Job? {
        if (scanJob?.isActive == true) return scanJob
        if (onlyUnmetered && isMetered()) return null
        return scope.launch(Dispatchers.IO) {
            val cfg = account.current() ?: return@launch
            // Errors end up in scanner.state, which the Cloud screen shows.
            runCatching { scanner.scan(S3Bucket(S3Client(cfg, http))) }
        }.also { scanJob = it }
    }

    /** Forgets the keys. Cloud tracks stay in the database (with favorites) but are hidden. */
    suspend fun disconnect() {
        scanJob?.cancel()
        account.clear()
        db.trackDao().setUnavailableBySource(TrackSource.CLOUD)
        // A later connection reads every object again and brings the same tracks back.
        db.cloudObjectDao().clear()
    }

    suspend fun updateStream(transform: (StreamConfig) -> StreamConfig) = streamSettings.update(transform)

    // StreamHost: called by the player on its loading thread.

    override fun presignedUrl(key: String): String? {
        val cfg = config.value ?: runBlocking { account.current() } ?: return null
        return S3Client(cfg, http).presignedUrl(key)
    }

    override fun streamingAllowed(): Boolean {
        val s = stream.value ?: runBlocking { streamSettings.config.first() }
        return s.mobileData || !isMetered()
    }

    override val cacheBytes: Long
        get() {
            val s = stream.value ?: runBlocking { streamSettings.config.first() }
            return s.cacheMb.toLong() * 1024 * 1024
        }

    private fun isMetered(): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    private class S3Bucket(private val client: S3Client) : CloudBucket {
        override suspend fun listAll(): List<S3Object> = client.listAll()
        override suspend fun getRange(key: String, start: Long, endInclusive: Long) = client.getRange(key, start, endInclusive)
    }
}
