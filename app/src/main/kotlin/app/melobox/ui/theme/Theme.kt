package app.melobox.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Whether the app is dark right now, resolving "as in system". */
@Composable
fun Appearance.isDark(): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

val dynamicColorAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
fun MeloboxTheme(
    appearance: Appearance = Appearance(),
    content: @Composable () -> Unit,
) {
    val dark = appearance.isDark()
    val context = LocalContext.current
    // Wallpaper colors exist only on Android 12+; older devices get Indigo instead.
    var scheme = if (appearance.skin == Skin.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        skinScheme(if (appearance.skin == Skin.DYNAMIC) Skin.INDIGO else appearance.skin, dark)
    }
    if (dark && appearance.pureBlack) scheme = scheme.pureBlack()
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Key roles of each skin, from the UI prototype; the rest are Material 3 baseline neutrals. */
private fun skinScheme(skin: Skin, dark: Boolean): ColorScheme {
    // primary, onPrimary, primaryContainer, onPrimaryContainer, secondaryContainer, onSecondaryContainer
    val c: List<Long> = when (skin) {
        Skin.TEAL -> if (dark) listOf(0xFF82D5C7, 0xFF003731, 0xFF005048, 0xFF9EF2E3, 0xFF334B47, 0xFFCCE8E2)
        else listOf(0xFF006A60, 0xFFFFFFFF, 0xFF9EF2E3, 0xFF00201C, 0xFFCCE8E2, 0xFF05201C)
        Skin.AMBER -> if (dark) listOf(0xFFF8BD48, 0xFF422C00, 0xFF5F4100, 0xFFFFDEA6, 0xFF554529, 0xFFF6E0BB)
        else listOf(0xFF7D5800, 0xFFFFFFFF, 0xFFFFDEA6, 0xFF271900, 0xFFF6E0BB, 0xFF261904)
        Skin.ROSE -> if (dark) listOf(0xFFFFB1C5, 0xFF620F30, 0xFF822746, 0xFFFFD9E1, 0xFF5A3F46, 0xFFF2DDE2)
        else listOf(0xFFA03F5E, 0xFFFFFFFF, 0xFFFFD9E1, 0xFF3F001B, 0xFFF2DDE2, 0xFF29151B)
        Skin.GRAPHITE -> if (dark) listOf(0xFFC8C8D0, 0xFF2F3036, 0xFF46474D, 0xFFE3E2EA, 0xFF46464C, 0xFFE3E2E8)
        else listOf(0xFF4A4B52, 0xFFFFFFFF, 0xFFE0E0E6, 0xFF1A1B20, 0xFFE3E2E8, 0xFF1B1B20)
        else -> if (dark) listOf(0xFFBAC3FF, 0xFF132578, 0xFF2E3F9E, 0xFFDEE0FF, 0xFF444559, 0xFFE1E0F9)
        else listOf(0xFF4757B8, 0xFFFFFFFF, 0xFFDEE0FF, 0xFF00105C, 0xFFE1E0F9, 0xFF191A2C)
    }
    val k = c.map(::Color)
    return if (dark) {
        darkColorScheme(primary = k[0], onPrimary = k[1], primaryContainer = k[2], onPrimaryContainer = k[3], secondaryContainer = k[4], onSecondaryContainer = k[5])
    } else {
        lightColorScheme(primary = k[0], onPrimary = k[1], primaryContainer = k[2], onPrimaryContainer = k[3], secondaryContainer = k[4], onSecondaryContainer = k[5])
    }
}

/** OLED: black backgrounds, containers just above black so cards and bars still read. */
private fun ColorScheme.pureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0B0B0D),
    surfaceContainer = Color(0xFF111114),
    surfaceContainerHigh = Color(0xFF17171B),
    surfaceContainerHighest = Color(0xFF1E1E23),
)
