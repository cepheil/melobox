package app.melobox.ui.common

import app.melobox.ui.explore.LicenseSheet
import app.melobox.data.catalog.Catalog
import app.melobox.download.DownloadSettings
import app.melobox.model.TrackSource
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.data.db.TrackEntity
import app.melobox.ui.Navigator
import app.melobox.ui.Route
import kotlinx.coroutines.launch

/** Set when the menu is opened from inside a user playlist: enables "Remove from playlist". */
data class PlaylistContext(val playlistId: Long, val entryId: Long)

/** Liked tracks get a red heart in light and dark themes alike. */
val HeartRed = Color(0xFFE5466B)

/** The ⋮ menu of a track: like, add to playlist, go to album or artist. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackMenu(
    container: AppContainer,
    nav: Navigator,
    track: TrackEntity,
    playlist: PlaylistContext?,
    onDismiss: () -> Unit,
) {
    val db = container.database
    // Not rememberCoroutineScope(): every action closes the sheet right away, and leaving
    // composition would cancel the write half-way (a download row saved but never scheduled).
    val scope = container.appScope
    val context = LocalContext.current
    var choosingPlaylist by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val isFavorite by remember(track.id) { db.userDataDao().observeIsFavorite(track.id) }.collectAsState(initial = false)
    val isDisliked by remember(track.id) { db.userDataDao().observeIsDisliked(track.id) }.collectAsState(initial = false)
    val playlists by remember { db.playlistDao().observePlaylists() }.collectAsState(initial = emptyList())
    val addedMessage = stringResource(R.string.added_to_playlist)
    val marks = LocalTrackMarks.current
    val downloads = rememberDownloadActions(container)
    val dlQuality by container.downloads.quality.collectAsState()
    val catalogInfo by remember(track.id) { db.catalogDao().observe(track.id) }.collectAsState(initial = null)
    var licenseOpen by remember { mutableStateOf(false) }
    catalogInfo?.let { info ->
        if (licenseOpen) LicenseSheet(
            container, nav, track.title, track.artist, track.album, info.license, Catalog.ofId(info.catalogId), info.pageUrl, info.artworkUrl,
            download = null, albumId = null, albumTitle = null, onDismiss = { licenseOpen = false; onDismiss() },
        )
    }

    fun addTo(id: Long, name: String) = scope.launch {
        db.playlistDao().addTracks(id, listOf(track.id), System.currentTimeMillis())
        Toast.makeText(context, addedMessage.format(name), Toast.LENGTH_SHORT).show()
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp).verticalScroll(rememberScrollState())) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TrackCover(track)
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(track.artist, track.album).joinToString(" — "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // Where the music is, and what can be done about it.
            Text(
                whereLabel(track, marks),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            if (!choosingPlaylist) {
                when {
                    track.id in marks.queued -> MenuItem(R.drawable.ic_close, stringResource(R.string.dl_cancel)) {
                        downloads.cancel(listOf(track)); onDismiss()
                    }
                    track.source == TrackSource.CLOUD && track.available ->
                        MenuItem(R.drawable.ic_download, stringResource(R.string.dl_track), subtitle = qualityNote(listOf(track), dlQuality ?: DownloadSettings.DEFAULT_QUALITY)) {
                            downloads.enqueue(listOf(track)); onDismiss()
                        }
                    track.source == TrackSource.CATALOG && catalogInfo?.downloadUrl != null ->
                        MenuItem(R.drawable.ic_download, stringResource(R.string.dl_track), subtitle = catalogInfo?.format) {
                            scope.launch { container.downloads.enqueue(listOf(track)) }; onDismiss()
                        }
                    track.source == TrackSource.DOWNLOADED ->
                        MenuItem(
                            R.drawable.ic_delete, stringResource(R.string.dl_remove),
                            subtitle = stringResource(if (catalogInfo != null) R.string.dl_remove_sub_catalog else R.string.dl_remove_sub),
                            tint = MaterialTheme.colorScheme.error,
                        ) {
                            downloads.remove(listOf(track)); onDismiss()
                        }
                }
                if (track.source == TrackSource.CATALOG) {
                    MenuItem(R.drawable.ic_remove, stringResource(R.string.cat_remove), tint = MaterialTheme.colorScheme.error) {
                        scope.launch { db.trackDao().delete(listOf(track.id)) }; onDismiss()
                    }
                }
                if (track.available) {
                    MenuItem(R.drawable.ic_queue_next, stringResource(R.string.play_next)) {
                        if (container.player.playNextTracks(listOf(track)) > 0) {
                            Toast.makeText(context, R.string.play_next_done, Toast.LENGTH_SHORT).show()
                        }
                        onDismiss()
                    }
                    MenuItem(R.drawable.ic_add_queue, stringResource(R.string.add_to_queue)) {
                        if (container.player.addToQueueTracks(listOf(track)) > 0) {
                            Toast.makeText(context, R.string.add_to_queue_done, Toast.LENGTH_SHORT).show()
                        }
                        onDismiss()
                    }
                }
                MenuItem(
                    if (isFavorite) R.drawable.ic_heart else R.drawable.ic_heart_outline,
                    stringResource(if (isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites),
                    tint = if (isFavorite) HeartRed else null,
                ) {
                    scope.launch { db.userDataDao().setFavorite(track.id, !isFavorite, System.currentTimeMillis()) }
                    onDismiss()
                }
                MenuItem(R.drawable.ic_heart_broken, stringResource(if (isDisliked) R.string.dont_like_remove else R.string.dont_like)) {
                    setDontLike(container, track.id, !isDisliked, context)
                    onDismiss()
                }
                MenuItem(R.drawable.ic_playlist_add, stringResource(R.string.add_to_playlist)) { choosingPlaylist = true }
                if (playlist != null) {
                    MenuItem(R.drawable.ic_remove, stringResource(R.string.remove_from_playlist)) {
                        scope.launch { db.playlistDao().removeEntry(playlist.playlistId, playlist.entryId, System.currentTimeMillis()) }
                        onDismiss()
                    }
                }
                track.albumKey?.let { albumKey ->
                    MenuItem(R.drawable.ic_album, stringResource(R.string.go_to_album)) {
                        onDismiss()
                        nav.push(Route.Album(track.albumArtistKey, albumKey))
                    }
                }
                if (catalogInfo != null) {
                    MenuItem(R.drawable.ic_info, stringResource(R.string.cat_license_title), subtitle = listOfNotNull(catalogInfo?.license?.name, Catalog.ofId(catalogInfo!!.catalogId)?.label).joinToString(" · ")) {
                        licenseOpen = true
                    }
                }
                track.albumArtistKey?.let { artistKey ->
                    MenuItem(R.drawable.ic_person, stringResource(R.string.go_to_artist)) {
                        onDismiss()
                        nav.push(Route.Artist(artistKey, track.albumArtist ?: track.artist.orEmpty()))
                    }
                }
            } else {
                MenuItem(R.drawable.ic_add, stringResource(R.string.new_playlist)) { creating = true }
                playlists.forEach { p ->
                    MenuItem(
                        R.drawable.ic_playlist_add,
                        p.name,
                        subtitle = pluralStringResource(R.plurals.tracks, p.trackCount, p.trackCount),
                    ) { addTo(p.id, p.name) }
                }
            }
        }
    }

    if (creating) {
        NameDialog(
            title = stringResource(R.string.new_playlist),
            initial = "",
            confirm = stringResource(R.string.create),
            onDismiss = { creating = false },
            onConfirm = { name ->
                creating = false
                scope.launch {
                    val id = db.playlistDao().create(name, System.currentTimeMillis())
                    addTo(id, name)
                }
            },
        )
    }
}

@Composable
private fun MenuItem(icon: Int, text: String, subtitle: String? = null, tint: Color? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Icon(painterResource(icon), null, tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant)
        Column {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A one-field dialog for naming things: new playlist, rename. */
@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                label = { Text(stringResource(R.string.playlist_name)) },
                singleLine = true,
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** [TrackMenu] for the track with [trackId], e.g. the one playing. Shows nothing until it's loaded. */
@Composable
fun TrackMenuById(container: AppContainer, nav: Navigator, trackId: Long, onDismiss: () -> Unit) {
    val track by produceState<TrackEntity?>(initialValue = null, trackId) {
        value = container.database.trackDao().get(trackId)
    }
    track?.let { TrackMenu(container, nav, it, playlist = null, onDismiss = onDismiss) }
}

/**
 * Marks or unmarks "Don't like" (taking back a like). Marking the track that plays skips to the
 * next one at once.
 */
fun setDontLike(container: AppContainer, trackId: Long, disliked: Boolean, context: android.content.Context) {
    container.appScope.launch {
        container.database.userDataDao().setDisliked(trackId, disliked, System.currentTimeMillis())
        if (disliked && container.player.state.value.trackId == trackId) container.player.next()
        Toast.makeText(context, if (disliked) R.string.dont_like_done else R.string.dont_like_removed, Toast.LENGTH_SHORT).show()
    }
}
