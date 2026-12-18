package app.melobox.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList

sealed interface Route {
    data object Library : Route
    data object Explore : Route
    data object Downloads : Route
    data object Settings : Route
    data object Folders : Route
    data object Sound : Route
    data object Cloud : Route
    data object Storage : Route
    data object Support : Route
    data object Player : Route
    data class Album(val artistKey: String?, val albumKey: String) : Route
    data class Artist(val key: String, val name: String) : Route
    /** A user playlist, or Favorites when [id] is FAVORITES_PLAYLIST_ID. */
    data class Playlist(val id: Long) : Route
    /** A read-only playlist from Melobox/collection.json in the cloud. */
    data class CloudPlaylist(val id: Long) : Route
    /** An album in a free-licence catalog ("jamendo:…", "archive:…"). */
    data class CatalogAlbum(val id: String, val title: String) : Route

    companion object {
        /** Destinations of the bottom bar; switching between them resets the back stack. */
        val TOP_LEVEL = listOf(Library, Explore, Downloads, Settings)
    }
}

/** A minimal back stack that survives rotation and process death. */
class Navigator(private val stack: SnapshotStateList<Route>) {
    val current: Route get() = stack.last()
    val topLevel: Route get() = stack.first()

    /** One key per back-stack entry: a screen's saved state (tab, scroll) lives under it until it is popped. */
    val keys: List<String> get() = stack.mapIndexed { i, r -> "$i$SEP${encode(r)}" }

    fun push(route: Route) {
        if (current != route) stack.add(route)
    }

    fun switchTo(top: Route) {
        stack.clear()
        stack.add(top)
    }

    /** Returns false when there is nothing to go back to and the app should close. */
    fun pop(): Boolean = when {
        stack.size > 1 -> { stack.removeAt(stack.lastIndex); true }
        current != Route.Library -> { switchTo(Route.Library); true }
        else -> false
    }
}

private const val SEP = '\u001F'

private fun encode(r: Route): String = when (r) {
    Route.Library -> "library"
    Route.Explore -> "explore"
    Route.Downloads -> "downloads"
    Route.Settings -> "settings"
    Route.Folders -> "folders"
    Route.Sound -> "sound"
    Route.Cloud -> "cloud"
    Route.Storage -> "storage"
    Route.Support -> "support"
    Route.Player -> "player"
    is Route.Album -> listOf("album", r.artistKey?.let { "+$it" } ?: "-", r.albumKey).joinToString(SEP.toString())
    is Route.Artist -> listOf("artist", r.key, r.name).joinToString(SEP.toString())
    is Route.Playlist -> "playlist$SEP${r.id}"
    is Route.CloudPlaylist -> "cloudpl$SEP${r.id}"
    is Route.CatalogAlbum -> listOf("catalbum", r.id, r.title).joinToString(SEP.toString())
}

private fun decode(s: String): Route {
    val p = s.split(SEP)
    return when (p[0]) {
        "explore" -> Route.Explore
        "downloads" -> Route.Downloads
        "settings" -> Route.Settings
        "folders" -> Route.Folders
        "sound" -> Route.Sound
        "cloud" -> Route.Cloud
        "storage" -> Route.Storage
        "support" -> Route.Support
        "player" -> Route.Player
        "album" -> Route.Album(p[1].takeIf { it.startsWith("+") }?.substring(1), p[2])
        "artist" -> Route.Artist(p[1], p[2])
        "playlist" -> Route.Playlist(p[1].toLong())
        "cloudpl" -> Route.CloudPlaylist(p[1].toLong())
        "catalbum" -> Route.CatalogAlbum(p[1], p.getOrElse(2) { "" })
        else -> Route.Library
    }
}

@Composable
fun rememberNavigator(): Navigator {
    val stack = rememberSaveable(
        saver = listSaver(
            save = { list -> list.map(::encode) },
            restore = { saved -> mutableStateListOf<Route>().apply { addAll(saved.map(::decode)) } },
        ),
    ) { mutableStateListOf<Route>(Route.Library) }
    return Navigator(stack)
}
