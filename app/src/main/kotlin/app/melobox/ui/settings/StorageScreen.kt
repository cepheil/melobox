package app.melobox.ui.settings

import app.melobox.ui.common.scrollEndPadding
import app.melobox.storage.SafFolder
import app.melobox.storage.MusicStorage
import app.melobox.storage.DownloadTarget
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.storage.MusicVolume
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Settings → Where to keep music: pick a volume; downloaded music can move with it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageScreen(container: AppContainer, onBack: () -> Unit) {
    val storage = container.musicStorage
    val mover = container.libraryMover
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selected by storage.selectedId.collectAsState()
    val saf by storage.safFolder.collectAsState()
    val moving by mover.progress.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    var volumes by remember { mutableStateOf<List<MusicVolume>?>(null) }
    var ask by remember { mutableStateOf<Pair<MusicVolume, Int>?>(null) }
    var askSaf by remember { mutableStateOf<Int?>(null) }
    var safSpace by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    LaunchedEffect(saf, refresh) { safSpace = saf?.let { storage.safSpace(it) } }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            runCatching { storage.setSafTree(tree) }
            container.libraryRefresher.rescan() // stop MediaStore from listing our folder
            val target = storage.downloadTarget()
            val elsewhere = target?.let { mover.pending(it).size } ?: 0
            if (elsewhere > 0) askSaf = elsewhere
            refresh++
        }
    }

    // Numbers change while moving or downloading: refresh them every few seconds.
    LaunchedEffect(refresh, moving == null) {
        while (true) {
            volumes = storage.volumes()
            delay(if (moving != null) 2000 else 10_000)
        }
    }
    fun size(b: Long) = Formatter.formatShortFileSize(context, b)

    askSaf?.let { count ->
        AlertDialog(
            onDismissRequest = { askSaf = null },
            title = { Text(stringResource(R.string.st_move_title, stringResource(R.string.st_folder))) },
            text = { Text(pluralStringResource(R.plurals.st_move_text, count, count)) },
            confirmButton = { TextButton(onClick = { askSaf = null; mover.start() }) { Text(stringResource(R.string.st_move)) } },
            dismissButton = { TextButton(onClick = { askSaf = null }) { Text(stringResource(R.string.st_only_new)) } },
        )
    }
    ask?.let { (v, count) ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text(stringResource(R.string.st_move_title, v.label)) },
            text = { Text(pluralStringResource(R.plurals.st_move_text, count, count)) },
            confirmButton = {
                TextButton(onClick = {
                    ask = null
                    scope.launch { storage.select(v.id); mover.start(); refresh++ }
                }) { Text(stringResource(R.string.st_move)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    ask = null
                    scope.launch { storage.select(v.id); refresh++ }
                }) { Text(stringResource(R.string.st_only_new)) }
            },
        )
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.st_title)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cd_back)) } },
        )
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = scrollEndPadding()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            moving?.let { m ->
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.st_moving, m.done, m.total), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.st_moving_sub, size(m.bytesDone), size(m.bytesTotal)), style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(
                            progress = { m.bytesDone.toFloat() / m.bytesTotal.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
            }
            volumes?.forEach { v ->
                VolumeCard(v, selected = v.id == selected || (selected != MusicStorage.SAF && volumes?.none { it.id == selected } == true && v.id == MusicStorage.PRIMARY), enabled = moving == null) {
                    if (v.id == selected) return@VolumeCard
                    scope.launch {
                        // Ask about moving only when there is something elsewhere to move.
                        val elsewhere = mover.pending(DownloadTarget.Dir(v.dir)).size
                        if (elsewhere > 0) ask = v to elsewhere else { storage.select(v.id); refresh++ }
                    }
                }
            }
            SafCard(
                folder = saf,
                space = safSpace,
                selected = selected == MusicStorage.SAF,
                enabled = moving == null,
                onSelect = {
                    if (saf == null) pickFolder.launch(null) else if (selected != MusicStorage.SAF) scope.launch {
                        storage.select(MusicStorage.SAF)
                        val elsewhere = storage.downloadTarget()?.let { mover.pending(it).size } ?: 0
                        if (elsewhere > 0) askSaf = elsewhere
                        refresh++
                    }
                },
                onChange = { pickFolder.launch(null) },
            )
            if (volumes?.size == 1) {
                Text(stringResource(R.string.st_no_card), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(stringResource(R.string.st_app_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun VolumeCard(v: MusicVolume, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    fun size(b: Long) = Formatter.formatShortFileSize(context, b)
    val used = (v.totalBytes - v.freeBytes).coerceAtLeast(0)
    val other = (used - v.ourBytes).coerceAtLeast(0)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(if (v.removable) R.drawable.ic_sd else R.drawable.ic_phone), null, Modifier.size(18.dp))
                    Text(v.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 8.dp).weight(1f))
                    Text(stringResource(R.string.st_free_of, size(v.freeBytes), size(v.totalBytes)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // Bar: our music, everything else, free.
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    val total = v.totalBytes.coerceAtLeast(1).toFloat()
                    if (v.ourBytes > 0) Box(Modifier.fillMaxHeight().weight((v.ourBytes / total).coerceAtLeast(0.005f)).background(MaterialTheme.colorScheme.primary))
                    if (other > 0) Box(Modifier.fillMaxHeight().weight(other / total).background(MaterialTheme.colorScheme.outline))
                    if (v.freeBytes > 0) Box(Modifier.fillMaxHeight().weight(v.freeBytes / total).background(Color.Transparent))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Legend(MaterialTheme.colorScheme.primary, stringResource(R.string.st_ours, size(v.ourBytes)))
                    Legend(MaterialTheme.colorScheme.outline, stringResource(R.string.st_other, size(other)))
                }
            }
        }
    }
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 5.dp))
    }
}

/** The user's own folder: not deleted with the app, visible to other players. */
@Composable
private fun SafCard(folder: SafFolder?, space: Pair<Long, Long>?, selected: Boolean, enabled: Boolean, onSelect: () -> Unit, onChange: () -> Unit) {
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(enabled = enabled, onClick = onSelect),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_folder), null, Modifier.size(18.dp))
                    Text(stringResource(R.string.st_folder), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 8.dp).weight(1f))
                    space?.let { (free, total) ->
                        Text(
                            stringResource(R.string.st_free_of, Formatter.formatShortFileSize(context, free), Formatter.formatShortFileSize(context, total)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                folder?.let {
                    Text(
                        stringResource(R.string.st_folder_path, it.relativePath.trimEnd('/')),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Text(
                    stringResource(R.string.st_folder_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                TextButton(onClick = onChange, enabled = enabled, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(stringResource(if (folder == null) R.string.st_folder_choose else R.string.st_folder_change))
                }
            }
        }
    }
}

/** The Settings row that leads here. */
@Composable
fun StorageSettingsRow(container: AppContainer, onOpen: () -> Unit) {
    val selected by container.musicStorage.selectedId.collectAsState()
    var label by remember { mutableStateOf<String?>(null) }
    val folderLabel = stringResource(R.string.st_folder)
    LaunchedEffect(selected) {
        label = if (selected == MusicStorage.SAF) folderLabel else container.musicStorage.volumes().firstOrNull { it.id == selected }?.label
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(R.drawable.ic_sd), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.st_title), style = MaterialTheme.typography.bodyLarge)
            Text(
                label ?: stringResource(R.string.st_card_missing),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
