package app.melobox.ui.library

import app.melobox.ui.common.CollectionMenu
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import app.melobox.ui.common.playTracks
import app.melobox.ui.common.unavailableReason
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.ui.common.listPadding
import app.melobox.data.db.TrackEntity
import app.melobox.ui.Navigator
import app.melobox.ui.Route
import app.melobox.ui.common.Cover
import app.melobox.ui.common.EmptyState
import app.melobox.ui.common.HeartRed
import app.melobox.ui.common.ListRow
import app.melobox.ui.common.NameDialog
import app.melobox.ui.common.PlaylistContext
import app.melobox.ui.common.SmallCover
import app.melobox.ui.common.TrackCover
import app.melobox.ui.common.TrackMenu
import app.melobox.ui.common.formatDuration
import app.melobox.ui.common.toPlayItems
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlinx.coroutines.launch

/** Route id of the "Favorites" smart playlist; real playlists have positive ids. */
const val FAVORITES_PLAYLIST_ID = -1L

@Composable
private fun IconTile(icon: Int, tint: Color, background: Color) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(background), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, tint = tint)
    }
}

@Composable
fun PlaylistsTab(container: AppContainer, nav: Navigator) {
    val db = container.database
    val playlists by remember { db.playlistDao().observePlaylists() }.collectAsState(initial = emptyList())
    val favoriteCount by remember { db.userDataDao().observeFavoriteCount() }.collectAsState(initial = 0)
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }

    LazyColumn(contentPadding = listPadding(top = 8.dp, bottom = 8.dp)) {
        item {
            ListRow(
                title = stringResource(R.string.new_playlist),
                subtitle = null,
                leading = { IconTile(R.drawable.ic_add, MaterialTheme.colorScheme.onPrimaryContainer, MaterialTheme.colorScheme.primaryContainer) },
                onClick = { creating = true },
            )
        }
        item {
            ListRow(
                title = stringResource(R.string.favorites),
                subtitle = pluralStringResource(R.plurals.tracks, favoriteCount, favoriteCount),
                leading = { IconTile(R.drawable.ic_heart, HeartRed, HeartRed.copy(alpha = 0.15f)) },
                onClick = { nav.push(Route.Playlist(FAVORITES_PLAYLIST_ID)) },
            )
        }
        items(playlists, key = { it.id }) { p ->
            ListRow(
                title = p.name,
                subtitle = pluralStringResource(R.plurals.tracks, p.trackCount, p.trackCount),
                leading = { Cover("playlist" + p.id, p.name, Modifier.size(48.dp), RoundedCornerShape(8.dp), fontSize = 14) },
                onClick = { nav.push(Route.Playlist(p.id)) },
            )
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
                scope.launch { nav.push(Route.Playlist(db.playlistDao().create(name, System.currentTimeMillis()))) }
            },
        )
    }
}

/** One row of a playlist screen: the track plus its entry id inside a user playlist. */
private data class Entry(val track: TrackEntity, val entryId: Long?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(container: AppContainer, nav: Navigator, route: Route.Playlist) {
    val db = container.database
    val isFavorites = route.id == FAVORITES_PLAYLIST_ID
    val entries by remember(route) {
        if (isFavorites) {
            db.userDataDao().observeFavorites().map { list -> list.map { Entry(it, null) } }
        } else {
            db.playlistDao().observeTracks(route.id).map { list -> list.map { Entry(it.track, it.entryId) } }
        }
    }.collectAsState(initial = null)
    val playlists by remember { db.playlistDao().observePlaylists() }.collectAsState(initial = emptyList())
    val name = if (isFavorites) stringResource(R.string.favorites) else playlists.firstOrNull { it.id == route.id }?.name.orEmpty()
    val state by container.player.state.collectAsState()
    val scope = rememberCoroutineScope()
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<Entry?>(null) }
    val tracks = entries?.map { it.track }.orEmpty()
    val context = LocalContext.current
    var playlistMenu by remember { mutableStateOf(false) }
    if (playlistMenu) CollectionMenu(name, null, tracks, R.plurals.dl_playlist_n, container) { playlistMenu = false }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = { nav.pop() }) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cd_back)) }
            },
            actions = {
                if (!isFavorites) {
                    IconButton(onClick = { renaming = true }) { Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.rename)) }
                    IconButton(onClick = { deleting = true }) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.delete)) }
                }
                IconButton(onClick = { playlistMenu = true }) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.cd_more)) }
            },
        )
        val list = entries ?: return@Column
        if (list.isEmpty()) {
            EmptyState(stringResource(if (isFavorites) R.string.favorites_empty else R.string.playlist_empty))
            return@Column
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { container.player.playTracks(tracks) }, enabled = tracks.any { it.available }) {
                Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.play))
            }
            FilledTonalButton(onClick = { container.player.playTracks(tracks, index = -1, shuffle = true) }, enabled = tracks.any { it.available }) {
                Icon(painterResource(R.drawable.ic_shuffle), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.shuffle))
            }
        }
        // The list shown while dragging: rows move here first, the database gets one move on drop.
        var shown by remember { mutableStateOf(list) }
        var dragFrom by remember { mutableStateOf<Int?>(null) }
        LaunchedEffect(list) { if (dragFrom == null) shown = list }
        val lazyState = rememberLazyListState()
        val haptics = LocalHapticFeedback.current
        val reorder = rememberReorderableLazyListState(lazyState) { from, to ->
            shown = shown.toMutableList().apply { add(to.index, removeAt(from.index)) }
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
        val canReorder = !isFavorites

        LazyColumn(state = lazyState, contentPadding = listPadding(bottom = 8.dp)) {
            itemsIndexed(shown, key = { _, e -> e.entryId ?: -e.track.id - 1 }) { i, e ->
                val t = e.track
                val reason = unavailableReason(t)
                ReorderableItem(reorder, key = e.entryId ?: -t.id - 1, enabled = canReorder) { dragging ->
                    Surface(shadowElevation = if (dragging) 6.dp else 0.dp, color = MaterialTheme.colorScheme.surface) {
                        ListRow(
                            title = t.title,
                            subtitle = reason ?: listOfNotNull(t.artist, t.album).joinToString(" — "),
                            highlighted = state.trackId == t.id,
                            leading = { TrackCover(t) },
                            trailing = formatDuration(t.durationMs),
                            unavailable = reason != null,
                            onClick = {
                                if (reason != null) Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                                else container.player.playTracks(shown.map { it.track }, i)
                            },
                            onMore = { menuFor = e },
                            end = if (!canReorder) null else {
                                {
                                    Icon(
                                        painterResource(R.drawable.ic_drag_handle),
                                        stringResource(R.string.cd_reorder),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(40.dp).padding(8.dp).draggableHandle(
                                            onDragStarted = {
                                                dragFrom = shown.indexOf(e)
                                                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                            },
                                            onDragStopped = {
                                                val from = dragFrom
                                                val to = shown.indexOf(e)
                                                dragFrom = null
                                                if (from != null && to >= 0 && from != to) {
                                                    scope.launch { db.playlistDao().move(route.id, from, to, System.currentTimeMillis()) }
                                                }
                                                haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                            },
                                        ),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    menuFor?.let { e ->
        TrackMenu(
            container, nav, e.track,
            playlist = e.entryId?.let { PlaylistContext(route.id, it) },
            onDismiss = { menuFor = null },
        )
    }
    if (renaming) {
        NameDialog(
            title = stringResource(R.string.rename),
            initial = name,
            confirm = stringResource(R.string.save),
            onDismiss = { renaming = false },
            onConfirm = { n ->
                renaming = false
                scope.launch { db.playlistDao().rename(route.id, n, System.currentTimeMillis()) }
            },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_playlist_title, name)) },
            text = { Text(stringResource(R.string.delete_playlist_text)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    scope.launch { db.playlistDao().delete(route.id) }
                    nav.pop()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
