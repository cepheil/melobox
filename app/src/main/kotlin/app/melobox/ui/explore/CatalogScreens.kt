package app.melobox.ui.explore

import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.background
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.rememberSaveable
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.catalog.CatalogPage
import app.melobox.catalog.CatalogNowPlaying
import app.melobox.data.catalog.Catalog
import app.melobox.data.catalog.CatalogAlbum
import app.melobox.data.catalog.CatalogTrack
import app.melobox.data.catalog.License
import app.melobox.player.CatalogItem
import app.melobox.ui.Navigator
import app.melobox.ui.Route
import app.melobox.ui.common.Cover
import app.melobox.ui.common.EmptyState
import app.melobox.ui.common.ListRow
import app.melobox.ui.common.formatDuration
import app.melobox.ui.common.listPadding
import app.melobox.ui.common.openLink
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Genre chips of the Catalogs tab: label and the catalogs' tag. */
internal val CATALOG_TAGS = listOf(
    R.string.radio_tag_electronic to "electronic",
    R.string.radio_tag_ambient to "ambient",
    R.string.radio_tag_lofi to "lofi",
    R.string.radio_tag_classical to "classical",
    R.string.radio_tag_jazz to "jazz",
    R.string.radio_tag_rock to "rock",
)

private sealed interface CLoad<out T> {
    data object Loading : CLoad<Nothing>
    data object Failed : CLoad<Nothing>
    data class Done<T>(val value: T) : CLoad<T>
}

/** Streams [list] from [index] without adding anything to the library. */
internal fun playCatalog(container: AppContainer, list: List<CatalogTrack>, index: Int) {
    CatalogNowPlaying.tracks = list.associateBy { it.id }
    container.player.playCatalog(list.map { CatalogItem(it.id, it.streamUrl, it.title, it.artist, it.album, it.artworkUrl) }, index)
}

/** Adds [tracks] to the library and queues their download (in the original format). */
internal fun downloadCatalog(container: AppContainer, tracks: List<CatalogTrack>, onQueued: () -> Unit) {
    val catalogs = container.catalogs ?: return
    val todo = tracks.filter { it.downloadUrl != null }
    if (todo.isEmpty()) return
    container.appScope.launch {
        val ids = catalogs.addToLibrary(todo)
        container.downloads.enqueue(container.database.trackDao().getByIds(ids))
        onQueued()
    }
}

@Composable
internal fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** "author · CC BY-NC-SA 3.0 · Jamendo". */
private fun trackLine(t: CatalogTrack) = listOfNotNull(t.artist, t.license.name, t.catalog?.label).joinToString(" · ")

/** The Catalogs tab: albums (a strip) and tracks, popular or matching the search / genre. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun CatalogTab(container: AppContainer, nav: Navigator, query: String, tag: String?) {
    val catalogs = container.catalogs ?: return
    val inLibrary by remember { catalogs.inLibrary }.collectAsState(initial = emptyMap())
    val queued by container.downloads.queuedIds.collectAsState()
    val playing by container.player.state.collectAsState()
    val context = LocalContext.current
    val queuedMsg = stringResource(R.string.cat_downloading)
    var load by remember { mutableStateOf<CLoad<CatalogPage>>(catalogs.cachedPage(query, tag)?.let { CLoad.Done(it) } ?: CLoad.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf<CatalogTrack?>(null) }
    // "Albums" opens into every album as tiles, page by page, optionally from one catalog.
    var open by rememberSaveable { mutableStateOf(false) }
    var sourceKey by rememberSaveable { mutableStateOf<String?>(null) }
    val source = sourceKey?.let { Catalog.of(it) }
    // The pages loaded so far outlive this screen, so coming back from an album keeps them (and the scroll).
    val grid = remember(query, tag, sourceKey) { AlbumGrid.of("$query|$tag|$sourceKey") }
    val all = grid.albums
    var next by grid.next
    var more by grid.more
    var pageFailed by remember(query, tag, sourceKey) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(query, tag, attempt) {
        // Back from an album: the page is already known, show it at once (keeps the scroll position).
        catalogs.cachedPage(query, tag)?.let { load = CLoad.Done(it); return@LaunchedEffect }
        load = CLoad.Loading
        if (query.isNotBlank()) delay(450)
        load = runCatching { catalogs.page(query, tag) }.fold({ CLoad.Done(it) }, { CLoad.Failed })
    }
    sheet?.let { t ->
        LicenseSheet(
            container, nav, t.title, t.artist, t.album, t.license, t.catalog, t.pageUrl, t.artworkUrl,
            download = t.takeIf { it.downloadUrl != null && it.id !in inLibrary }?.let { listOf(it) },
            albumId = t.albumId, albumTitle = t.album,
            onDismiss = { sheet = null },
        )
    }
    when (val l = load) {
        CLoad.Loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) }
        CLoad.Failed -> Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.cat_failed), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
        }
        is CLoad.Done -> {
            val page = l.value
            if (page.albums.isEmpty() && page.tracks.isEmpty()) return EmptyState(stringResource(R.string.cat_none))
            val filtering = query.isNotBlank() || tag != null
            val sources = listOf(null to stringResource(R.string.cat_all_sources)) + Catalog.entries.map { it.key to it.label }
            val toggle = {
                open = !open
                scope.launch { listState.scrollToItem(0) }
                Unit
            }
            LazyColumn(state = listState, contentPadding = listPadding(bottom = 16.dp)) {
                if (open) {
                    // The header and source chips stay pinned so the grid can be closed from anywhere.
                    stickyHeader("albums-h") {
                        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                            AlbumsHeader(open = true, more = false, onToggle = toggle)
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(sources) { (key, label) ->
                                    FilterChip(selected = sourceKey == key, onClick = { sourceKey = key }, label = { Text(label) })
                                }
                            }
                        }
                    }
                    all.chunked(2).forEach { pair ->
                        item("g" + pair[0].id) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { a -> AlbumCard(a, Modifier.weight(1f)) { nav.push(Route.CatalogAlbum(a.id, a.title)) } }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    item("more") {
                        // Composed when scrolled into view: loads the next page, again while it stays in view.
                        if (more && !pageFailed) LaunchedEffect(next) {
                            runCatching { catalogs.albumPage(query, tag, source, next) }
                                .onSuccess { p ->
                                    val seen = all.mapTo(HashSet()) { it.id }
                                    all += p.albums.filter { seen.add(it.id) }
                                    more = p.more
                                    next++
                                }
                                .onFailure { pageFailed = true }
                        }
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            when {
                                pageFailed -> TextButton(onClick = { pageFailed = false }) { Text(stringResource(R.string.retry)) }
                                more -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text(stringResource(R.string.cat_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                all.isEmpty() -> Text(stringResource(R.string.cat_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                else -> Text(stringResource(R.string.cat_all_end, all.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    return@LazyColumn
                }
                if (page.albums.isNotEmpty()) {
                    item("albums-h") { AlbumsHeader(open = false, more = page.albums.size >= 16, onToggle = toggle) }
                    item("albums") {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(page.albums, key = { it.id }) { a -> AlbumCard(a, Modifier.width(132.dp)) { nav.push(Route.CatalogAlbum(a.id, a.title)) } }
                        }
                    }
                }
                if (page.tracks.isNotEmpty()) {
                    item("tracks-h") { Section(stringResource(if (filtering) R.string.cat_tracks else R.string.cat_popular)) }
                    page.tracks.forEachIndexed { i, t ->
                        item("t" + t.id) {
                            CatalogTrackRow(
                                t, inLibrary[t.id]?.let { it in queued }, t.id in inLibrary, playing.catalogId == t.id,
                                onPlay = { playCatalog(container, page.tracks, i) },
                                onDownload = { downloadCatalog(container, listOf(t)) { Toast.makeText(context, queuedMsg, Toast.LENGTH_SHORT).show() } },
                                onMore = { sheet = t },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** All albums loaded so far for one search; only the latest search is kept. */
private class AlbumGrid {
    val albums = mutableStateListOf<CatalogAlbum>()
    val next = mutableIntStateOf(0)
    val more = mutableStateOf(true)

    companion object {
        private var last: Pair<String, AlbumGrid>? = null
        fun of(key: String): AlbumGrid = last?.takeIf { it.first == key }?.second ?: AlbumGrid().also { last = key to it }
    }
}

/** "Albums" as a button: ▾ opens every album as tiles, ▴ closes them back into the strip. */
@Composable
private fun AlbumsHeader(open: Boolean, more: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.cat_albums), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (more) Text(
            stringResource(R.string.cat_n_plus, 16), style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp),
        )
        Spacer(Modifier.weight(1f))
        Icon(
            painterResource(R.drawable.ic_down),
            stringResource(if (open) R.string.cat_albums_close else R.string.cat_albums_open),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(8.dp).size(24.dp).rotate(if (open) 180f else 0f),
        )
    }
}

@Composable
private fun AlbumCard(a: CatalogAlbum, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        Cover(a.id, a.title, Modifier.fillMaxWidth(), RoundedCornerShape(12.dp), fontSize = 22, artUri = a.artworkUrl)
        Text(a.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(
            listOfNotNull(a.artist, a.catalog?.label).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A catalog track: author, licence and source on the second line. ↓ downloads it into the
 * library; ✓ once it is there; a spinner while queued.
 */
@Composable
private fun CatalogTrackRow(
    t: CatalogTrack,
    queued: Boolean?,
    inLibrary: Boolean,
    playing: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onMore: () -> Unit,
) {
    ListRow(
        title = t.title,
        subtitle = trackLine(t),
        onClick = onPlay,
        highlighted = playing,
        leading = { Cover(t.albumId ?: t.id, t.album ?: t.title, Modifier.size(48.dp), RoundedCornerShape(8.dp), fontSize = 14, artUri = t.artworkUrl) },
        trailing = formatDuration(t.durationMs),
        onMore = onMore,
        end = {
            when {
                queued == true -> Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
                inLibrary -> Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_download_done), stringResource(R.string.cat_in_library), tint = MaterialTheme.colorScheme.primary)
                }
                t.downloadUrl != null -> IconButton(onClick = onDownload) { Icon(painterResource(R.drawable.ic_download), stringResource(R.string.cat_download)) }
            }
        },
    )
}

/** A catalog album: listen, download all (with the size), the tracks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogAlbumScreen(container: AppContainer, nav: Navigator, route: Route.CatalogAlbum) {
    val catalogs = container.catalogs ?: return
    val inLibrary by remember { catalogs.inLibrary }.collectAsState(initial = emptyMap())
    val queued by container.downloads.queuedIds.collectAsState()
    val playing by container.player.state.collectAsState()
    val context = LocalContext.current
    val queuedMsg = stringResource(R.string.cat_downloading)
    var load by remember { mutableStateOf<CLoad<List<CatalogTrack>>>(CLoad.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf<CatalogTrack?>(null) }
    var albumSheet by remember { mutableStateOf(false) }
    LaunchedEffect(route.id, attempt) {
        load = CLoad.Loading
        load = runCatching { catalogs.albumTracks(route.id) }.fold({ CLoad.Done(it) }, { CLoad.Failed })
    }
    val tracks = (load as? CLoad.Done)?.value.orEmpty()
    val first = tracks.firstOrNull()
    sheet?.let { t ->
        LicenseSheet(
            container, nav, t.title, t.artist, t.album, t.license, t.catalog, t.pageUrl, t.artworkUrl,
            download = t.takeIf { it.downloadUrl != null && it.id !in inLibrary }?.let { listOf(it) },
            albumId = null, albumTitle = null, onDismiss = { sheet = null },
        )
    }
    if (albumSheet && first != null) {
        LicenseSheet(
            container, nav, route.title, first.albumArtist ?: first.artist, null, first.license, first.catalog, first.pageUrl, first.artworkUrl,
            download = tracks.filter { it.downloadUrl != null && it.id !in inLibrary }.ifEmpty { null },
            albumId = null, albumTitle = null, onDismiss = { albumSheet = false },
        )
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(route.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = { nav.pop() }) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cd_back)) } },
            actions = {
                if (first != null) IconButton(onClick = { albumSheet = true }) { Icon(painterResource(R.drawable.ic_info), stringResource(R.string.cat_license_title)) }
            },
        )
        when (val l = load) {
            CLoad.Loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) }
            CLoad.Failed -> Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.cat_failed), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
            }
            is CLoad.Done -> LazyColumn(contentPadding = listPadding(bottom = 16.dp)) {
                item("head") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Cover(route.id, route.title, Modifier.size(200.dp), RoundedCornerShape(16.dp), fontSize = 48, artUri = first?.artworkUrl)
                        Text(route.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
                        (first?.albumArtist ?: first?.artist)?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                        Text(
                            listOfNotNull(
                                first?.year?.toString(),
                                stringResource(R.string.cat_n_tracks, l.value.size),
                                first?.license?.name,
                                first?.catalog?.label,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp).clickable { albumSheet = true },
                        )
                        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { playCatalog(container, l.value, 0) }, enabled = l.value.isNotEmpty()) {
                                Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.cat_listen))
                            }
                            val left = l.value.filter { it.downloadUrl != null && it.id !in inLibrary }
                            if (left.isNotEmpty()) {
                                FilledTonalButton(onClick = { downloadCatalog(container, left) { Toast.makeText(context, queuedMsg, Toast.LENGTH_SHORT).show() } }) {
                                    Icon(painterResource(R.drawable.ic_download), null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.cat_download_album_size, sizeText(left.sumOf { it.sizeBytes ?: 0 })))
                                }
                            } else if (l.value.any { it.id in inLibrary }) {
                                FilledTonalButton(onClick = {}, enabled = false) {
                                    Icon(painterResource(R.drawable.ic_download_done), null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.cat_in_library))
                                }
                            }
                        }
                    }
                }
                l.value.forEachIndexed { i, t ->
                    item("t" + t.id) {
                        CatalogTrackRow(
                            t, inLibrary[t.id]?.let { it in queued }, t.id in inLibrary, playing.catalogId == t.id,
                            onPlay = { playCatalog(container, l.value, i) },
                            onDownload = { downloadCatalog(container, listOf(t)) { Toast.makeText(context, queuedMsg, Toast.LENGTH_SHORT).show() } },
                            onMore = { sheet = t },
                        )
                    }
                }
            }
        }
    }
}

/** What a licence lets the listener do, in plain words. */
@Composable
internal fun licenseRules(l: License): List<String> = when {
    l.publicDomain -> listOf(stringResource(R.string.lic_pd))
    !l.known -> listOf(stringResource(R.string.lic_unknown))
    else -> listOfNotNull(
        stringResource(if (l.noDerivatives) R.string.lic_by_nd else R.string.lic_by),
        if (l.shareAlike) stringResource(R.string.lic_sa) else null,
        if (l.nonCommercial) stringResource(R.string.lic_nc) else null,
    )
}

/**
 * "Author and license": author, source, licence and what it allows; download (with the size),
 * the album, the page on the catalog's site, the licence text. Attribution is what CC BY asks for.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LicenseSheet(
    container: AppContainer,
    nav: Navigator,
    title: String,
    author: String?,
    album: String?,
    license: License,
    catalog: Catalog?,
    pageUrl: String?,
    artworkUrl: String?,
    download: List<CatalogTrack>?,
    albumId: String?,
    albumTitle: String?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val queuedMsg = stringResource(R.string.cat_downloading)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp).verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Cover(title, album ?: title, Modifier.size(48.dp), RoundedCornerShape(8.dp), fontSize = 14, artUri = artworkUrl)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(author, album).joinToString(" — "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    author?.let { KeyValue(stringResource(R.string.cat_author), it) }
                    catalog?.let { KeyValue(stringResource(R.string.cat_source), it.label) }
                    KeyValue(stringResource(R.string.cat_license), license.name ?: "—")
                    Spacer(Modifier.size(4.dp))
                    licenseRules(license).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            if (download != null) {
                val bytes = download.sumOf { it.sizeBytes ?: 0 }
                val formats = download.map { it.format }.distinct().joinToString("/")
                SheetItem(R.drawable.ic_download, stringResource(if (download.size > 1) R.string.cat_download_album else R.string.cat_download), stringResource(R.string.cat_download_sub, formats, sizeText(bytes))) {
                    downloadCatalog(container, download) { Toast.makeText(context, queuedMsg, Toast.LENGTH_SHORT).show() }
                    onDismiss()
                }
            }
            if (albumId != null) SheetItem(R.drawable.ic_album, stringResource(R.string.cat_album), albumTitle) {
                onDismiss(); nav.push(Route.CatalogAlbum(albumId, albumTitle ?: title))
            }
            if (pageUrl != null && catalog != null) SheetItem(R.drawable.ic_open_in_new, stringResource(R.string.cat_open, catalog.label), null) { context.openLink(pageUrl); onDismiss() }
            license.url?.takeIf { license.known }?.let { url ->
                SheetItem(R.drawable.ic_info, stringResource(R.string.cat_license_text), license.name) { context.openLink(url); onDismiss() }
            }
        }
    }
}

@Composable
private fun KeyValue(k: String, v: String) = Row {
    Text(k, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
    Text(v, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun SheetItem(icon: Int, text: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Section(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
)
