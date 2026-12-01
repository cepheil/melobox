package app.melobox.ui.downloads

import app.melobox.ui.common.qualityLabel
import app.melobox.ui.common.estimateBytes
import app.melobox.ui.common.LocalTrackMarks
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AlertDialog
import android.os.BatteryManager
import android.net.ConnectivityManager
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.data.db.DownloadState
import app.melobox.data.db.TrackEntity
import app.melobox.download.DownloadSettings
import app.melobox.ui.common.EmptyState
import app.melobox.ui.common.TrackCover
import app.melobox.ui.common.listPadding
import kotlinx.coroutines.launch

/** Bottom-bar destination: quality, network condition, the queue and the download history. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(container: AppContainer) {
    val dm = container.downloads
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val queue by remember { dm.queue }.collectAsState(initial = null)
    val history by remember { dm.history }.collectAsState(initial = emptyList())
    val progress by dm.progress.collectAsState()
    val wifiOnly by dm.wifiOnly.collectAsState()
    val quality by dm.quality.collectAsState()
    val chargingOnly by dm.chargingOnly.collectAsState()
    val paused by dm.paused.collectAsState()
    val marks = LocalTrackMarks.current
    var storage by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var askAll by remember { mutableStateOf<List<TrackEntity>?>(null) }
    askAll?.let { tracks ->
        DownloadAllDialog(tracks, quality ?: DownloadSettings.DEFAULT_QUALITY, storage?.second, onDismiss = { askAll = null }) {
            askAll = null
            scope.launch { dm.enqueue(tracks) }
        }
    }
    // Refresh storage numbers whenever a download finishes.
    LaunchedEffect(history.size) { storage = dm.storage() }
    val metered = remember(progress == null) {
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: false
    }
    val charging = remember(progress == null) {
        context.getSystemService(BatteryManager::class.java)?.isCharging ?: true
    }
    fun size(b: Long) = Formatter.formatShortFileSize(context, b)

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.nav_downloads)) },
            actions = {
                paused?.let { p ->
                    TextButton(onClick = { scope.launch { if (p) dm.resume() else dm.pause() } }) {
                        Icon(painterResource(if (p) R.drawable.ic_play else R.drawable.ic_pause), null, Modifier.padding(end = 6.dp))
                        Text(stringResource(if (p) R.string.dl_resume else R.string.dl_pause))
                    }
                }
            },
        )
        if (paused == true) {
            Text(
                stringResource(R.string.dl_paused_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        LazyColumn(contentPadding = listPadding(bottom = 16.dp)) {
            item {
                storage?.let { (used, free) ->
                    Text(
                        stringResource(R.string.dl_storage, size(used), size(free)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                // Quality for new downloads; lossy sources are always kept as they are.
                Text(stringResource(R.string.dl_quality_title), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
                Text(
                    stringResource(R.string.dl_quality_sub),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    DownloadSettings.QUALITIES.forEachIndexed { i, q ->
                        SegmentedButton(
                            selected = (quality ?: DownloadSettings.DEFAULT_QUALITY) == q,
                            onClick = { scope.launch { dm.setQuality(q) } },
                            shape = SegmentedButtonDefaults.itemShape(i, DownloadSettings.QUALITIES.size),
                        ) { Text(if (q == 0) stringResource(R.string.dl_quality_original_short) else q.toString(), maxLines = 1) }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clickable { wifiOnly?.let { v -> scope.launch { dm.setWifiOnly(!v) } } }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.dl_wifi_only), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.dl_wifi_only_sub), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = wifiOnly ?: true, onCheckedChange = { v -> scope.launch { dm.setWifiOnly(v) } })
                }
                Row(
                    Modifier.fillMaxWidth().clickable { chargingOnly?.let { v -> scope.launch { dm.setChargingOnly(!v) } } }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.dl_charging_only), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.dl_charging_only_sub), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = chargingOnly ?: false, onCheckedChange = { v -> scope.launch { dm.setChargingOnly(v) } })
                }
                // Everything from the cloud that is not on the phone or in the queue yet.
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            val all = container.database.trackDao().getBySource(app.melobox.model.TrackSource.CLOUD)
                                .filter { it.available && it.id !in marks.queued }
                            askAll = all
                        }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_download), null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.dl_all))
                }
            }

            val list = queue.orEmpty()
            if (queue != null && list.isEmpty() && history.isEmpty()) {
                item { EmptyState(stringResource(R.string.dl_empty)) }
            }
            if (list.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.dl_section_queue, list.size)) }
                item {
                    Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (list.any { it.task.state == DownloadState.FAILED }) {
                            OutlinedButton(onClick = { scope.launch { dm.retryFailed() } }, modifier = Modifier.padding(start = 8.dp)) {
                                Text(stringResource(R.string.dl_retry_failed))
                            }
                        }
                        TextButton(onClick = { scope.launch { dm.cancel(list.map { it.task.trackId }) } }) { Text(stringResource(R.string.dl_cancel_all)) }
                    }
                }
            }
            items(list, key = { "q${it.task.trackId}" }) { row ->
                val t = row.track
                val p = progress?.takeIf { it.trackId == t.id }
                val pct = p?.let { (it.done * 100 / it.total.coerceAtLeast(1)).toInt() }
                val status = when {
                    row.task.state == DownloadState.FAILED -> stringResource(R.string.dl_failed, row.task.error.orEmpty())
                    p != null && p.transcoding -> stringResource(R.string.dl_transcoding, row.task.quality, pct ?: 0)
                    p != null -> stringResource(R.string.dl_running, pct ?: 0, size(p.done), size(p.total))
                    row.task.state == DownloadState.RUNNING -> stringResource(R.string.dl_starting)
                    paused == true -> stringResource(R.string.dl_paused)
                    wifiOnly == true && metered -> stringResource(R.string.dl_wait_wifi)
                    chargingOnly == true && !charging -> stringResource(R.string.dl_wait_charging)
                    else -> stringResource(R.string.dl_queued)
                }
                DownloadRow(t, status, error = row.task.state == DownloadState.FAILED, progress = p?.let { it.done.toFloat() / it.total.coerceAtLeast(1) }) {
                    IconButton(onClick = { scope.launch { dm.cancel(listOf(t.id)) } }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.dl_cancel))
                    }
                }
            }

            if (history.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionHeader(stringResource(R.string.dl_section_done, history.size), Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { dm.clearHistory() } }, modifier = Modifier.padding(end = 8.dp)) {
                            Text(stringResource(R.string.dl_clear_history))
                        }
                    }
                }
            }
            items(history, key = { "h${it.task.trackId}" }) { row ->
                val t = row.track
                val got = row.task.resultBytes ?: 0
                val was = t.sizeBytes ?: 0
                val saved = was - got
                val status = listOfNotNull(
                    stringResource(R.string.dl_done),
                    row.task.resultFormat,
                    size(got),
                    if (saved > was / 10) stringResource(R.string.dl_saved, size(saved)) else null,
                ).joinToString(" · ")
                DownloadRow(t, status, error = false, progress = null, end = null)
            }
        }
    }
}

/** Confirmation for "download everything": how many, how big, and whether it fits. */
@Composable
private fun DownloadAllDialog(tracks: List<TrackEntity>, quality: Int, free: Long?, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val context = LocalContext.current
    fun size(b: Long) = Formatter.formatShortFileSize(context, b)
    val need = estimateBytes(tracks, quality)
    val original = estimateBytes(tracks, 0)
    val fits = free == null || need < free
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.dl_all_title, tracks.size, tracks.size)) },
        text = {
            Column {
                if (tracks.isEmpty()) {
                    Text(stringResource(R.string.dl_all_nothing))
                } else {
                    Text(stringResource(R.string.dl_all_size, qualityLabel(quality), size(need), size(original)))
                    free?.let {
                        Text(
                            stringResource(if (fits) R.string.dl_all_free else R.string.dl_all_no_space, size(it)),
                            color = if (fits) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (tracks.isNotEmpty()) TextButton(onClick = onConfirm, enabled = fits) { Text(stringResource(R.string.dl_start)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun DownloadRow(t: TrackEntity, status: String, error: Boolean, progress: Float?, end: (@Composable () -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TrackCover(t)
        Column(Modifier.weight(1f)) {
            Text(t.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(t.artist, t.album).joinToString(" — "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
        }
        end?.invoke()
    }
}
