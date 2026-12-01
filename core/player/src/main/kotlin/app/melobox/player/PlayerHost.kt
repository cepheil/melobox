package app.melobox.player

import kotlinx.coroutines.flow.Flow

/**
 * What the playback service needs from the app without depending on its database:
 * the Application implements [PlayerHost], the service finds it via `application`.
 */
interface FavoritesBridge {
    fun isFavorite(trackId: Long): Flow<Boolean>
    suspend fun setFavorite(trackId: Long, favorite: Boolean)
}

interface PlayerHost {
    val favorites: FavoritesBridge

    /** Null in an app without cloud support: cloud tracks then fail to open. */
    val streams: StreamHost? get() = null
}
