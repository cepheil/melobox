package app.melobox.ui.player

import app.melobox.ui.theme.Visualization
import android.widget.Toast
import app.melobox.ui.explore.downloadCatalog
import app.melobox.ui.explore.LicenseSheet
import app.melobox.data.catalog.Catalog
import app.melobox.catalog.CatalogNowPlaying
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.platform.LocalContext
import app.melobox.ui.common.setDontLike
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.basicMarquee
import app.melobox.player.StreamBlockedException
import app.melobox.player.CloudUri
import androidx.compose.foundation.background
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import app.melobox.ui.common.rememberArtwork
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.player.sound.NormMode
import app.melobox.ui.settings.currentPresetName
import app.melobox.ui.settings.formatDb
import app.melobox.player.PlayerConnection
import app.melobox.player.PlayerUiState
import app.melobox.player.RepeatMode
import app.melobox.ui.common.Cover
import app.melobox.ui.common.formatDuration
import app.melobox.ui.common.HeartRed
import app.melobox.ui.common.TrackMenuById
import app.melobox.ui.Navigator
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.math.abs

/** Playback position, polled while playing: the player doesn't push position updates. */
@Composable
private fun rememberPosition(player: PlayerConnection, state: PlayerUiState): Long {
    var position by remember { mutableLongStateOf(player.positionMs()) }
    LaunchedEffect(state.trackId, state.isPlaying) {
        position = player.positionMs()
        while (state.isPlaying) {
            delay(500)
            position = player.positionMs()
        }
    }
    return position
}

@Composable
private fun playbackError(s: PlayerUiState): String? = when {
    s.unsupportedCodec != null -> stringResource(R.string.play_err_codec, s.unsupportedCodec.orEmpty())
    s.blocked == StreamBlockedException.Reason.MOBILE_DATA -> stringResource(R.string.play_err_mobile_data)
    s.blocked == StreamBlockedException.Reason.NOT_CONNECTED -> stringResource(R.string.play_err_no_cloud)
    s.failed && s.uri?.startsWith(CloudUri.SCHEME) == true -> stringResource(R.string.play_err_network)
    s.failed -> stringResource(R.string.play_err_file)
    else -> null
}

/**
 * "FLAC · 44.1 kHz · 16 bit · 912 kbps". What the decoder doesn't report (bitrate of lossless
 * files, mostly) is estimated from the file size and duration in the library.
 */
@Composable
private fun qualityLine(container: AppContainer, s: PlayerUiState): String? {
    val f = s.audioFormat ?: return null
    val estimated by produceState<Int?>(null, s.trackId, f.bitrate) {
        value = if (f.bitrate != null) null else s.trackId?.let { container.database.trackDao().get(it) }
            ?.let { t -> t.sizeBytes?.takeIf { t.durationMs > 0 }?.let { (it * 8_000 / t.durationMs).toInt() } }
    }
    val bitrate = f.bitrate ?: estimated
    val khz = f.sampleRateHz?.let { hz -> java.text.DecimalFormat("0.#").format(hz / 1000.0) }
    return listOfNotNull(
        f.codec,
        khz?.let { stringResource(R.string.quality_khz, it) },
        f.bitsPerSample?.let { stringResource(R.string.quality_bits, it) },
        bitrate?.let { stringResource(R.string.quality_kbps, (it + 500) / 1000) },
        f.channels?.takeIf { it != 2 }?.let { if (it == 1) stringResource(R.string.quality_mono) else stringResource(R.string.quality_channels, it) },
    ).joinToString(" · ")
}

private fun coverSeed(s: PlayerUiState) = (s.album ?: s.title) + (s.artist ?: "")

@Composable
fun MiniPlayer(player: PlayerConnection, onOpen: () -> Unit, onMenu: (Long) -> Unit = {}, translucent: Boolean = false) {
    val state by player.state.collectAsState()
    if (!state.hasTrack) return
    val position = rememberPosition(player, state)
    Surface(
        // A card of its own over any list (the queue tab looked like it ran on into it): a denser
        // tint over glass, a hairline outline, and a soft shadow where there is no glass (a shadow
        // under a see-through card would only muddy it).
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (translucent) 0.78f else 1f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (translucent) 0.9f else 0.6f)),
        shadowElevation = if (translucent) 0.dp else 3.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Column {
            Row(
                Modifier.combinedClickable(onClick = onOpen, onLongClick = { state.trackId?.let(onMenu) })
                    .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(coverSeed(state), state.album ?: state.title, Modifier.size(48.dp), RoundedCornerShape(10.dp), fontSize = 14, artUri = state.artUri)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(if (state.isRadio) state.station ?: state.title else state.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val error = playbackError(state)
                    if (state.isRadio) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(if (state.isPlaying) LiveRed else MaterialTheme.colorScheme.outline))
                            Text(
                                state.streamTitle ?: stringResource(R.string.radio_on_air),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    } else if (error != null) {
                        Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } else state.artist?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(onClick = player::togglePlay) {
                    Icon(
                        painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                        stringResource(if (state.isPlaying) R.string.cd_pause else R.string.cd_play),
                    )
                }
                IconButton(onClick = player::next) { Icon(painterResource(R.drawable.ic_next), stringResource(R.string.cd_next)) }
                // Only while paused: closing is "I'm done listening", and a stray tap while music
                // plays shouldn't wipe the queue.
                if (!state.isPlaying) {
                    IconButton(onClick = player::close) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.cd_stop_player)) }
                }
            }
            if (!state.isRadio) LinearProgressIndicator(
                progress = { if (state.durationMs > 0) position.toFloat() / state.durationMs else 0f },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(2.dp),
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun HeartButton(container: AppContainer, trackId: Long) {
    val dao = container.database.userDataDao()
    val liked by remember(trackId) { dao.observeIsFavorite(trackId) }.collectAsState(initial = false)
    val scope = rememberCoroutineScope()
    IconButton(onClick = { scope.launch { dao.setFavorite(trackId, !liked, System.currentTimeMillis()) } }, modifier = Modifier.size(56.dp)) {
        Icon(
            painterResource(if (liked) R.drawable.ic_heart else R.drawable.ic_heart_outline),
            stringResource(if (liked) R.string.remove_from_favorites else R.string.add_to_favorites),
            tint = if (liked) HeartRed else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(30.dp),
        )
    }
}

/** ♥ and 💔 for a catalog track not in the library yet: either adds it (streaming, no download) and marks it. */
@Composable
private fun CatalogMarks(container: AppContainer, track: app.melobox.data.catalog.CatalogTrack) {
    val context = LocalContext.current
    val catalogs = container.catalogs ?: return
    fun add(then: suspend (Long) -> Unit) = container.appScope.launch {
        catalogs.addToLibrary(listOf(track)).firstOrNull()?.let { then(it) }
    }
    IconButton(onClick = { add { id -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { setDontLike(container, id, true, context); if (container.player.state.value.catalogId == track.id) container.player.next() } } }, modifier = Modifier.size(48.dp)) {
        Icon(
            painterResource(R.drawable.ic_heart_broken), stringResource(R.string.dont_like),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(24.dp),
        )
    }
    IconButton(onClick = { add { id -> container.database.userDataDao().setFavorite(id, true, System.currentTimeMillis()) } }, modifier = Modifier.size(56.dp)) {
        Icon(
            painterResource(R.drawable.ic_heart_outline), stringResource(R.string.add_to_favorites),
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(30.dp),
        )
    }
}

@Composable
private fun DislikeButton(container: AppContainer, trackId: Long) {
    val disliked by remember(trackId) { container.database.userDataDao().observeIsDisliked(trackId) }.collectAsState(initial = false)
    val context = LocalContext.current
    IconButton(onClick = { setDontLike(container, trackId, !disliked, context) }, modifier = Modifier.size(48.dp)) {
        Icon(
            painterResource(R.drawable.ic_heart_broken),
            stringResource(if (disliked) R.string.dont_like_remove else R.string.dont_like),
            tint = if (disliked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Off: just the icon. On: a primary-colored pill behind it, readable on any background. */
@Composable
private fun toggleColors() = IconButtonDefaults.filledTonalIconToggleButtonColors(
    containerColor = Color.Transparent,
    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    checkedContainerColor = MaterialTheme.colorScheme.primary,
    checkedContentColor = MaterialTheme.colorScheme.onPrimary,
)

@Composable
fun PlayerScreen(container: AppContainer, nav: Navigator, onClose: () -> Unit, onOpenSound: () -> Unit) {
    val player = container.player
    val state by player.state.collectAsState()
    if (state.isRadio) return RadioPlayerScreen(container, state, onClose, onOpenSound)
    val sound by container.sound.collectAsState()
    val position = rememberPosition(player, state)
    // While dragging, the slider shows the finger position instead of playback.
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val hue = (abs(coverSeed(state).hashCode()) % 360).toFloat()
    val art = rememberArtwork(state.artUri)
    val surface = MaterialTheme.colorScheme.surface
    var menuOpen by remember { mutableStateOf(false) }
    if (menuOpen) state.trackId?.let { TrackMenuById(container, nav, it, onDismiss = { menuOpen = false }) }
    // A catalog track: streamed from the catalog list, or a library track that came from one.
    val streamed = state.catalogId?.let { CatalogNowPlaying.tracks[it] }
    val libCatalog by remember(state.trackId) {
        state.trackId?.let { container.database.catalogDao().observe(it) } ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = null)
    val inLibrary by remember { container.catalogs?.inLibrary ?: kotlinx.coroutines.flow.flowOf(emptyMap()) }.collectAsState(initial = emptyMap())
    var licenseOpen by remember { mutableStateOf(false) }
    if (licenseOpen) {
        val lib = libCatalog
        when {
            streamed != null -> LicenseSheet(
                container, nav, streamed.title, streamed.artist, streamed.album, streamed.license, streamed.catalog, streamed.pageUrl, streamed.artworkUrl,
                download = streamed.takeIf { it.downloadUrl != null && it.id !in inLibrary }?.let { listOf(it) },
                albumId = streamed.albumId, albumTitle = streamed.album, onDismiss = { licenseOpen = false },
            )
            lib != null -> LicenseSheet(
                container, nav, state.title, state.artist, state.album, lib.license, Catalog.ofId(lib.catalogId), lib.pageUrl, lib.artworkUrl,
                download = null, albumId = null, albumTitle = null, onDismiss = { licenseOpen = false },
            )
            else -> licenseOpen = false
        }
    }
    val licenseLine = streamed?.let { listOfNotNull(it.license.name, it.catalog?.label) }
        ?: libCatalog?.let { listOfNotNull(it.license.name, Catalog.ofId(it.catalogId)?.label) }

    Box(Modifier.fillMaxSize().background(surface)) {
        if (art != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Frosted glass: the cover, stretched and heavily blurred (RenderEffect, Android 12+),
            // under a veil of the theme surface so text and buttons read on any cover.
            Image(
                art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().scale(1.3f).blur(70.dp, BlurredEdgeTreatment.Rectangle),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to surface.copy(alpha = 0.25f),
                        0.5f to surface.copy(alpha = 0.55f),
                        1f to surface.copy(alpha = 0.85f),
                    ),
                ),
            )
        } else {
            // No artwork, or Android 8–11 without blur: a soft gradient in the cover's hue.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.hsv(hue, 0.5f, 0.55f).copy(alpha = 0.45f),
                        0.6f to surface,
                    ),
                ),
            )
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_down), stringResource(R.string.cd_close_player)) }
                Text(
                    state.album.orEmpty(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                IconButton(onClick = { if (streamed != null) licenseOpen = true else menuOpen = true }, enabled = state.hasTrack) {
                    Icon(painterResource(R.drawable.ic_more), stringResource(R.string.cd_more))
                }
            }
            Spacer(Modifier.weight(0.3f))
            val look by container.appearance.collectAsState()
            val scope = rememberCoroutineScope()
            PlayerPicture(
                state.artUri, hue, state.isPlaying, look?.visualization ?: Visualization.SCOPE,
                onSet = { v -> scope.launch { container.appearanceSettings.update { it.copy(visualization = v) } } },
                shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(),
                cover = { Cover(coverSeed(state), state.album ?: state.title, Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), fontSize = 64, artUri = state.artUri) },
            )
            Spacer(Modifier.weight(0.3f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    // Long titles scroll instead of being cut off.
                    Text(
                        state.title,
                        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 26.sp, lineHeight = 32.sp),
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 2000),
                    )
                    state.artist?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 2000),
                        )
                    }
                    licenseLine?.takeIf { it.isNotEmpty() }?.let { line ->
                        Text(
                            line.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            modifier = Modifier.padding(top = 2.dp).clickable { licenseOpen = true },
                        )
                    }
                    val quality = qualityLine(container, state)
                    val error = playbackError(state)
                    when {
                        error != null -> Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        quality != null -> Text(
                            quality,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                // A catalog track played from the catalog: once in the library, its library row's marks.
                val libId = streamed?.let { inLibrary[it.id] }
                (state.trackId ?: libId)?.let { id ->
                    DislikeButton(container, id)
                    HeartButton(container, id)
                }
                if (streamed != null && libId == null) CatalogMarks(container, streamed)
                // Not in the library yet: ↓ adds it and downloads it.
                if (streamed != null) {
                    val context = LocalContext.current
                    val msg = stringResource(R.string.cat_downloading)
                    when {
                        streamed.id in inLibrary -> Icon(painterResource(R.drawable.ic_download_done), stringResource(R.string.cat_in_library), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(12.dp))
                        streamed.downloadUrl != null -> IconButton(onClick = { downloadCatalog(container, listOf(streamed)) { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() } }) {
                            Icon(painterResource(R.drawable.ic_download), stringResource(R.string.cat_download))
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            val duration = state.durationMs.coerceAtLeast(1)
            val shown = if (dragging) dragValue else (position.toFloat() / duration).coerceIn(0f, 1f)
            Slider(
                value = shown,
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = { player.seekTo((dragValue * duration).toLong()); dragging = false },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatDuration((shown * duration).toLong()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(formatDuration(state.durationMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Toggles get a filled container when on: a tint change alone is hard to see.
                FilledTonalIconToggleButton(checked = state.shuffle, onCheckedChange = { player.toggleShuffle() }, colors = toggleColors()) {
                    Icon(painterResource(R.drawable.ic_shuffle), stringResource(R.string.cd_shuffle))
                }
                IconButton(onClick = player::previous, modifier = Modifier.size(56.dp)) {
                    Icon(painterResource(R.drawable.ic_prev), stringResource(R.string.cd_previous), Modifier.size(36.dp))
                }
                FilledIconButton(
                    onClick = player::togglePlay,
                    modifier = Modifier.size(80.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(),
                ) {
                    Icon(
                        painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                        stringResource(if (state.isPlaying) R.string.cd_pause else R.string.cd_play),
                        Modifier.size(40.dp),
                    )
                }
                IconButton(onClick = player::next, modifier = Modifier.size(56.dp)) {
                    Icon(painterResource(R.drawable.ic_next), stringResource(R.string.cd_next), Modifier.size(36.dp))
                }
                FilledTonalIconToggleButton(
                    checked = state.repeat != RepeatMode.OFF,
                    onCheckedChange = { player.cycleRepeat() },
                    colors = toggleColors(),
                ) {
                    Icon(
                        painterResource(if (state.repeat == RepeatMode.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat),
                        stringResource(R.string.cd_repeat),
                    )
                }
            }
            // Technical chips: what normalization and EQ are doing right now. Tap opens Sound.
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                val norm = sound?.normMode
                AssistChip(
                    onClick = onOpenSound,
                    label = {
                        Text(
                            when {
                                norm == NormMode.OFF -> stringResource(R.string.chip_norm_off)
                                state.gainDb != null -> formatDb(state.gainDb!!) + " dB"
                                state.hasTrack && !state.hasLoudness -> stringResource(R.string.chip_no_tags)
                                else -> stringResource(R.string.chip_norm_on)
                            },
                        )
                    },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_volume), null, Modifier.size(18.dp)) },
                )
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
