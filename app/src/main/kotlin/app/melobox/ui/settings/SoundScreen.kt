package app.melobox.ui.settings

import app.melobox.ui.common.scrollEndPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.player.sound.BuiltInPresets
import app.melobox.player.sound.EQ_FREQUENCIES
import app.melobox.player.sound.EQ_MAX_DB
import app.melobox.player.sound.EqPreset
import app.melobox.player.sound.NormLevel
import app.melobox.player.sound.NormMode
import app.melobox.player.sound.SoundConfig
import app.melobox.player.sound.SoundChain
import java.util.UUID
import kotlinx.coroutines.launch

@Composable
fun presetName(id: String): String = when (id) {
    "flat" -> stringResource(R.string.preset_flat)
    "bass" -> stringResource(R.string.preset_bass)
    "vocal" -> stringResource(R.string.preset_vocal)
    "treble" -> stringResource(R.string.preset_treble)
    "loudness" -> stringResource(R.string.preset_loudness)
    "rock" -> stringResource(R.string.preset_rock)
    "pop" -> stringResource(R.string.preset_pop)
    "jazz" -> stringResource(R.string.preset_jazz)
    "classical" -> stringResource(R.string.preset_classical)
    "electronic" -> stringResource(R.string.preset_electronic)
    "hiphop" -> stringResource(R.string.preset_hiphop)
    else -> id
}

/** Display name of whatever is selected: a built-in, a user preset, or "Custom". */
@Composable
fun currentPresetName(c: SoundConfig): String {
    val id = c.presetId ?: return stringResource(R.string.preset_custom)
    return c.userPresets.firstOrNull { it.id == id }?.name ?: presetName(id)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SoundScreen(container: AppContainer, onBack: () -> Unit) {
    val settings = container.soundSettings
    val config by container.sound.collectAsState()
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val c = config ?: return

    fun update(t: (SoundConfig) -> SoundConfig) = scope.launch { settings.update(t) }
    fun apply(p: EqPreset) = update { it.copy(eq = it.eq.copy(enabled = true, bands = p.bands, preampDb = p.preampDb), presetId = p.id) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.sound_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cd_back)) }
            },
        )
        val scroll = rememberScrollState()
        // Demo build: the "eq" screenshot shows the equalizer bands, further down.
        LaunchedEffect(Unit) {
            app.melobox.ui.DemoShots.scrollToEq.collect { if (it) { kotlinx.coroutines.delay(400); scroll.scrollTo(scroll.maxValue); app.melobox.ui.DemoShots.scrollToEq.value = false } }
        }
        Column(Modifier.verticalScroll(scroll).padding(bottom = scrollEndPadding())) {
            Section(stringResource(R.string.norm_title))
            val modes = listOf(NormMode.AUTO to R.string.norm_auto, NormMode.ALBUM to R.string.norm_album, NormMode.TRACK to R.string.norm_track, NormMode.OFF to R.string.norm_off)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                modes.forEachIndexed { i, (mode, label) ->
                    SegmentedButton(
                        selected = c.normMode == mode,
                        onClick = { update { it.copy(normMode = mode) } },
                        shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                    icon = {},
                    ) { Text(stringResource(label), maxLines = 1) }
                }
            }
            Hint(
                stringResource(
                    when (c.normMode) {
                        NormMode.AUTO -> R.string.norm_hint_auto
                        NormMode.ALBUM -> R.string.norm_hint_album
                        NormMode.TRACK -> R.string.norm_hint_track
                        NormMode.OFF -> R.string.norm_hint_off
                    },
                ),
            )
            if (c.normMode != NormMode.OFF) {
                Section(stringResource(R.string.level_title))
                val levels = listOf(NormLevel.LOUD to R.string.level_loud, NormLevel.NORMAL to R.string.level_normal, NormLevel.QUIET to R.string.level_quiet)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    levels.forEachIndexed { i, (level, label) ->
                        SegmentedButton(
                            selected = c.normLevel == level,
                            onClick = { update { it.copy(normLevel = level) } },
                            shape = SegmentedButtonDefaults.itemShape(i, levels.size),
                    icon = {},
                        ) { Text(stringResource(label)) }
                    }
                }
                Hint(stringResource(R.string.level_hint))
                Hint(stringResource(R.string.norm_tags_note))
            }

            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.eq_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(checked = c.eq.enabled, onCheckedChange = { on -> update { it.copy(eq = it.eq.copy(enabled = on)) } })
            }

            if (c.userPresets.isNotEmpty() || c.presetId == null) {
                Hint(stringResource(R.string.my_presets))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (c.presetId == null) FilterChip(selected = true, onClick = {}, label = { Text(stringResource(R.string.preset_custom)) })
                    // Applying is a tap; deleting the selected one is the button under the editor.
                    c.userPresets.forEach { p ->
                        FilterChip(selected = c.presetId == p.id, onClick = { apply(p) }, label = { Text(p.name.orEmpty()) })
                    }
                }
            }
            Hint(stringResource(R.string.built_in_presets))
            FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BuiltInPresets.all.forEach { p ->
                    FilterChip(selected = c.presetId == p.id, onClick = { apply(p) }, label = { Text(presetName(p.id)) })
                }
            }

            EqEditor(
                config = c,
                onBand = { i, v -> update { it.copy(eq = it.eq.copy(enabled = true, bands = it.eq.bands.toMutableList().also { b -> b[i] = v }), presetId = null) } },
                onPreamp = { v -> update { it.copy(eq = it.eq.copy(enabled = true, preampDb = v), presetId = null) } },
            )

            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { saving = true }) { Text(stringResource(R.string.save_as)) }
                val selectedUser = c.userPresets.firstOrNull { it.id == c.presetId }
                if (selectedUser != null) {
                    TextButton(onClick = {
                        update { s -> s.copy(userPresets = s.userPresets.filterNot { it.id == selectedUser.id }, presetId = null) }
                    }) { Text(stringResource(R.string.delete_preset, selectedUser.name.orEmpty())) }
                }
            }
        }
    }

    if (saving) {
        SavePresetDialog(
            initial = c.userPresets.firstOrNull { it.id == c.presetId }?.name.orEmpty(),
            onDismiss = { saving = false },
            onSave = { name ->
                saving = false
                update { s ->
                    // Saving under an existing name overwrites that preset.
                    val existing = s.userPresets.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    val preset = EqPreset(existing?.id ?: "u" + UUID.randomUUID().toString().take(8), name, s.eq.bands, s.eq.preampDb)
                    s.copy(userPresets = s.userPresets.filterNot { it.id == preset.id } + preset, presetId = preset.id)
                }
            },
        )
    }
}

@Composable
private fun EqEditor(config: SoundConfig, onBand: (Int, Float) -> Unit, onPreamp: (Float) -> Unit) {
    val eq = config.eq
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(16.dp).graphicsLayer { alpha = if (eq.enabled) 1f else 0.5f },
    ) {
        Column(Modifier.padding(vertical = 12.dp, horizontal = 8.dp)) {
            ResponseCurve(eq.bands, eq.preampDb)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                EQ_FREQUENCIES.forEachIndexed { i, f ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(formatDb(eq.bands[i], decimals = 0), style = MaterialTheme.typography.labelSmall)
                        VerticalSlider(eq.bands[i], onChange = { v -> if (v != eq.bands[i]) onBand(i, v) })
                        Text(if (f >= 1000) "${(f / 1000).toInt()}k" else f.toInt().toString(), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(stringResource(R.string.preamp), style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = eq.preampDb,
                    onValueChange = { v -> val r = Math.round(v).toFloat(); if (r != eq.preampDb) onPreamp(r) },
                    valueRange = -EQ_MAX_DB..6f,
                    steps = 17,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(formatDb(eq.preampDb, decimals = 0) + " dB", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(48.dp))
            }
        }
    }
}

/** A Material slider turned 90°: up is louder. Snaps to whole dB. */
@Composable
private fun VerticalSlider(value: Float, onChange: (Float) -> Unit) {
    Slider(
        value = value,
        onValueChange = { onChange(Math.round(it).toFloat()) },
        valueRange = -EQ_MAX_DB..EQ_MAX_DB,
        modifier = Modifier
            .width(30.dp)
            .height(170.dp)
            .graphicsLayer {
                rotationZ = 270f
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(
                    Constraints(
                        minWidth = constraints.minHeight,
                        maxWidth = constraints.maxHeight,
                        minHeight = constraints.minWidth,
                        maxHeight = constraints.maxWidth,
                    ),
                )
                layout(placeable.height, placeable.width) { placeable.place(-placeable.width, 0) }
            },
    )
}

/** The actual filter response (same math as playback), not just lines between sliders. */
@Composable
private fun ResponseCurve(bands: List<Float>, preampDb: Float) {
    val color = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val points = remember(bands, preampDb) {
        val chain = SoundChain(48_000, 1).apply { update(app.melobox.player.sound.EqParams(true, bands, preampDb)) }
        // 120 points spaced logarithmically from 20 Hz to 20 kHz.
        List(120) { i -> chain.responseDb(20f * Math.pow(1000.0, i / 119.0).toFloat()) }
    }
    Canvas(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 8.dp)) {
        val mid = size.height / 2
        drawLine(grid, Offset(0f, mid), Offset(size.width, mid), strokeWidth = 1.dp.toPx())
        val path = Path()
        points.forEachIndexed { i, db ->
            val x = size.width * i / (points.size - 1)
            val y = mid - (db.coerceIn(-18f, 18f) / 18f) * mid
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.5.dp.toPx()))
    }
}

@Composable
private fun SavePresetDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_as)) },
        text = {
            OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, label = { Text(stringResource(R.string.preset_name)) }, singleLine = true)
        },
        confirmButton = { TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Section(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp))
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

fun formatDb(db: Float, decimals: Int = 1): String =
    (if (db > 0) "+" else "") + String.format(java.util.Locale.getDefault(), "%.${decimals}f", db)
