package app.melobox.ui

import android.content.Intent
import app.melobox.AppContainer
import app.melobox.BuildConfig
import app.melobox.player.sound.BuiltInPresets
import app.melobox.player.sound.EqParams
import app.melobox.ui.common.toPlayItems
import app.melobox.ui.theme.Skin
import app.melobox.ui.theme.ThemeMode
import app.melobox.ui.theme.Visualization
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Demo build only (store and website screenshots): `adb shell am start -n app.melobox.demo/app.melobox.MainActivity
 * --es shot player --es theme dark` opens a screen of the generated demo library. HyperOS forbids
 * injecting taps, so the app drives itself. Does nothing in other builds.
 */
object DemoShots {
    /** Screen to show: library, tracks, album, player, sound, downloads, radio, catalogs, viz. */
    val request = MutableStateFlow<String?>(null)

    /** The Sound screen scrolls down to the equalizer bands. */
    val scrollToEq = MutableStateFlow(false)

    /** Library tab the next shot wants (0 albums, 1 tracks). */
    val libraryTab = MutableStateFlow<Int?>(null)

    /** Wave tab (0 radio, 1 catalogs) and the genre chip to select there (`--es tag ambient`). */
    val exploreTab = MutableStateFlow<Pair<Int, String?>?>(null)

    /** The player picture shows this effect instead of the cover (`--es viz FERRO`). */
    val effect = MutableStateFlow<Visualization?>(null)

    fun handle(intent: Intent?, container: AppContainer) {
        if (!BuildConfig.DEMO_LIBRARY) return
        val shot = intent?.getStringExtra("shot") ?: return
        val tag = intent.getStringExtra("tag")
        val viz = intent.getStringExtra("viz")?.let { v -> Visualization.entries.firstOrNull { it.name == v } }
        val theme = when (intent.getStringExtra("theme")) {
            "light" -> ThemeMode.LIGHT
            else -> ThemeMode.DARK
        }
        container.appScope.launch {
            container.appearanceSettings.update { it.copy(themeMode = theme, skin = Skin.INDIGO, glass = intent.getBooleanExtra("glass", true)) }
            container.librarySettings.markFolderSetupDone()
            if (container.database.trackDao().observeCount().first() == 0) {
                container.libraryRefresher.rescan()
                // The first scan of the demo folder: give it a moment before navigating.
                repeat(40) { if (container.database.trackDao().observeCount().first() > 0) return@repeat; delay(250) }
            }
            seedOnce(container)
            // Something plays in every shot (the mini player is part of the look); the player shot plays for real.
            val plays = shot == "player" || shot == "viz"
            if (plays || container.player.state.value.trackId == null) startInk(container, playing = plays)
            pendingTag = tag
            effect.value = viz
            request.value = shot
        }
    }

    private var pendingTag: String? = null

    /** A lived-in library: some likes, two playlists, the equalizer on. Runs once (while no playlists exist). */
    private suspend fun seedOnce(container: AppContainer) {
        val db = container.database
        val ru = java.util.Locale.getDefault().language == "ru"
        val existing = db.playlistDao().observePlaylists().first()
        if (existing.isNotEmpty()) {
            // Shots in another language: the playlist names follow it.
            val names = if (ru) listOf("Вечер", "В дорогу") else listOf("Evening", "Road trip")
            existing.sortedBy { it.id }.take(2).forEachIndexed { i, p -> db.playlistDao().rename(p.id, names[i], System.currentTimeMillis()) }
            return
        }
        val all = db.trackDao().observeAll().first()
        if (all.isEmpty()) return
        val now = System.currentTimeMillis()
        val byTitle = all.associateBy { it.title }
        listOf("Ink", "Low Tide", "Маяк", "Night Ferry", "Afterglow", "Вода", "Неон").forEachIndexed { i, t ->
            byTitle[t]?.let { db.userDataDao().setFavorite(it.id, true, now + i) }
        }
        val evening = db.playlistDao().create(if (ru) "Вечер" else "Evening", now)
        db.playlistDao().addTracks(evening, listOf("Glass Coast", "Ink", "Вода", "Afterglow", "Тишина", "Harbor Lights").mapNotNull { byTitle[it]?.id }, now)
        val road = db.playlistDao().create(if (ru) "В дорогу" else "Road trip", now + 1)
        db.playlistDao().addTracks(road, listOf("Signal Fires", "Метро", "Night Ferry", "Dusk Mode", "Девятый этаж", "Крыши", "Crossing", "Fold").mapNotNull { byTitle[it]?.id }, now + 1)
        val electronic = BuiltInPresets.all.first { it.id == "electronic" }
        container.soundSettings.update { it.copy(eq = EqParams(enabled = true, bands = electronic.bands, preampDb = -4f), presetId = "electronic") }
    }

    /** Paper Moons from "Ink", a minute in: the track the prototype shows playing. */
    private suspend fun startInk(container: AppContainer, playing: Boolean) {
        val all = container.database.trackDao().observeAll().first()
        val ink = all.firstOrNull { it.title == "Ink" } ?: return
        val album = all.filter { it.albumKey == ink.albumKey }.sortedBy { it.trackNumber ?: 0 }
        container.player.play(album.toPlayItems(), album.indexOf(ink))
        delay(600)
        container.player.seekTo(72_000)
        if (!playing) container.player.togglePlay()
    }

    /** Applied by the main screen. */
    suspend fun navigate(shot: String, nav: Navigator, container: AppContainer) {
        when (shot) {
            "library" -> { nav.switchTo(Route.Library); libraryTab.value = 0 }
            "tracks" -> { nav.switchTo(Route.Library); libraryTab.value = 1 }
            "playlists" -> { nav.switchTo(Route.Library); libraryTab.value = 3 }
            "album" -> {
                val ink = container.database.trackDao().observeAll().first().firstOrNull { it.title == "Ink" } ?: return
                nav.switchTo(Route.Library)
                nav.push(Route.Album(ink.albumArtistKey, ink.albumKey ?: return))
            }
            "player", "viz" -> { nav.switchTo(Route.Library); nav.push(Route.Player) }
            "radio" -> { nav.switchTo(Route.Explore); exploreTab.value = 0 to pendingTag }
            "catalogs" -> { nav.switchTo(Route.Explore); exploreTab.value = 1 to pendingTag }
            "sound" -> { nav.switchTo(Route.Settings); nav.push(Route.Sound) }
            "eq" -> { nav.switchTo(Route.Settings); nav.push(Route.Sound); scrollToEq.value = true }
            "downloads" -> nav.switchTo(Route.Downloads)
            "explore" -> nav.switchTo(Route.Explore)
        }
    }
}
