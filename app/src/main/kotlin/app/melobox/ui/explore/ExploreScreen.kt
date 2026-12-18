package app.melobox.ui.explore

import app.melobox.ui.Navigator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.Distribution
import app.melobox.R
import app.melobox.data.radio.RadioStationEntity
import app.melobox.radio.place
import app.melobox.radio.toRadioItem
import app.melobox.ui.common.Cover
import app.melobox.ui.common.ListRow
import app.melobox.ui.common.listPadding
import app.melobox.ui.library.TabSearchField
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Tag chips: label and the exact Radio Browser tag. "AI music" first. */
private val TAGS = listOf(
    R.string.radio_tag_ai to "ai music",
    R.string.radio_tag_lofi to "lofi",
    R.string.radio_tag_jazz to "jazz",
    R.string.radio_tag_electronic to "electronic",
    R.string.radio_tag_ambient to "ambient",
    R.string.radio_tag_classical to "classical",
    R.string.radio_tag_rock to "rock",
    R.string.radio_tag_news to "news",
)

/** What the catalogue answered: still loading, failed, or the stations. */
private sealed interface Load {
    data object Loading : Load
    data object Failed : Load
    data class Done(val stations: List<RadioStationEntity>) : Load
}

/**
 * "Wave" (the bottom tab): internet radio now; free-licence catalogs next, in the full build.
 * The header stays put like the library's: title with the search button, tabs, search field, tags.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(container: AppContainer, nav: Navigator) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var cQuery by rememberSaveable { mutableStateOf("") }
    var cTag by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        app.melobox.ui.DemoShots.exploreTab.collect { r ->
            if (r != null) { tab = r.first; if (r.first == 0) tag = r.second else cTag = r.second; app.melobox.ui.DemoShots.exploreTab.value = null }
        }
    }
    val radio = tab == 0 || container.catalogs == null
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.nav_explore)) },
            actions = {
                IconButton(onClick = { searching = !searching; if (!searching) { query = ""; cQuery = "" } }) {
                    Icon(painterResource(R.drawable.ic_search), stringResource(if (radio) R.string.radio_find else R.string.cat_find))
                }
            },
        )
        if (Distribution.catalogs && container.catalogs != null) {
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf(R.string.explore_radio, R.string.explore_catalogs).forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(label), maxLines = 1) })
                }
            }
        }
        if (searching) {
            if (radio) TabSearchField(query, { query = it }, stringResource(R.string.radio_find), onClose = { searching = false; query = "" })
            else TabSearchField(cQuery, { cQuery = it }, stringResource(R.string.cat_find), onClose = { searching = false; cQuery = "" })
        }
        val selected = if (radio) tag else cTag
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(if (radio) TAGS else CATALOG_TAGS) { (label, value) ->
                FilterChip(
                    selected = selected == value,
                    onClick = { val v = if (selected == value) null else value; if (radio) tag = v else cTag = v },
                    label = { Text(stringResource(label)) },
                    leadingIcon = if (value == "ai music") ({ Icon(painterResource(R.drawable.ic_bolt), null, Modifier.size(16.dp)) }) else null,
                )
            }
        }
        if (radio) RadioList(container, query, tag) else CatalogTab(container, nav, cQuery, cTag)
    }
}

@Composable
private fun RadioList(container: AppContainer, query: String, tag: String?) {
    val dao = container.database.radioDao()
    val showLogos by container.radioSettings.showLogos.collectAsState(initial = false)
    val starred by remember { dao.observeStarred() }.collectAsState(initial = emptyList())
    val recent by remember { dao.observeRecent() }.collectAsState(initial = emptyList())
    val playing by container.player.state.collectAsState()
    val browsing = query.isBlank() && tag == null
    var load by remember { mutableStateOf<Load>(Load.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, tag, attempt) {
        load = Load.Loading
        if (!browsing) delay(400) // wait for the typing to settle
        load = runCatching { if (browsing) container.radioCatalog.popular() else container.radioCatalog.search(query, tag) }
            .fold({ Load.Done(it) }, { Load.Failed })
    }
    val starredIds = remember(starred) { starred.mapTo(HashSet()) { it.uuid } }

    fun play(list: List<RadioStationEntity>, index: Int) {
        container.player.playRadio(list.map { it.toRadioItem(showLogos) }, index)
        container.appScope.launch { dao.markPlayed(list[index], System.currentTimeMillis()) }
    }
    fun star(s: RadioStationEntity) {
        container.appScope.launch { dao.setStarred(s, s.uuid !in starredIds, System.currentTimeMillis()) }
    }

    @Composable
    fun Row(s: RadioStationEntity, list: List<RadioStationEntity>, i: Int) = StationRow(
        s, starred = s.uuid in starredIds, playing = playing.stationId == s.uuid, showLogo = showLogos,
        onPlay = { play(list, i) }, onStar = { star(s) },
    )

    LazyColumn(contentPadding = listPadding(bottom = 16.dp)) {
        if (browsing) {
            item("mine") { Section(stringResource(R.string.radio_mine)) }
            if (starred.isEmpty()) item("mine-empty") { Hint(stringResource(R.string.radio_mine_empty)) }
            starred.forEachIndexed { i, s -> item("m" + s.uuid) { Row(s, starred, i) } }
            if (recent.isNotEmpty()) {
                item("recent") { Section(stringResource(R.string.radio_recent)) }
                recent.forEachIndexed { i, s -> item("r" + s.uuid) { Row(s, recent, i) } }
            }
            item("popular") { Section(stringResource(R.string.radio_popular)) }
        }
        when (val l = load) {
            Load.Loading -> item("loading") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) }
            }
            Load.Failed -> item("failed") {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.radio_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
                }
            }
            is Load.Done -> {
                if (l.stations.isEmpty()) item("none") { Hint(stringResource(R.string.radio_none)) }
                l.stations.forEachIndexed { i, s -> item("p" + s.uuid) { Row(s, l.stations, i) } }
            }
        }
    }
}

@Composable
private fun StationRow(s: RadioStationEntity, starred: Boolean, playing: Boolean, showLogo: Boolean, onPlay: () -> Unit, onStar: () -> Unit) {
    ListRow(
        title = s.name,
        subtitle = listOfNotNull(s.place, listOfNotNull(s.codec, s.bitrate?.toString()).joinToString(" ").ifEmpty { null }, s.tagList.take(3).joinToString(", ").ifEmpty { null })
            .joinToString(" · "),
        onClick = onPlay,
        highlighted = playing,
        leading = { StationCover(s, showLogo, Modifier.size(48.dp)) },
        end = {
            IconButton(onClick = onStar) {
                Icon(
                    painterResource(if (starred) R.drawable.ic_star else R.drawable.ic_star_outline),
                    stringResource(if (starred) R.string.radio_unstar else R.string.radio_star),
                    tint = if (starred) StarYellow else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

/** A tile with the station's initials; its logo instead when logos are on and it has one. */
@Composable
fun StationCover(s: RadioStationEntity, showLogo: Boolean, modifier: Modifier, fontSize: Int = 14) =
    Cover(s.uuid, s.name, modifier, RoundedCornerShape(12.dp), fontSize = fontSize, artUri = if (showLogo) s.favicon else null)

val StarYellow = Color(0xFFF0A500)

@Composable
private fun Section(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
)

@Composable
private fun Hint(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
)
