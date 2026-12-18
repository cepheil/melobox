package app.melobox.ui.common

import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.AlertDialog
import android.text.format.Formatter
import app.melobox.download.DownloadSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.data.db.TrackEntity
import app.melobox.model.TrackSource
import kotlinx.coroutines.launch

/** Per-track state the rows show as a badge: queued for download, fully in the stream cache. */
@Immutable
data class TrackMarks(
    val queued: Set<Long> = emptySet(),
    val cachedKeys: Set<String> = emptySet(),
    /** Downloaded, but the file is not there now (card removed): plays from the cloud. */
    val missing: Set<Long> = emptySet(),
    /** Marked "Don't like": dimmed in lists. */
    val disliked: Set<Long> = emptySet(),
    /** The other copy of a track that is on the phone and in the cloud: left out of lists. */
    val hidden: Set<Long> = emptySet(),
    /** A shown track that has such a hidden copy, and where that copy is. */
    val otherCopy: Map<Long, TrackSource> = emptyMap(),
    /** Letter badges of other people's collections (family access). */
    val badges: CollectionBadges = CollectionBadges(),
) {
    fun isCached(t: TrackEntity) = t.source == TrackSource.CLOUD && t.cloudKey in cachedKeys
    fun isMissing(t: TrackEntity) = t.source == TrackSource.DOWNLOADED && t.id in missing
}

/**
 * The same set for code outside composition ([toPlayItems]); kept in sync by MeloboxRoot.
 * A missing download is queued by its cloud URI instead of the absent file.
 */
object MissingFiles {
    @Volatile var ids: Set<Long> = emptySet()
}

/** "Don't like" track ids for [playAll] / [playFrom]; kept in sync by MeloboxRoot. */
object Dislikes {
    @Volatile var ids: Set<Long> = emptySet()
}

/** Hidden copies of tracks that are both on the phone and in the cloud; kept in sync by MeloboxRoot. */
object HiddenCopies {
    @Volatile var ids: Set<Long> = emptySet()
}

val LocalTrackMarks = staticCompositionLocalOf { TrackMarks() }

/** Library categories (single choice), shown as chips over albums and tracks. */
enum class LibraryFilter(val label: Int, val icon: Int?) {
    ALL(R.string.filter_all, null),
    ON_PHONE(R.string.filter_on_phone, R.drawable.ic_phone),
    DOWNLOADED(R.string.filter_downloaded, R.drawable.ic_download_done),
    /** Everything in the bucket, streamed or downloaded (downloads stay cloud tracks). */
    IN_CLOUD(R.string.filter_in_cloud, R.drawable.ic_cloud),
    /** Plays without network: files on the phone, downloads, and fully cached cloud tracks. */
    OFFLINE(R.string.filter_offline, R.drawable.ic_cloud_done);

    fun keep(t: TrackEntity, marks: TrackMarks): Boolean = when (this) {
        ALL -> true
        ON_PHONE -> t.source != TrackSource.CLOUD && !marks.isMissing(t)
        DOWNLOADED -> t.source == TrackSource.DOWNLOADED
        IN_CLOUD -> t.cloudKey != null
        OFFLINE -> (t.source != TrackSource.CLOUD && !marks.isMissing(t)) || marks.isCached(t)
    }
}

/** How much of an album's cloud tracks is on the phone; null for an album with no cloud tracks. */
sealed interface AlbumDownload {
    data object InCloud : AlbumDownload
    data class Partly(val downloaded: Int, val total: Int) : AlbumDownload
    data object Downloaded : AlbumDownload
}

/** [AlbumDownload] for every album of [tracks], keyed by (album artist key, album key). */
fun albumDownloads(tracks: List<TrackEntity>, hidden: Set<Long>): Map<Pair<String?, String?>, AlbumDownload> =
    tracks.filter { it.cloudKey != null && it.id !in hidden }
        .groupBy { it.albumArtistKey to it.albumKey }
        .mapValues { (_, cloud) ->
            val done = cloud.count { it.source == TrackSource.DOWNLOADED }
            when (done) {
                0 -> AlbumDownload.InCloud
                cloud.size -> AlbumDownload.Downloaded
                else -> AlbumDownload.Partly(done, cloud.size)
            }
        }

/** The badge on an album cover: ✓ downloaded, "7/12" partly, a cloud when nothing is on the phone. */
@Composable
fun AlbumDownloadBadge(state: AlbumDownload?, modifier: Modifier = Modifier) {
    when (state) {
        null -> Unit
        AlbumDownload.Downloaded -> Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, modifier = modifier) {
            Icon(painterResource(R.drawable.ic_download_done), stringResource(R.string.album_downloaded), Modifier.padding(4.dp).size(16.dp))
        }
        is AlbumDownload.Partly -> Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, modifier = modifier) {
            Row(Modifier.padding(start = 6.dp, end = 8.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_download), null, Modifier.size(14.dp))
                Text(
                    "${state.downloaded}/${state.total}",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(start = 2.dp).semantics { contentDescription = "" },
                )
            }
        }
        AlbumDownload.InCloud -> Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.45f), contentColor = Color.White, modifier = modifier) {
            Icon(painterResource(R.drawable.ic_cloud), stringResource(R.string.album_in_cloud), Modifier.padding(4.dp).size(16.dp))
        }
    }
}

/** Where a track is, for the line at the top of its menu. */
@Composable
fun whereLabel(t: TrackEntity, marks: TrackMarks): String = stringResource(
    when {
        t.id in marks.queued -> R.string.where_queued
        marks.isMissing(t) -> R.string.where_missing
        t.source == TrackSource.DOWNLOADED -> R.string.where_downloaded
        marks.isCached(t) -> R.string.where_cached
        t.source == TrackSource.CLOUD -> R.string.where_cloud
        t.source == TrackSource.CATALOG -> R.string.where_catalog
        else -> R.string.where_phone
    },
) + when (marks.otherCopy[t.id]) {
    null -> ""
    TrackSource.MEDIASTORE -> " · " + stringResource(R.string.where_also_phone)
    else -> " · " + stringResource(R.string.where_also_cloud)
}

/** Download, cancel and remove, with a toast and (once, Android 13+) the notification permission. */
class DownloadActions(
    val enqueue: (List<TrackEntity>) -> Unit,
    val cancel: (List<TrackEntity>) -> Unit,
    val remove: (List<TrackEntity>) -> Unit,
)

@Composable
fun rememberDownloadActions(container: AppContainer): DownloadActions {
    val context = LocalContext.current
    // The app's scope, not the composition's: menus call these and close at once, which would
    // cancel the coroutine between saving the queue row and scheduling the worker.
    val scope = container.appScope
    // Downloads work without it; the permission only lets the progress notification show.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val queuedFmt = stringResource(R.string.dl_toast_queued)
    val nothing = stringResource(R.string.dl_toast_nothing)
    val removed = stringResource(R.string.dl_toast_removed)
    return remember(container) {
        DownloadActions(
            enqueue = { tracks ->
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                scope.launch {
                    if (!container.downloads.settings.qualityChosen.first() && tracks.any { it.source == TrackSource.CLOUD }) {
                        QualityPrompt.pending.value = tracks
                    } else {
                        val n = container.downloads.enqueue(tracks)
                        Toast.makeText(context, if (n > 0) queuedFmt.format(n) else nothing, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            cancel = { tracks -> scope.launch { container.downloads.cancel(tracks.map { it.id }) } },
            remove = { tracks ->
                scope.launch {
                    container.downloads.remove(tracks)
                    Toast.makeText(context, removed, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}

/** Tracks waiting for the answer to "save space?"; the dialog lives in MeloboxRoot. */
object QualityPrompt {
    val pending = MutableStateFlow<List<TrackEntity>?>(null)
}

/** Likely lossless before download (it will be transcoded): FLAC, WAV, or an .m4a above 500 kbps (ALAC). */
fun TrackEntity.probablyLossless(): Boolean {
    val kbps = if (durationMs > 0) (sizeBytes ?: 0) * 8 / durationMs else 0
    val ext = cloudKey?.substringAfterLast('.', "")?.lowercase()
    return mimeType == "audio/flac" || ext == "flac" || ext == "wav" || ext == "aiff" || (ext == "m4a" && kbps > 500)
}

/** Size on the phone after download at [quality]; lossy files are kept as they are. */
fun estimateBytes(tracks: List<TrackEntity>, quality: Int): Long = tracks.sumOf { t ->
    if (quality > 0 && t.probablyLossless()) t.durationMs * quality / 8 else t.sizeBytes ?: 0
}

/** "Save space?" before the first download: sizes for each quality, Opus 160 suggested. */
@Composable
fun QualityDialog(container: AppContainer, tracks: List<TrackEntity>, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cloud = remember(tracks) { tracks.filter { it.source == TrackSource.CLOUD && it.available } }
    var quality by remember { mutableIntStateOf(DownloadSettings.DEFAULT_QUALITY) }
    val queuedFmt = stringResource(R.string.dl_toast_queued)
    fun size(b: Long) = Formatter.formatShortFileSize(context, b)
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.dl_save_title)) },
        text = {
            Column {
                Text(stringResource(R.string.dl_save_text), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.dl_save_compare, size(estimateBytes(cloud, 0)), size(estimateBytes(cloud, quality))),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                DownloadSettings.QUALITIES.forEach { q ->
                    Row(
                        Modifier.fillMaxWidth().clickable { quality = q }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = quality == q, onClick = { quality = q })
                        Text(qualityLabel(q) + if (q == DownloadSettings.DEFAULT_QUALITY) " · " + stringResource(R.string.dl_recommended) else "")
                    }
                }
                Text(
                    stringResource(R.string.dl_save_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    container.downloads.setQuality(quality)
                    val n = container.downloads.enqueue(tracks, quality)
                    Toast.makeText(context, queuedFmt.format(n), Toast.LENGTH_SHORT).show()
                    onDone()
                }
            }) { Text(stringResource(R.string.dl_start)) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun qualityLabel(q: Int): String = if (q == 0) stringResource(R.string.dl_quality_original) else stringResource(R.string.dl_quality_opus, q)

/** Download items for a set of tracks: album, playlist, artist. Shows only what applies. */
@Composable
fun DownloadMenuItems(tracks: List<TrackEntity>, marks: TrackMarks, actions: DownloadActions, downloadLabel: Int, quality: Int, onDone: () -> Unit) {
    val toDownload = tracks.filter { it.source == TrackSource.CLOUD && it.available && it.id !in marks.queued }
    val queued = tracks.filter { it.id in marks.queued }
    val downloaded = tracks.filter { it.source == TrackSource.DOWNLOADED }
    if (toDownload.isNotEmpty()) {
        SheetItem(R.drawable.ic_download, pluralStringResource(downloadLabel, toDownload.size, toDownload.size), qualityNote(toDownload, quality)) {
            actions.enqueue(toDownload); onDone()
        }
    }
    if (queued.isNotEmpty()) {
        SheetItem(R.drawable.ic_close, pluralStringResource(R.plurals.dl_cancel_n, queued.size, queued.size)) { actions.cancel(queued); onDone() }
    }
    if (downloaded.isNotEmpty()) {
        SheetItem(
            R.drawable.ic_delete,
            pluralStringResource(R.plurals.dl_remove_n, downloaded.size, downloaded.size),
            stringResource(R.string.dl_remove_sub),
            tint = MaterialTheme.colorScheme.error,
        ) { actions.remove(downloaded); onDone() }
    }
}

/** ⋮ sheet of an album, playlist or artist. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionMenu(
    title: String,
    subtitle: String?,
    tracks: List<TrackEntity>?,
    downloadLabel: Int,
    container: AppContainer,
    onDismiss: () -> Unit,
) {
    val marks = LocalTrackMarks.current
    val actions = rememberDownloadActions(container)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Column(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            val list = tracks
            if (list == null) {
                Text(stringResource(R.string.loading), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val before = list.size
                if (list.any { it.available }) {
                    val context = LocalContext.current
                    SheetItem(R.drawable.ic_queue_next, stringResource(R.string.play_next)) {
                        if (container.player.playNextTracks(list) > 0) {
                            Toast.makeText(context, R.string.play_next_done, Toast.LENGTH_SHORT).show()
                        }
                        onDismiss()
                    }
                    SheetItem(R.drawable.ic_add_queue, stringResource(R.string.add_to_queue)) {
                        if (container.player.addToQueueTracks(list) > 0) {
                            Toast.makeText(context, R.string.add_to_queue_done, Toast.LENGTH_SHORT).show()
                        }
                        onDismiss()
                    }
                }
                val quality by container.downloads.quality.collectAsState()
                DownloadMenuItems(list, marks, actions, downloadLabel, quality ?: DownloadSettings.DEFAULT_QUALITY, onDismiss)
                if (before > 0 && list.none { it.source != TrackSource.MEDIASTORE }) {
                    Text(stringResource(R.string.dl_all_on_phone), Modifier.padding(horizontal = 24.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** "Opus 160 · about 95 MB" for what a download would take. */
@Composable
fun qualityNote(tracks: List<TrackEntity>, quality: Int): String {
    val context = LocalContext.current
    val label = if (tracks.any { it.probablyLossless() }) qualityLabel(quality) else stringResource(R.string.dl_quality_original)
    return stringResource(R.string.dl_quality_size, label, Formatter.formatShortFileSize(context, estimateBytes(tracks, quality)))
}

@Composable
fun SheetItem(icon: Int, text: String, subtitle: String? = null, tint: Color? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Icon(painterResource(icon), null, tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant)
        Column {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = tint ?: MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
