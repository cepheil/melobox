package app.melobox.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.data.backup.BackupCodec
import app.melobox.data.backup.BackupFormatException
import app.melobox.data.backup.ImportReport
import app.melobox.data.backup.LibraryBackup
import app.melobox.data.backup.PresetBackup
import app.melobox.player.sound.EQ_FREQUENCIES
import app.melobox.player.sound.EQ_MAX_DB
import app.melobox.player.sound.EqPreset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings → Backup: export favorites, playlists and EQ presets to one file, import it back. */
@Composable
fun BackupSection(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<ImportReport?>(null) }
    val backup = remember { LibraryBackup(container.database) }
    val savedMsg = stringResource(R.string.backup_saved)
    val failedMsg = stringResource(R.string.backup_failed)
    val notMeloboxMsg = stringResource(R.string.backup_not_melobox)

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val presets = container.soundSettings.config.first().userPresets.map { PresetBackup(it.name.orEmpty(), it.preampDb, it.bands) }
                val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
                val text = BackupCodec.encode(backup.export(presets, "Melobox $version", System.currentTimeMillis()))
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("no stream")
                }
                Toast.makeText(context, savedMsg, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, failedMsg.format(e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: error("no stream")
                }
                val b = BackupCodec.decode(text)
                val r = backup.import(b, System.currentTimeMillis())
                report = r.copy(presetsImported = importPresets(container, b.eqPresets))
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupFormatException) {
                Toast.makeText(context, failedMsg.format(notMeloboxMsg), Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, failedMsg.format(e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
            }
        }
    }

    Column {
        Text(
            stringResource(R.string.backup_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
        )
        BackupRow(R.drawable.ic_save_alt, stringResource(R.string.backup_export), stringResource(R.string.backup_export_sub)) {
            exportLauncher.launch("melobox-backup-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + ".json")
        }
        BackupRow(R.drawable.ic_restore, stringResource(R.string.backup_import), stringResource(R.string.backup_import_sub)) {
            // Some file managers label .json oddly; accept any file and let the format check decide.
            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
        }
    }

    report?.let { r ->
        AlertDialog(
            onDismissRequest = { report = null },
            title = { Text(stringResource(R.string.backup_import_done)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.backup_report_favorites, r.favoritesFound, r.favoritesTotal))
                    Text(stringResource(R.string.backup_report_playlists, r.playlistsCreated))
                    if (r.playlistsAlreadyThere > 0) Text(stringResource(R.string.backup_report_playlists_same, r.playlistsAlreadyThere))
                    if (r.playlistTracksTotal > 0) Text(stringResource(R.string.backup_report_playlist_tracks, r.playlistTracksFound, r.playlistTracksTotal))
                    Text(stringResource(R.string.backup_report_presets, r.presetsImported))
                    if (r.tracksMissing > 0) {
                        Text(
                            stringResource(R.string.backup_report_missing, r.tracksMissing),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { report = null }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
}

/** Adds presets whose names are new; existing ones are left alone. Returns how many were added. */
private suspend fun importPresets(container: AppContainer, presets: List<PresetBackup>): Int {
    var added = 0
    container.soundSettings.update { s ->
        val names = s.userPresets.mapNotNull { it.name?.lowercase() }.toMutableSet()
        val fresh = presets.filter { it.bands.size == EQ_FREQUENCIES.size && names.add(it.name.lowercase()) }.map { p ->
            EqPreset(
                id = "u" + UUID.randomUUID().toString().take(8),
                name = p.name.take(40),
                bands = p.bands.map { it.coerceIn(-EQ_MAX_DB, EQ_MAX_DB) },
                preampDb = p.preampDb.coerceIn(-EQ_MAX_DB, 6f),
            )
        }
        added = fresh.size
        s.copy(userPresets = s.userPresets + fresh)
    }
    return added
}

@Composable
private fun BackupRow(icon: Int, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
