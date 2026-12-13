package app.melobox.ui.library

import app.melobox.ui.common.albumDownloads
import kotlinx.coroutines.launch
import androidx.compose.runtime.produceState
import app.melobox.ui.common.CollectionMenu
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.ui.common.displayArtist
import app.melobox.ui.common.listPadding
import app.melobox.ui.Navigator
import app.melobox.ui.Route
import app.melobox.ui.common.Cover
import app.melobox.ui.common.ListRow
import app.melobox.ui.common.TrackNumber
import app.melobox.ui.common.formatDuration
import app.melobox.ui.common.LocalTrackMarks
import app.melobox.ui.common.playAll
import app.melobox.ui.common.playFrom
import app.melobox.ui.common.TrackMenu
import app.melobox.data.db.TrackEntity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumScreen(container: AppContainer, nav: Navigator, route: Route.Album) {
    val dao = container.database.trackDao()
    val albumTracks by remember(route) { dao.observeAlbumTracks(route.artistKey, route.albumKey) }.collectAsState(initial = emptyList())
    val hidden = LocalTrackMarks.current.hidden
    val tracks = remember(albumTracks, hidden) { albumTracks.filter { it.id !in hidden } }
    val state by container.player.state.collectAsState()
    val favorites by remember { container.database.userDataDao().observeFavoriteIds() }.collectAsState(initial = emptyList())
    val favoriteSet = remember(favorites) { favorites.toHashSet() }
    var menuFor by remember { mutableStateOf<TrackEntity?>(null) }
    menuFor?.let { TrackMenu(container, nav, it, playlist = null, onDismiss = { menuFor = null }) }
    val first = tracks.firstOrNull()
    val albumTitle = first?.album.orEmpty()
    val artist = first?.let { displayArtist(it.albumArtist) ?: it.artist }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    val multiDisc = tracks.mapNotNull { it.discNumber }.distinct().size > 1
    var albumMenu by remember { mutableStateOf(false) }
    if (albumMenu) CollectionMenu(albumTitle, artist, tracks, R.plurals.dl_album_n, container) { albumMenu = false }

    Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
        TopAppBar(
            // The title appears once the big header has scrolled away.
            title = { if (scroll.state.overlappedFraction > 0f) Text(albumTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = { nav.pop() }) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cd_back)) }
            },
            actions = {
                IconButton(onClick = { albumMenu = true }) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.cd_more)) }
            },
            scrollBehavior = scroll,
        )
        LazyColumn(contentPadding = listPadding(bottom = 16.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(route.albumKey + route.artistKey, albumTitle, Modifier.size(240.dp), RoundedCornerShape(16.dp), fontSize = 48, artUri = first?.coverUri)
                    Text(
                        albumTitle,
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    if (artist != null) {
                        Text(
                            artist,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp).clickable(enabled = route.artistKey != null) {
                                route.artistKey?.let { nav.push(Route.Artist(it, artist)) }
                            },
                        )
                    }
                    val totalMs = tracks.sumOf { it.durationMs }
                    Text(
                        listOfNotNull(
                            tracks.mapNotNull { it.year }.maxOrNull()?.toString(),
                            pluralStringResource(R.plurals.tracks, tracks.size, tracks.size),
                            stringResource(R.string.minutes_short, (totalMs / 60_000).toInt()),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { container.player.playAll(tracks, albumInOrder = true) }, enabled = tracks.isNotEmpty()) {
                            Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.play))
                        }
                        FilledTonalButton(
                            onClick = { container.player.playAll(tracks, shuffle = true) },
                            enabled = tracks.isNotEmpty(),
                        ) {
                            Icon(painterResource(R.drawable.ic_shuffle), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.shuffle))
                        }
                    }
                }
            }
            itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                if (multiDisc && (i == 0 || tracks[i - 1].discNumber != t.discNumber)) {
                    Text(
                        stringResource(R.string.disc_n, t.discNumber ?: 1),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                    )
                }
                val playing = state.trackId == t.id
                ListRow(
                    title = t.title,
                    // Show the track artist only where it differs from the album artist (features).
                    subtitle = t.artist?.takeIf { it != artist },
                    highlighted = playing,
                    leading = { TrackNumber(t.trackNumber, playing) },
                    trailing = formatDuration(t.durationMs),
                    favorite = t.id in favoriteSet,
                    disliked = t.id in LocalTrackMarks.current.disliked,
                    onMore = { menuFor = t },
                    onClick = { container.player.playFrom(tracks, i, albumInOrder = true) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistScreen(container: AppContainer, nav: Navigator, route: Route.Artist) {
    val albums by remember(route) { container.database.trackDao().observeArtistAlbums(route.key) }.collectAsState(initial = emptyList())
    var artistMenu by remember { mutableStateOf(false) }
    // The artist's tracks, for album counts without the hidden copies.
    val artistTracksForCounts by produceState(emptyList<TrackEntity>(), route, albums) { value = container.database.trackDao().getByAlbumArtist(route.key) }
    val name = displayArtist(route.name) ?: route.name
    if (artistMenu) {
        val tracks by produceState<List<TrackEntity>?>(null, route) { value = container.database.trackDao().getByAlbumArtist(route.key) }
        CollectionMenu(name, null, tracks, R.plurals.dl_artist_n, container) { artistMenu = false }
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = { nav.pop() }) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cd_back)) }
            },
            actions = {
                IconButton(onClick = { artistMenu = true }) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.cd_more)) }
            },
        )
        // Tracks are read on tap: the screen itself only needs the albums.
        fun playArtist(shuffle: Boolean) = container.appScope.launch {
            container.player.playAll(container.database.trackDao().getByAlbumArtist(route.key), shuffle = shuffle)
        }
        if (albums.isNotEmpty()) {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { playArtist(shuffle = false) }) {
                    Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.play_all))
                }
                FilledTonalButton(onClick = { playArtist(shuffle = true) }) {
                    Icon(painterResource(R.drawable.ic_shuffle), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.shuffle))
                }
            }
        }
        val duplicates by container.duplicates.collectAsState()
        val shownAlbums = remember(albums, duplicates) {
            if (duplicates.isEmpty) albums else {
                val hiddenTracks = artistTracksForCounts
                val perAlbum = duplicates.hiddenPerAlbum(hiddenTracks)
                albums.map { a -> perAlbum[a.albumArtistKey to a.albumKey]?.let { a.copy(trackCount = a.trackCount - it) } ?: a }
            }
        }
        val marks = LocalTrackMarks.current
        val downloads = remember(artistTracksForCounts, marks) { albumDownloads(artistTracksForCounts, marks.hidden) }
        AlbumGrid(shownAlbums, showArtist = false, downloads = downloads) { nav.push(Route.Album(it.albumArtistKey, it.albumKey)) }
    }
}
