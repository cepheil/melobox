package app.melobox.ui.player

import androidx.compose.runtime.rememberCoroutineScope
import app.melobox.ui.theme.Visualization
import app.melobox.ui.settings.currentPresetName
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.player.PlayerUiState
import app.melobox.ui.common.Cover
import app.melobox.ui.common.formatDuration
import app.melobox.ui.explore.StarYellow
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Red "live" dot of the radio player and mini player. */
val LiveRed = Color(0xFFE5466B)

/**
 * The player while a station plays: live, so no seek bar but "● On air · time listened"; what is
 * on air comes from the stream (ICY) when the station sends it; ☆ instead of the hearts; previous
 * and next switch stations of the list it was started from.
 */
@Composable
fun RadioPlayerScreen(container: AppContainer, state: PlayerUiState, onClose: () -> Unit, onOpenSound: () -> Unit) {
    val player = container.player
    val stationId = state.stationId ?: return
    val dao = container.database.radioDao()
    val station by remember(stationId) { dao.observe(stationId) }.collectAsState(initial = null)
    val sound by container.sound.collectAsState()
    val surface = MaterialTheme.colorScheme.surface
    val hue = (abs(stationId.hashCode()) % 360).toFloat()
    // Time listened to this station; resets when the station changes.
    var listened by remember(stationId) { mutableLongStateOf(0L) }
    LaunchedEffect(stationId, state.isPlaying) {
        while (state.isPlaying) {
            delay(1000)
            listened += 1000
        }
    }
    val name = state.station ?: station?.name.orEmpty()

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Color.hsv(hue, 0.5f, 0.55f).copy(alpha = 0.45f), 0.6f to surface),
        ),
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_down), stringResource(R.string.cd_close_player)) }
                Text(
                    stringResource(R.string.explore_radio),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.size(48.dp))
            }
            Spacer(Modifier.weight(0.3f))
            val look by container.appearance.collectAsState()
            val scope = rememberCoroutineScope()
            val logo = state.artUri?.takeIf { it.startsWith("http") }
            PlayerPicture(
                logo, hue, state.isPlaying, look?.visualization ?: Visualization.SCOPE,
                onSet = { v -> scope.launch { container.appearanceSettings.update { it.copy(visualization = v) } } },
                shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(),
                cover = { Cover(stationId, name, Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), fontSize = 64, artUri = logo) },
            ) {
                Surface(color = Color.Black.copy(alpha = 0.45f), contentColor = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(14.dp)) {
                    Text("● " + stringResource(R.string.radio_live), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
            Spacer(Modifier.weight(0.3f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        state.streamTitle ?: name,
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 26.sp, lineHeight = 32.sp),
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 2000),
                    )
                    Text(
                        if (state.streamTitle != null) name else state.artist.orEmpty(),
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 2000),
                    )
                    val details = listOfNotNull(
                        station?.codec,
                        station?.bitrate?.let { stringResource(R.string.radio_kbps, it) },
                        station?.tagList?.take(2)?.joinToString(", ")?.ifEmpty { null },
                    ).joinToString(" · ")
                    if (details.isNotEmpty()) Text(
                        details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    if (state.failed) Text(stringResource(R.string.radio_stream_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                station?.let { s ->
                    IconButton(onClick = { container.appScope.launch { dao.setStarred(s, !s.starred, System.currentTimeMillis()) } }, modifier = Modifier.size(56.dp)) {
                        Icon(
                            painterResource(if (s.starred) R.drawable.ic_star else R.drawable.ic_star_outline),
                            stringResource(if (s.starred) R.string.radio_unstar else R.string.radio_star),
                            tint = if (s.starred) StarYellow else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (state.isPlaying) LiveRed else MaterialTheme.colorScheme.outline))
                Text(
                    stringResource(R.string.radio_on_air) + " · " + formatDuration(listened),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = player::previous, modifier = Modifier.size(56.dp)) {
                    Icon(painterResource(R.drawable.ic_prev), stringResource(R.string.radio_prev), Modifier.size(36.dp))
                }
                FilledIconButton(onClick = player::togglePlay, modifier = Modifier.size(80.dp), shape = RoundedCornerShape(28.dp), colors = IconButtonDefaults.filledIconButtonColors()) {
                    Icon(
                        painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                        stringResource(if (state.isPlaying) R.string.cd_pause else R.string.cd_play),
                        Modifier.size(40.dp),
                    )
                }
                IconButton(onClick = player::next, modifier = Modifier.size(56.dp)) {
                    Icon(painterResource(R.drawable.ic_next), stringResource(R.string.radio_next), Modifier.size(36.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
                AssistChip(
                    onClick = onOpenSound,
                    label = { Text(sound?.let { if (it.eq.enabled) currentPresetName(it) else stringResource(R.string.chip_eq_off) } ?: "") },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_equalizer), null, Modifier.size(18.dp)) },
                )
            }
            Spacer(Modifier.weight(0.2f))
        }
    }
}
