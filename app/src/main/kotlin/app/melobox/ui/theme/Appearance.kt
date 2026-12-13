package app.melobox.ui.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Color skins. DYNAMIC takes colors from the wallpaper (Android 12+), else falls back to INDIGO. */
enum class Skin { DYNAMIC, INDIGO, TEAL, AMBER, ROSE, GRAPHITE }

/** The player's picture when there is no cover; ✦ in its corner steps through them, OFF included. */
enum class Visualization {
    SCOPE, LAVA, FERRO, INK, AURORA, RIPPLES, SAND, OFF;

    fun next(): Visualization = entries[(ordinal + 1) % entries.size]
}

data class Appearance(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val skin: Skin = Skin.DYNAMIC,
    /** Pure black backgrounds in the dark theme, for OLED screens. */
    val pureBlack: Boolean = false,
    val bottomNav: Boolean = true,
    val albumsAsGrid: Boolean = true,
    /** Frosted-glass mini player and bottom bar over scrolling content (real blur on Android 12+). */
    val glass: Boolean = false,
    val visualization: Visualization = Visualization.SCOPE,
)

private val Context.appearanceDataStore: DataStore<Preferences> by preferencesDataStore(name = "appearance")

class AppearanceSettings(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.appearanceDataStore)

    val appearance: Flow<Appearance> = store.data.map(::read)

    suspend fun update(transform: (Appearance) -> Appearance) {
        store.edit { p ->
            val n = transform(read(p))
            p[THEME] = n.themeMode.name
            p[SKIN] = n.skin.name
            p[PURE_BLACK] = n.pureBlack
            p[BOTTOM_NAV] = n.bottomNav
            p[ALBUMS_GRID] = n.albumsAsGrid
            p[GLASS] = n.glass
            p[VIZ] = n.visualization.name
        }
    }

    private fun read(p: Preferences): Appearance {
        val d = Appearance()
        return Appearance(
            themeMode = p[THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            skin = p[SKIN]?.let { runCatching { Skin.valueOf(it) }.getOrNull() } ?: d.skin,
            pureBlack = p[PURE_BLACK] ?: d.pureBlack,
            bottomNav = p[BOTTOM_NAV] ?: d.bottomNav,
            albumsAsGrid = p[ALBUMS_GRID] ?: d.albumsAsGrid,
            glass = p[GLASS] ?: d.glass,
            visualization = p[VIZ]?.let { runCatching { Visualization.valueOf(it) }.getOrNull() } ?: d.visualization,
        )
    }

    private companion object {
        val THEME = stringPreferencesKey("theme_mode")
        val SKIN = stringPreferencesKey("skin")
        val PURE_BLACK = booleanPreferencesKey("pure_black")
        val BOTTOM_NAV = booleanPreferencesKey("bottom_nav")
        val ALBUMS_GRID = booleanPreferencesKey("albums_grid")
        val GLASS = booleanPreferencesKey("glass")
        val VIZ = stringPreferencesKey("visualization")
    }
}
