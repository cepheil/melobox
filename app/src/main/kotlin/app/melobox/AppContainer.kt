package app.melobox

import app.melobox.catalog.Catalogs
import app.melobox.catalog.CatalogSettings
import app.melobox.radio.RadioSettings
import app.melobox.radio.RadioCatalog
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.combine
import app.melobox.data.Duplicates
import app.melobox.update.UpdateChecker
import app.melobox.data.mediastore.ScanRules
import kotlinx.coroutines.withContext
import app.melobox.player.CloudUri
import android.os.Looper
import android.os.Handler
import app.melobox.storage.LibraryMover
import app.melobox.storage.MusicStorage
import app.melobox.player.StreamCache
import app.melobox.model.TrackSource
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import app.melobox.download.DownloadManager
import app.melobox.download.DownloadSettings
import android.content.Context
import app.melobox.cloud.OkHttpTransport
import app.melobox.data.StoragePaths
import app.melobox.data.cloud.ArtworkStore
import app.melobox.data.cloud.CloudAccountStore
import app.melobox.data.cloud.CloudPlaylistSync
import app.melobox.data.cloud.CloudScanner
import java.io.File
import app.melobox.data.db.MeloboxDatabase
import app.melobox.data.mediastore.AndroidMediaStoreSource
import app.melobox.data.mediastore.LibraryRefresher
import app.melobox.data.mediastore.LibrarySettings
import app.melobox.data.mediastore.MediaStoreSync
import app.melobox.data.mediastore.MediaStoreWatcher
import app.melobox.player.PlayerConnection
import app.melobox.player.sound.SoundSettings
import app.melobox.ui.theme.AppearanceSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import app.melobox.player.sound.SoundConfig
import app.melobox.ui.theme.Appearance

/**
 * Manual dependency container (no Hilt: annotation processing slows builds on the dev machine).
 * Long-lived singletons are created here lazily and handed to screens and services.
 */
class AppContainer(private val appContext: Context) {
    /** Lives as long as the process; for work that must outlive a screen (rescans). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val database: MeloboxDatabase by lazy { MeloboxDatabase.create(appContext) }
    val librarySettings: LibrarySettings by lazy { LibrarySettings(appContext) }
    private val mediaStoreSync: MediaStoreSync by lazy {
        MediaStoreSync(database, AndroidMediaStoreSource(appContext)) {
            // Files we put in the user's own folder are downloads already: never list them twice.
            // Demo build (store screenshots): only the generated demo library, never the owner's music.
            if (BuildConfig.DEMO_LIBRARY) {
                return@MediaStoreSync librarySettings.current().copy(mode = ScanRules.Mode.ONLY_INCLUDED, included = setOf("Music/MeloboxDemo/"))
            }
            val rules = librarySettings.current()
            musicStorage.safFolder.value?.let { rules.copy(excluded = rules.excluded + it.relativePath) } ?: rules
        }
    }
    val libraryRefresher: LibraryRefresher by lazy { LibraryRefresher(mediaStoreSync, appScope) }
    /** Rescans when MediaStore reports new, changed or deleted audio. */
    val mediaStoreWatcher: MediaStoreWatcher by lazy { MediaStoreWatcher(appContext, libraryRefresher, appScope) }
    val player: PlayerConnection by lazy { PlayerConnection(appContext) }
    val soundSettings: SoundSettings by lazy { SoundSettings(appContext) }
    val sound: StateFlow<SoundConfig?> by lazy { soundSettings.config.stateIn(appScope, SharingStarted.Eagerly, null) }
    val appearanceSettings: AppearanceSettings by lazy { AppearanceSettings(appContext) }

    /**
     * Loaded once and kept: screens read the current value instantly instead of each waiting
     * for its own disk read (which made the Appearance block pop in late). Null until first load.
     */
    val appearance: StateFlow<Appearance?> by lazy { appearanceSettings.appearance.stateIn(appScope, SharingStarted.Eagerly, null) }
    /** The connected R2 bucket; keys encrypted with the Android Keystore. */
    val cloudAccount: CloudAccountStore by lazy { CloudAccountStore(appContext) }
    /** One HTTP client for the whole app: it pools connections. */
    val httpTransport: OkHttpTransport by lazy { OkHttpTransport() }
    val artworkStore: ArtworkStore by lazy {
        ArtworkStore(File(appContext.noBackupFilesDir, StoragePaths.ARTWORK_DIR), database.artworkDao())
    }
    val cloud: CloudLibrary by lazy {
        CloudLibrary(appContext, database, cloudAccount, StreamSettings(appContext), httpTransport, CloudScanner(database, artworkStore), CloudPlaylistSync(database), appScope)
    }
    private val _cachedKeys = MutableStateFlow<Set<String>>(emptySet())
    /** Cloud tracks fully in the stream cache (play offline); see [refreshCachedKeys]. */
    val cachedKeys: StateFlow<Set<String>> = _cachedKeys.asStateFlow()

    fun refreshCachedKeys() {
        appScope.launch(Dispatchers.IO) {
            val sizes = database.trackDao().getBySource(TrackSource.CLOUD)
                .mapNotNull { t -> t.cloudKey?.let { it to (t.sizeBytes ?: 0L) } }.toMap()
            _cachedKeys.value = runCatching { StreamCache.fullyCached(appContext, cloud, sizes) }.getOrDefault(emptySet())
        }
    }

    /** The same track on the phone and in the cloud, listed once (see [Duplicates]). */
    val duplicates: StateFlow<Duplicates> by lazy {
        combine(database.trackDao().observeAll(), librarySettings.duplicates) { tracks, (merge, prefer) ->
            if (merge) Duplicates.find(tracks, prefer) else Duplicates.NONE
        }.flowOn(Dispatchers.Default).stateIn(appScope, SharingStarted.Eagerly, Duplicates.NONE)
    }

    /** Free-licence catalogs (full build only: [Distribution.jamendoClientId] is null in play). */
    val catalogs: Catalogs? by lazy {
        Distribution.jamendoClientId?.let { Catalogs(it, database, artworkStore, CatalogSettings(appContext), appScope) }
    }

    /** Internet radio: the Radio Browser catalogue and the logo setting. */
    val radioCatalog: RadioCatalog by lazy { RadioCatalog() }
    val radioSettings: RadioSettings by lazy { RadioSettings(appContext) }

    /** New releases on GitHub; null in the Play build. */
    val updates: UpdateChecker? by lazy { Distribution.updateRepo?.let { UpdateChecker(appContext, it, BuildConfig.VERSION_NAME) } }

    val musicStorage: MusicStorage by lazy { MusicStorage(appContext, database, appScope) }
    private val mainHandler = Handler(Looper.getMainLooper())
    val libraryMover: LibraryMover by lazy {
        LibraryMover(appContext, database, musicStorage) { id, uri -> mainHandler.post { player.relocate(id, uri) } }
    }

    /**
     * Keeps the player's queue on reachable files: a download whose card was pulled is queued by
     * its cloud URI, and back on the file once the card returns.
     */
    fun followMissingFiles() {
        appScope.launch {
            var before = emptySet<Long>()
            musicStorage.missing.collect { now ->
                val changed = (now - before) + (before - now)
                before = now
                for (id in changed) {
                    val t = withContext(Dispatchers.IO) { database.trackDao().get(id) } ?: continue
                    val uri = if (id in now) t.cloudKey?.let(CloudUri::of) else t.localUri
                    uri?.let { player.relocate(id, it) }
                }
            }
        }
    }

    val downloads: DownloadManager by lazy { DownloadManager(appContext, database, cloud, musicStorage, DownloadSettings(appContext), appScope) }
}
