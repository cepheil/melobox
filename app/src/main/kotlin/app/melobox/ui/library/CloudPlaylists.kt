package app.melobox.ui.library

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.data.db.CloudPlaylistItemRow
import app.melobox.data.db.CloudPlaylistRow
import app.melobox.data.db.TrackEntity
import app.melobox.ui.Navigator
import app.melobox.ui.Route
import app.melobox.ui.common.CollectionMenu
import app.melobox.ui.common.Cover
import app.melobox.ui.common.EmptyState
import app.melobox.ui.common.ListRow
import app.melobox.ui.common.LocalTrackMarks
import app.melobox.ui.common.SmallCover
import app.melobox.ui.common.TrackCover
import app.melobox.ui.common.TrackMenu
import app.melobox.ui.common.formatDuration
import app.melobox.ui.common.listPadding
import app.melobox.ui.common.CollectionBadgeDot
import app.melobox.ui.common.playAll
import app.melobox.ui.common.playFrom
import app.melobox.ui.common.unavailableReason
import kotlinx.coroutines.launch

/** A playlist from the cloud in the Playlists tab: its cover with a cloud badge, "From the cloud · N tracks". */
@Composable
fun CloudPlaylistRowItem(p: CloudPlaylistRow, nav: Navigator) {
    ListRow(
        title = p.name,
        subtitle = pluralStringResource(R.plurals.cloud_playlist_tracks, p.trackCount, p.trackCount),
        leading = {
            Box {
                Cover("cloudpl" + p.id, p.name, Modifier.size(48.dp), RoundedCornerShape(8.dp), fontSize = 14)
                LocalTrackMarks.current.badges.forCollection(p.collection)?.let { b ->
                    CollectionBadgeDot(b, Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-4).dp), size = 16.dp)
                }
                Icon(
                    painterResource(R.drawable.ic_cloud), null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp).size(18.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer).padding(2.dp),
                )
            }
        },
        onClick = { nav.push(Route.CloudPlaylist(p.id)) },
    )
}

/**
 * A playlist that Melobox for Windows keeps in the cloud. Read-only here: it changes on the
 * computer; "Make a copy" gives an ordinary playlist. Songs whose file isn't in the cloud (or
 * not found by the last refresh) are grey and don't play.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudPlaylistScreen(container: AppContainer, nav: Navigator, route: Route.CloudPlaylist) {
    val dao = container.database.cloudPlaylistDao()
    val playlist by remember(route) { dao.observePlaylist(route.id) }.collectAsState(initial = null)
    val items by remember(route) { dao.observeItems(route.id) }.collectAsState(initial = null)
    val name = playlist?.name.orEmpty()
    val tracks = items.orEmpty().mapNotNull { it.track }
    val missing = items.orEmpty().count { it.track?.available != true }
    val marks = LocalTrackMarks.current
    val state by container.player.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menuFor by remember { mutableStateOf<TrackEntity?>(null) }
    var playlistMenu by remember { mutableStateOf(false) }
    if (playlistMenu) CollectionMenu(name, null, tracks, R.plurals.dl_playlist_n, container) { playlistMenu = false }

    val copyName = stringResource(R.string.playlist_copy_name, name)
    val copied = stringResource(R.string.playlist_copied, copyName)
    val leftOut = pluralStringResource(R.plurals.playlist_copy_left_out, items.orEmpty().count { it.track == null }, items.orEmpty().count { it.track == null })
    fun copy() = scope.launch {
        val now = System.currentTimeMillis()
        val pl = container.database.playlistDao()
        val id = pl.create(copyName, now)
        pl.addTracks(id, tracks.map { it.id }, now)
        val skipped = items.orEmpty().any { it.track == null }
        Toast.makeText(context, if (skipped) "$copied\n$leftOut" else copied, Toast.LENGTH_LONG).show()
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = { nav.pop() }) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cd_back)) }
            },
            actions = {
                IconButton(onClick = { playlistMenu = true }) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.cd_more)) }
            },
        )
        val list = items ?: return@Column
        if (playlist == null) {
            // Gone from the cloud while open.
            EmptyState(stringResource(R.string.cloud_playlist_gone))
            return@Column
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)) {
            Text(
                stringResource(R.string.cloud_playlist_note) +
                    if (missing > 0) "\n" + pluralStringResource(R.plurals.cloud_playlist_missing, missing, missing) else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { copy() }) {
                Icon(painterResource(R.drawable.ic_copy), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.playlist_copy))
            }
        }
        if (list.isEmpty()) {
            EmptyState(stringResource(R.string.cloud_playlist_empty))
            return@Column
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { container.player.playAll(tracks) }, enabled = tracks.any { it.available }) {
                Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.play))
            }
            FilledTonalButton(onClick = { container.player.playAll(tracks, shuffle = true) }, enabled = tracks.any { it.available }) {
                Icon(painterResource(R.drawable.ic_shuffle), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.shuffle))
            }
        }
        val want = stringResource(R.string.cloud_playlist_want)
        LazyColumn(contentPadding = listPadding(bottom = 8.dp)) {
            itemsIndexed(list, key = { _, r -> r.item.id }) { _, r ->
                val t = r.track
                if (t == null) {
                    MissingSong(r, want, onClick = { Toast.makeText(context, want, Toast.LENGTH_SHORT).show() })
                } else {
                    val reason = unavailableReason(t)
                    ListRow(
                        title = t.title,
                        subtitle = reason ?: listOfNotNull(t.artist, t.album).joinToString(" — "),
                        highlighted = state.trackId == t.id,
                        leading = { TrackCover(t) },
                        trailing = formatDuration(t.durationMs),
                        unavailable = reason != null,
                        disliked = t.id in marks.disliked,
                        onClick = {
                            if (reason != null) Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                            else container.player.playFrom(tracks, tracks.indexOf(t))
                        },
                        onMore = { menuFor = t },
                    )
                }
            }
        }
    }

    menuFor?.let { t -> TrackMenu(container, nav, t, playlist = null, onDismiss = { menuFor = null }) }
}

/** A song with no file the phone knows: its names from the playlist, grey, "Not in the cloud yet". */
@Composable
private fun MissingSong(r: CloudPlaylistItemRow, want: String, onClick: () -> Unit) {
    val i = r.item
    ListRow(
        title = i.title,
        subtitle = listOfNotNull(i.artist, want).joinToString(" · "),
        leading = { SmallCover("want" + i.artist + i.album, i.album ?: i.title) },
        trailing = i.durationMs?.let { formatDuration(it) },
        unavailable = true,
        onClick = onClick,
    )
}
