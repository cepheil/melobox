package app.melobox.ui.settings

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.StreamConfig
import app.melobox.cloud.S3Exception
import app.melobox.data.cloud.CloudScanState
import java.io.IOException
import java.util.Date
import kotlinx.coroutines.launch

/** On the Cloud screen of a connected bucket: library update status and streaming options. */
@Composable
fun CloudLibrarySection(container: AppContainer) {
    val cloud = container.cloud
    val state by cloud.scanner.state.collectAsState()
    val count by remember { container.database.trackDao().observeCloudCount() }.collectAsState(initial = 0)
    val stream = cloud.stream.collectAsState().value ?: StreamConfig()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Text(stringResource(R.string.cloud_library), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (val s = state) {
            is CloudScanState.Running -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        if (s.total == 0) stringResource(R.string.cloud_scan_listing) else stringResource(R.string.cloud_scan_progress, s.done, s.total),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (s.total > 0) LinearProgressIndicator(progress = { s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth())
            }
            is CloudScanState.Done -> {
                Text(
                    stringResource(R.string.cloud_scan_done, count, DateFormat.getTimeFormat(context).format(Date(s.at))),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (s.report.unreadable > 0) {
                    Text(
                        stringResource(R.string.cloud_scan_unreadable, s.report.unreadable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            is CloudScanState.Failed -> {
                val e = s.error
                val msg = when {
                    e is S3Exception && e.isAuth -> R.string.cloud_err_auth
                    e is S3Exception && e.isNoSuchBucket -> R.string.cloud_err_bucket
                    e is IOException -> R.string.cloud_err_network
                    else -> R.string.cloud_err_other
                }
                Text(stringResource(R.string.cloud_scan_failed, stringResource(msg)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            CloudScanState.Idle -> Text(stringResource(R.string.cloud_scan_tracks, count), style = MaterialTheme.typography.bodyMedium)
        }
        FilledTonalButton(onClick = { cloud.refresh() }, enabled = state !is CloudScanState.Running) {
            Text(stringResource(R.string.cloud_refresh))
        }
    }

    Text(stringResource(R.string.stream_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.stream_mobile), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.stream_mobile_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = stream.mobileData, onCheckedChange = { on -> scope.launch { cloud.updateStream { it.copy(mobileData = on) } } })
    }
    Text(stringResource(R.string.stream_cache), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 16.dp))
    Text(stringResource(R.string.stream_cache_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val labels = listOf(R.string.stream_cache_off, R.string.stream_cache_500, R.string.stream_cache_1g, R.string.stream_cache_2g)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        StreamConfig.CACHE_OPTIONS_MB.forEachIndexed { i, mb ->
            SegmentedButton(
                selected = stream.cacheMb == mb,
                onClick = { scope.launch { cloud.updateStream { it.copy(cacheMb = mb) } } },
                shape = SegmentedButtonDefaults.itemShape(i, StreamConfig.CACHE_OPTIONS_MB.size),
                icon = {},
            ) { Text(stringResource(labels[i])) }
        }
    }
}
