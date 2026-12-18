package app.melobox

import android.content.Context
import android.net.ConnectivityManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.melobox.cloud.CloudReader
import app.melobox.cloud.CollectionInvite
import app.melobox.cloud.DriveLink
import app.melobox.cloud.StorageLink
import app.melobox.cloud.GoogleDriveReader
import app.melobox.cloud.HttpTransport
import app.melobox.cloud.OneDriveReader
import app.melobox.cloud.S3Reader
import app.melobox.cloud.YandexDiskReader
import app.melobox.player.CloudSource
import app.melobox.cloud.S3Client
import app.melobox.cloud.S3Object
import app.melobox.data.cloud.CloudAccountStore
import app.melobox.data.cloud.CloudBucket
import app.melobox.data.cloud.CloudKeys
import app.melobox.data.cloud.CloudPlaylistSync
import app.melobox.data.cloud.CloudScanner
import app.melobox.data.cloud.StoreToScan
import app.melobox.data.db.MeloboxDatabase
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
    /** Stream over mobile data too (on by default: R2 and the drives cost nothing to download from). */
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
 * The cloud half of the library: scanning the connected collections' storages and streaming
 * from them. Holds the collections and the streaming settings in memory, because the player asks
 * for them on its loader thread.
 */
class CloudLibrary(
    private val context: Context,
    private val db: MeloboxDatabase,
    private val account: CloudAccountStore,
    private val streamSettings: StreamSettings,
    private val http: HttpTransport,
    val scanner: CloudScanner,
    private val playlists: CloudPlaylistSync,
    private val scope: CoroutineScope,
) : StreamHost {
    /** The connected collections; the first is the phone's own. */
    val collections: StateFlow<List<CollectionInvite>> = account.collections.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private fun current(): List<CollectionInvite> = collections.value.ifEmpty { runBlocking { account.current() } }

    // One reader per storage: Google Drive keeps its paths → IDs and the tokens live in it.
    private val readers = HashMap<String, Pair<StorageLink, CloudReader>>()

    /** The reader of storage [id], or null when it isn't connected. */
    @Synchronized
    fun reader(id: String): CloudReader? {
        val link = current().firstNotNullOfOrNull { c -> c.storages.firstOrNull { it.id == id } } ?: return null
        readers[id]?.let { (for_, r) -> if (for_ == link) return r }
        return readerFor(link).also { readers[id] = link to it }
    }

    /** A reader for [link], also one not saved yet (the Cloud screen checks a QR before saving it). */
    fun readerFor(link: StorageLink): CloudReader = when (link) {
        is StorageLink.S3 -> S3Reader(S3Client(link.config, http))
        is StorageLink.Drive -> when (val l = link.link) {
            is DriveLink.YandexDisk -> YandexDiskReader(l, http)
            is DriveLink.GoogleDrive -> GoogleDriveReader(l, http)
            is DriveLink.OneDrive -> OneDriveReader(l, http, onRefresh = { t -> scope.launch { account.replaceRefreshToken(link.id, t) } })
        }
    }
    val stream: StateFlow<StreamConfig?> = streamSettings.config.stateIn(scope, SharingStarted.Eagerly, null)

    private var scanJob: Job? = null

    /** Rescans every storage in the background; a scan already running is not started twice. */
    fun refresh(onlyUnmetered: Boolean = false): Job? {
        if (scanJob?.isActive == true) return scanJob
        if (onlyUnmetered && isMetered()) return null
        return scope.launch(Dispatchers.IO) {
            val cols = account.current()
            // A collection that is gone (e.g. the phone's single storage from before, now part of
            // a collection) leaves no playlists behind.
            db.cloudPlaylistDao().keepOnly(cols.map { it.id })
            if (cols.isEmpty()) return@launch
            // Main storage first: a file in two storages plays from the main one.
            val stores = cols.flatMap { c ->
                ordered(c).mapNotNull { s -> reader(s.id)?.let { StoreToScan(s.id, c.id, Bucket(it)) } }
            }
            // Errors end up in scanner.state, which the Cloud screen shows.
            val report = runCatching { scanner.scan(stores) }.getOrNull() ?: return@launch
            // After the scan, so the songs find their tracks. A failure keeps the old playlists.
            for (c in cols) {
                val main = ordered(c).first()
                if (main.id in report.failed) continue
                val r = reader(main.id) ?: continue
                runCatching { playlists.sync(c.id, Bucket(r), ordered(c).map { it.id }) }
            }
        }.also { scanJob = it }
    }

    private fun ordered(c: CollectionInvite): List<StorageLink> {
        val main = c.storages.firstOrNull { it.id == c.main } ?: return c.storages
        return listOf(main) + (c.storages - main)
    }

    /**
     * Connects a scanned QR (or adds the rest of a collection) and scans. Storages that moved
     * here from another collection lose their tracks there; the scan takes them over by path.
     */
    suspend fun add(invite: CollectionInvite) {
        forget(account.add(invite))
        // A scan already running knows only the old storages: start over with the new list.
        scanJob?.cancel()
        refresh()
    }

    /** Disconnects a collection. Its tracks stay in the database (with favorites) but are hidden. */
    suspend fun remove(collection: String) {
        scanJob?.cancel()
        forget(account.remove(collection))
        // They belong to that collection; connecting it again reads its collection.json anew.
        db.cloudPlaylistDao().clear(collection)
    }

    private suspend fun forget(stores: Set<String>) {
        for (s in stores) {
            db.trackDao().setUnavailableByCloudPrefix("$s/")
            // A later connection reads every object again and brings the same tracks back.
            db.cloudObjectDao().deleteByPrefix("$s/")
        }
        synchronized(this) { stores.forEach { readers.remove(it) } }
    }

    suspend fun updateStream(transform: (StreamConfig) -> StreamConfig) = streamSettings.update(transform)

    // StreamHost: called by the player on its loading thread.

    override fun cloudSource(key: String): CloudSource? {
        var store = CloudKeys.store(key)
        var path = CloudKeys.key(key)
        if (reader(store) == null) {
            // A queue saved before storages had codes holds bare paths: find the storage that has it.
            val ids = current().flatMap { c -> c.storages.map { it.id } }
            val found = db.cloudObjectDao().knownKeys(ids.map { CloudKeys.of(it, key) }).firstOrNull() ?: return null
            store = CloudKeys.store(found)
            path = key
        }
        val t = reader(store)?.streamTarget(path) ?: return null
        return CloudSource(t.url, t.headers)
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

    private class Bucket(private val reader: CloudReader) : CloudBucket {
        override suspend fun listAll(): List<S3Object> = reader.listAll()
        override suspend fun getRange(key: String, start: Long, endInclusive: Long) = reader.getRange(key, start, endInclusive)
    }
}
