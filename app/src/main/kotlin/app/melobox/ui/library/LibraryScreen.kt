package app.melobox.ui.library

import app.melobox.ui.common.Wordmark
import app.melobox.ui.DemoShots
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AssistChip
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import app.melobox.ui.common.LocalTrackMarks
import app.melobox.ui.common.LibraryFilter
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.RadioButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.lazy.rememberLazyListState
import app.melobox.data.TrackSort
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.launch
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.ui.common.displayArtist
import app.melobox.ui.common.listPadding
import app.melobox.data.db.AlbumRow
import app.melobox.ui.Navigator
import app.melobox.ui.Route
import app.melobox.ui.common.Cover
import app.melobox.ui.common.EmptyState
import app.melobox.ui.common.ListRow
import app.melobox.ui.common.SmallCover
import app.melobox.ui.common.TrackCover
import app.melobox.ui.common.formatDuration
import app.melobox.ui.common.toPlayItems
import app.melobox.ui.common.TrackMenu
import app.melobox.data.db.TrackEntity
import androidx.compose.runtime.mutableStateOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(container: AppContainer, nav: Navigator, showTopActions: Boolean = false) {
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    val appearance by container.appearance.collectAsState()
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { DemoShots.libraryTab.collect { t -> if (t != null) { tab = t; DemoShots.libraryTab.value = null } } }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    val scanning by container.libraryRefresher.scanning.collectAsState()

    Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
        TopAppBar(
            title = { Wordmark() },
            actions = {
                if (tab == 0 && appearance != null) {
                    val grid = appearance!!.albumsAsGrid
                    IconButton(onClick = { scope.launch { container.appearanceSettings.update { it.copy(albumsAsGrid = !grid) } } }) {
                        Icon(
                            painterResource(if (grid) R.drawable.ic_view_list else R.drawable.ic_view_grid),
                            stringResource(if (grid) R.string.view_as_list else R.string.view_as_grid),
                        )
                    }
                }
                // Without the bottom bar its destinations move up here.
                if (showTopActions) {
                    IconButton(onClick = { nav.push(Route.Search) }) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.nav_search)) }
                    IconButton(onClick = { nav.push(Route.Downloads) }) { Icon(painterResource(R.drawable.ic_download), stringResource(R.string.nav_downloads)) }
                    IconButton(onClick = { nav.push(Route.Settings) }) { Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.nav_settings)) }
                }
            },
            scrollBehavior = scroll,
        )
        // Scrollable: labels keep their natural width on one line ("Исполнители" doesn't fit a quarter of the screen).
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
            listOf(R.string.tab_albums, R.string.tab_tracks, R.string.tab_artists, R.string.tab_playlists).forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(label), maxLines = 1, softWrap = false) })
            }
        }
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (tab == 0 || tab == 1) {
            val sortSetting by remember { container.librarySettings.trackSort }.collectAsState(initial = null)
            val all by remember { container.database.trackDao().observeAll() }.collectAsState(initial = null)
            val marks = LocalTrackMarks.current
            // Tracks on the Tracks tab, albums on the Albums tab.
            val counts = remember(all, marks, tab) {
                all?.let { list ->
                    LibraryFilter.entries.associateWith { f ->
                        val matching = list.filter { f.keep(it, marks) }
                        if (tab == 1) matching.size else matching.mapTo(HashSet()) { it.albumArtistKey to it.albumKey }.count { it.second != null }
                    }
                }
            }
            FilterRow(
                filter = filter,
                counts = counts,
                onFilter = { filter = it },
                sort = if (tab == 1) sortSetting else null,
                onSort = { s, r -> scope.launch { container.librarySettings.setTrackSort(s, r) } },
            )
        }
        when (tab) {
            0 -> AlbumsGrid(container, nav, asGrid = appearance?.albumsAsGrid ?: true, filter = filter)
            1 -> TracksList(container, nav, filter)
            2 -> ArtistsList(container, nav)
            else -> PlaylistsTab(container, nav)
        }
    }
}

@Composable
private fun AlbumsGrid(container: AppContainer, nav: Navigator, asGrid: Boolean, filter: LibraryFilter) {
    val albums by remember { container.database.trackDao().observeAlbums() }.collectAsState(initial = null)
    val tracks by remember { container.database.trackDao().observeAll() }.collectAsState(initial = null)
    val marks = LocalTrackMarks.current
    // An album is in a category when at least one of its tracks is.
    val allowed = remember(tracks, filter, marks) {
        if (filter == LibraryFilter.ALL) null
        else tracks?.filter { filter.keep(it, marks) }?.mapTo(HashSet()) { it.albumArtistKey to it.albumKey }
    }
    val all = albums ?: return
    if (all.isEmpty()) return EmptyState(stringResource(R.string.library_empty))
    if (filter != LibraryFilter.ALL && allowed == null) return
    val list = remember(all, allowed) { if (allowed == null) all else all.filter { (it.albumArtistKey to it.albumKey) in allowed } }
    if (list.isEmpty()) return EmptyState(stringResource(R.string.filter_empty))
    val open = { a: AlbumRow -> nav.push(Route.Album(a.albumArtistKey, a.albumKey)) }
    if (asGrid) {
        AlbumGrid(list, showArtist = true, onClick = open)
    } else {
        LazyColumn(contentPadding = listPadding(top = 8.dp, bottom = 8.dp)) {
            items(list, key = { "${it.albumArtistKey}\u0000${it.albumKey}" }) { a ->
                ListRow(
                    title = a.album,
                    subtitle = listOfNotNull(displayArtist(a.albumArtist) ?: stringResource(R.string.unknown_artist), a.year?.toString()).joinToString(" · "),
                    leading = { Cover(a.albumKey + a.albumArtistKey, a.album, Modifier.size(56.dp), RoundedCornerShape(8.dp), fontSize = 16, artUri = a.coverUri) },
                    trailing = pluralStringResource(R.plurals.tracks, a.trackCount, a.trackCount),
                    onClick = { open(a) },
                )
            }
        }
    }
}

@Composable
fun AlbumGrid(albums: List<AlbumRow>, showArtist: Boolean, onClick: (AlbumRow) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 150.dp),
        contentPadding = listPadding(top = 16.dp, bottom = 16.dp, horizontal = 16.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
    ) {
        items(albums, key = { "${it.albumArtistKey}\u0000${it.albumKey}" }) { album ->
            Column(Modifier.clickable { onClick(album) }) {
                Cover(album.albumKey + album.albumArtistKey, album.album, Modifier.fillMaxWidth(), artUri = album.coverUri)
                Text(
                    album.album,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
                val sub = if (showArtist) {
                    listOfNotNull(displayArtist(album.albumArtist) ?: stringResource(R.string.unknown_artist), album.year?.toString())
                } else {
                    listOfNotNull(album.year?.toString(), pluralStringResource(R.plurals.tracks, album.trackCount, album.trackCount))
                }
                Text(
                    sub.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TracksList(container: AppContainer, nav: Navigator, filter: LibraryFilter) {
    val tracks by remember { container.database.trackDao().observeAll() }.collectAsState(initial = null)
    val favorites by remember { container.database.userDataDao().observeFavoriteIds() }.collectAsState(initial = emptyList())
    val favoriteSet = remember(favorites) { favorites.toHashSet() }
    var menuFor by remember { mutableStateOf<TrackEntity?>(null) }
    menuFor?.let { TrackMenu(container, nav, it, playlist = null, onDismiss = { menuFor = null }) }
    val state by container.player.state.collectAsState()
    val sortSetting by remember { container.librarySettings.trackSort }.collectAsState(initial = null)
    val (sort, reverse) = sortSetting ?: return
    val all = tracks ?: return
    if (all.isEmpty()) return EmptyState(stringResource(R.string.library_empty))
    val marks = LocalTrackMarks.current
    val list = remember(all, sort, reverse, filter, marks) { sort.sort(all.filter { filter.keep(it, marks) }, reverse) }
    if (list.isEmpty()) return EmptyState(stringResource(R.string.filter_empty))
    val listState = rememberLazyListState()
    LaunchedEffect(sort, reverse, filter) { listState.scrollToItem(0) }
    LazyColumn(state = listState, contentPadding = listPadding(top = 0.dp, bottom = 8.dp)) {
        itemsIndexed(list, key = { _, t -> t.id }) { i, t ->
            ListRow(
                title = t.title,
                subtitle = listOfNotNull(t.artist, t.album).joinToString(" — "),
                highlighted = state.trackId == t.id,
                leading = { TrackCover(t) },
                trailing = formatDuration(t.durationMs),
                favorite = t.id in favoriteSet,
                onMore = { menuFor = t },
                onClick = { container.player.play(list.toPlayItems(), i) },
            )
        }
    }
}

private val TrackSort.label: Int get() = when (this) {
    TrackSort.TITLE -> R.string.sort_title
    TrackSort.ARTIST -> R.string.sort_artist
    TrackSort.ALBUM -> R.string.sort_album
    TrackSort.DATE_ADDED -> R.string.sort_added
    TrackSort.YEAR -> R.string.sort_year
    TrackSort.DURATION -> R.string.sort_duration
}

/** Short names for the pinned chip; the menu shows the full ones. */
private val TrackSort.shortLabel: Int get() = when (this) {
    TrackSort.TITLE -> R.string.sort_title_short
    TrackSort.ARTIST -> R.string.sort_artist_short
    TrackSort.ALBUM -> R.string.sort_album_short
    TrackSort.DATE_ADDED -> R.string.sort_added_short
    TrackSort.YEAR -> R.string.sort_year_short
    TrackSort.DURATION -> R.string.sort_duration_short
}

/**
 * One row over albums and tracks: the sort chip pinned on the left (tracks only), then the
 * library categories, which scroll.
 */
@Composable
private fun FilterRow(
    filter: LibraryFilter,
    counts: Map<LibraryFilter, Int>?,
    onFilter: (LibraryFilter) -> Unit,
    sort: Pair<TrackSort, Boolean>?,
    onSort: (TrackSort, Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (sort != null) {
            TrackSortChip(sort.first, sort.second, onSort)
            VerticalDivider(Modifier.height(24.dp))
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = if (sort != null) 8.dp else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(LibraryFilter.entries) { f ->
                FilterChip(
                    selected = f == filter,
                    onClick = { onFilter(f) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(f.label))
                            counts?.get(f)?.let { n ->
                                Text(
                                    " $n",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                )
                            }
                        }
                    },
                    leadingIcon = f.icon?.let { ic -> { Icon(painterResource(ic), null, Modifier.size(18.dp)) } },
                )
            }
        }
    }
}

/** "≡ Title ↑" chip with a menu of orders and a reverse switch. */
@Composable
private fun TrackSortChip(sort: TrackSort, reverse: Boolean, onChange: (TrackSort, Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 16.dp, end = 8.dp)) {
        AssistChip(
            onClick = { open = true },
            label = { Text(stringResource(sort.shortLabel) + if (reverse) " ↑" else "") },
            leadingIcon = { Icon(painterResource(R.drawable.ic_sort), stringResource(R.string.sort_by), Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            TrackSort.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(stringResource(s.label)) },
                    leadingIcon = { RadioButton(selected = s == sort, onClick = null) },
                    onClick = { open = false; onChange(s, reverse) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sort_reverse)) },
                trailingIcon = { Switch(checked = reverse, onCheckedChange = null) },
                onClick = { onChange(sort, !reverse) },
            )
        }
    }
}

@Composable
private fun ArtistsList(container: AppContainer, nav: Navigator) {
    val artists by remember { container.database.trackDao().observeArtists() }.collectAsState(initial = null)
    val list = artists ?: return
    if (list.isEmpty()) return EmptyState(stringResource(R.string.library_empty))
    LazyColumn(contentPadding = listPadding(top = 8.dp, bottom = 8.dp)) {
        items(list, key = { it.key }) { a ->
            ListRow(
                title = displayArtist(a.name) ?: a.name,
                subtitle = pluralStringResource(R.plurals.albums, a.albumCount, a.albumCount) + " · " +
                    pluralStringResource(R.plurals.tracks, a.trackCount, a.trackCount),
                leading = { Cover(a.key, a.name, Modifier.size(48.dp), CircleShape, fontSize = 16) },
                onClick = { nav.push(Route.Artist(a.key, a.name)) },
            )
        }
    }
}
