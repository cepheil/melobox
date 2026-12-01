package app.melobox

import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat
import android.content.IntentFilter
import android.content.Intent
import android.content.Context
import android.content.BroadcastReceiver
import android.app.Application
import app.melobox.player.FavoritesBridge
import app.melobox.player.PlayerHost
import app.melobox.player.StreamHost
import app.melobox.data.StoragePaths
import app.melobox.ui.common.Artwork
import java.io.File

class MeloboxApp : Application(), PlayerHost {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Artwork.storedDir = File(noBackupFilesDir, StoragePaths.ARTWORK_DIR)
        // Catch up with the bucket on start, but don't spend mobile data on it unasked.
        container.cloud.refresh(onlyUnmetered = true)
        container.musicStorage.refreshMissing()
        container.followMissingFiles()
        watchStorage()
    }

    /**
     * A card inserted or pulled: re-check which downloads are reachable, and let a queue that
     * waits for the card carry on. System broadcasts reach a not-exported receiver.
     */
    private fun watchStorage() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(this, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                container.musicStorage.refreshMissing()
                if (intent.action == Intent.ACTION_MEDIA_MOUNTED) container.appScope.launch { container.downloads.schedule() }
            }
        }, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override val streams: StreamHost get() = container.cloud

    /** Lets the playback service like tracks (notification heart) without knowing the database. */
    override val favorites: FavoritesBridge by lazy {
        object : FavoritesBridge {
            private val dao get() = container.database.userDataDao()
            override fun isFavorite(trackId: Long) = dao.observeIsFavorite(trackId)
            override suspend fun setFavorite(trackId: Long, favorite: Boolean) =
                dao.setFavorite(trackId, favorite, System.currentTimeMillis())
        }
    }
}
