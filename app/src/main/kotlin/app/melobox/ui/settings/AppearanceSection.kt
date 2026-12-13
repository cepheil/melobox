package app.melobox.ui.settings

import app.melobox.ui.player.vizName
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.ui.theme.Appearance
import app.melobox.ui.theme.Skin
import app.melobox.ui.theme.ThemeMode
import app.melobox.ui.theme.dynamicColorAvailable
import kotlinx.coroutines.launch

private val skinSwatches = listOf(
    Skin.INDIGO to Color(0xFF4757B8),
    Skin.TEAL to Color(0xFF006A60),
    Skin.AMBER to Color(0xFF7D5800),
    Skin.ROSE to Color(0xFFA03F5E),
    Skin.GRAPHITE to Color(0xFF4A4B52),
)

@Composable
private fun skinName(s: Skin) = stringResource(
    when (s) {
        Skin.DYNAMIC -> R.string.skin_dynamic
        Skin.INDIGO -> R.string.skin_indigo
        Skin.TEAL -> R.string.skin_teal
        Skin.AMBER -> R.string.skin_amber
        Skin.ROSE -> R.string.skin_rose
        Skin.GRAPHITE -> R.string.skin_graphite
    },
)

/** Settings → Appearance: theme, color skin, pure black, bottom bar, album view. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceSection(container: AppContainer) {
    val settings = container.appearanceSettings
    val a by container.appearance.collectAsState()
    val scope = rememberCoroutineScope()
    val current = a ?: return
    fun update(t: (Appearance) -> Appearance) = scope.launch { settings.update(t) }

    Column {
        Text(
            stringResource(R.string.settings_appearance),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
        )
        Label(R.drawable.ic_contrast, stringResource(R.string.theme))
        val modes = listOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp)) {
            modes.forEachIndexed { i, (mode, label) ->
                SegmentedButton(
                    selected = current.themeMode == mode,
                    onClick = { update { it.copy(themeMode = mode) } },
                    shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                    icon = {},
                ) { Text(stringResource(label), maxLines = 1) }
            }
        }

        Label(R.drawable.ic_palette, stringResource(R.string.skin))
        val effective = if (current.skin == Skin.DYNAMIC && !dynamicColorAvailable) Skin.INDIGO else current.skin
        Row(Modifier.padding(start = 56.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (dynamicColorAvailable) {
                Swatch(
                    Brush.sweepGradient(listOf(Color(0xFF3B6939), Color(0xFFA1D39A), Color(0xFFD4E8CF), Color(0xFF235024), Color(0xFF3B6939))),
                    selected = effective == Skin.DYNAMIC,
                ) { update { it.copy(skin = Skin.DYNAMIC) } }
            }
            skinSwatches.forEach { (skin, color) ->
                Swatch(Brush.linearGradient(listOf(color, color)), selected = effective == skin) { update { it.copy(skin = skin) } }
            }
        }
        Text(
            skinName(effective),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 56.dp, top = 6.dp),
        )

        ToggleRow(R.drawable.ic_contrast, stringResource(R.string.pure_black), stringResource(R.string.pure_black_sub), current.pureBlack) {
            update { it.copy(pureBlack = !it.pureBlack) }
        }
        ToggleRow(R.drawable.ic_layers, stringResource(R.string.glass), stringResource(R.string.glass_sub), current.glass) {
            update { it.copy(glass = !it.glass) }
        }
        // ✦ in the player's corner does the same; here for finding it and for "off".
        Row(
            Modifier.fillMaxWidth().clickable { update { it.copy(visualization = it.visualization.next()) } }.heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(painterResource(R.drawable.ic_sparkle), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.set_viz), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.set_viz_sub, stringResource(vizName(current.visualization))), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ToggleRow(R.drawable.ic_navbar, stringResource(R.string.bottom_nav), stringResource(R.string.bottom_nav_sub), current.bottomNav) {
            update { it.copy(bottomNav = !it.bottomNav) }
        }
        ToggleRow(R.drawable.ic_view_grid, stringResource(R.string.albums_view), stringResource(R.string.albums_view_sub), current.albumsAsGrid) {
            update { it.copy(albumsAsGrid = !it.albumsAsGrid) }
        }
    }
}

@Composable
private fun Label(icon: Int, text: String) {
    Row(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
    }
}

@Composable
private fun Swatch(brush: Brush, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(brush)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Text("✓", color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ToggleRow(icon: Int, title: String, subtitle: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}
