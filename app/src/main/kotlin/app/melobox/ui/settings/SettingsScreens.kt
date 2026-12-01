package app.melobox.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.Distribution
import app.melobox.R
import app.melobox.ui.common.listPadding
import app.melobox.data.mediastore.FolderStat
import app.melobox.data.mediastore.MediaStoreSync
import app.melobox.data.mediastore.ScanRules
import app.melobox.data.mediastore.SyncResult
import kotlinx.coroutines.launch

@Composable
internal fun SettingsRow(icon: Int, title: String, subtitle: String?, onClick: (() -> Unit)?, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing?.invoke()
    }
}

@Composable
internal fun GroupTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(container: AppContainer, onOpenFolders: () -> Unit, onOpenSound: () -> Unit, onOpenCloud: () -> Unit, onOpenStorage: () -> Unit, onOpenSupport: () -> Unit) {
    val refresher = container.libraryRefresher
    val scanning by refresher.scanning.collectAsState()
    val count by remember { container.database.trackDao().observeCount() }.collectAsState(initial = 0)
    val sound by container.sound.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.nav_settings)) })
        LazyColumn(contentPadding = listPadding()) {
            item { AppearanceSection(container) }
            item { GroupTitle(stringResource(R.string.cloud_title)) }
            item { CloudSettingsRow(container, onOpenCloud) }
            item { StorageSettingsRow(container, onOpenStorage) }
            item { GroupTitle(stringResource(R.string.settings_library)) }
            item {
                SettingsRow(R.drawable.ic_folder, stringResource(R.string.folders_title), stringResource(R.string.folders_sub), onOpenFolders)
            }
            item {
                SettingsRow(
                    R.drawable.ic_refresh,
                    stringResource(R.string.rescan),
                    if (scanning) stringResource(R.string.scanning) else stringResource(R.string.in_library, pluralStringResource(R.plurals.tracks, count, count)),
                    onClick = if (scanning) null else refresher::rescan,
                )
            }
            item { GroupTitle(stringResource(R.string.settings_playback)) }
            item {
                SettingsRow(R.drawable.ic_equalizer, stringResource(R.string.sound_title), stringResource(R.string.sound_sub), onOpenSound)
            }
            item {
                val keep = sound?.keepPlayingOnClose ?: false
                val toggle = { scope.launch { container.soundSettings.update { it.copy(keepPlayingOnClose = !keep) } }; Unit }
                SettingsRow(
                    R.drawable.ic_play,
                    stringResource(R.string.keep_playing),
                    stringResource(R.string.keep_playing_sub),
                    onClick = toggle,
                    trailing = { Switch(checked = keep, onCheckedChange = { toggle() }) },
                )
            }
            item { BackupSection(container) }
            item { GroupTitle(stringResource(R.string.settings_app)) }
            // Full build only: Play forbids links to outside payments.
            if (Distribution.support != null) {
                item { SettingsRow(R.drawable.ic_heart, stringResource(R.string.support_title), stringResource(R.string.support_row_sub), onOpenSupport) }
            }
            item { SettingsRow(R.drawable.ic_share, stringResource(R.string.share_app), stringResource(R.string.share_app_sub), { context.shareApp() }) }
            item { SettingsRow(R.drawable.ic_library, stringResource(R.string.app_name), stringResource(R.string.version, version), null) }
        }
    }
}

/**
 * Music folders: which folders feed the library. Also the first-launch step ([setupMode]),
 * where it explains itself and ends with a Done button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoldersScreen(container: AppContainer, setupMode: Boolean, onBack: () -> Unit, onDone: () -> Unit = {}) {
    val refresher = container.libraryRefresher
    val result by refresher.lastResult.collectAsState()
    val scanning by refresher.scanning.collectAsState()
    val rules by remember { container.librarySettings.rules }.collectAsState(initial = ScanRules())
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { if (refresher.lastResult.value == null) refresher.rescan() }

    fun toggle(folder: String) = scope.launch {
        container.librarySettings.update { r ->
            val key = ScanRules.normalize(folder)
            val match = r.excluded.firstOrNull { ScanRules.normalize(it) == key }
            r.copy(excluded = if (match != null) r.excluded - match else r.excluded + folder)
        }
        refresher.rescan()
    }

    Column(Modifier.fillMaxSize()) {
        if (setupMode) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 8.dp)) {
                Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineMedium)
                Text(
                    stringResource(R.string.setup_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        } else {
            TopAppBar(
                title = { Text(stringResource(R.string.folders_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cd_back)) }
                },
            )
        }
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())

        val skipped = result?.let { skippedText(it) }
        Box(Modifier.weight(1f)) {
            LazyColumn(contentPadding = listPadding(top = 8.dp, bottom = 8.dp)) {
                if (skipped != null) item { Note(skipped) }
                items(result?.folders?.entries?.toList().orEmpty(), key = { it.key }) { (folder, stat) ->
                    val excluded = rules.excluded.any { ScanRules.normalize(it) == ScanRules.normalize(folder) }
                    FolderRow(folder, stat, excluded, enabled = !scanning && folder.isNotEmpty()) { toggle(folder) }
                    HorizontalDivider(Modifier.padding(start = 56.dp))
                }
                item { Note(stringResource(R.string.folders_note)) }
            }
        }

        if (setupMode) {
            Button(
                onClick = onDone,
                enabled = result != null && !scanning,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).heightIn(min = 52.dp),
            ) { Text(stringResource(R.string.setup_done), style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun FolderRow(folder: String, stat: FolderStat, excluded: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val where = stat.volumes.map {
        if (it == MediaStoreSync.VOLUME_INTERNAL) stringResource(R.string.volume_internal) else stringResource(R.string.volume_sd)
    }.distinct().joinToString(" · ")
    val status = if (excluded) stringResource(R.string.folder_excluded) else stringResource(R.string.folder_stat, stat.accepted, stat.total)
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(R.drawable.ic_folder), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(
                folder.ifEmpty { stringResource(R.string.folder_root) },
                style = MaterialTheme.typography.bodyLarge,
                color = if (excluded) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(where, status).filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = !excluded, onCheckedChange = { onToggle() }, enabled = enabled)
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun skippedText(r: SyncResult): String? {
    val parts = r.skipped.entries.sortedByDescending { it.value }.mapNotNull { (verdict, n) ->
        when (verdict) {
            ScanRules.Verdict.TOO_SHORT -> stringResource(R.string.skipped_short, n)
            ScanRules.Verdict.EXCLUDED_FOLDER -> stringResource(R.string.skipped_folder, n)
            ScanRules.Verdict.RECORDING -> stringResource(R.string.skipped_recording, n)
            ScanRules.Verdict.NOT_INCLUDED -> stringResource(R.string.skipped_not_included, n)
            ScanRules.Verdict.ACCEPT -> null
        }
    }
    return if (parts.isEmpty()) null else stringResource(R.string.skipped_summary, parts.joinToString(", "))
}
