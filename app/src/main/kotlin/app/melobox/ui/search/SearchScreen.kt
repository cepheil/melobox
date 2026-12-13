package app.melobox.ui.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.ui.common.listPadding
import app.melobox.ui.common.EmptyState
import app.melobox.ui.common.ListRow
import app.melobox.ui.common.SmallCover
import app.melobox.ui.common.TrackCover
import app.melobox.ui.common.formatDuration
import app.melobox.ui.common.LocalTrackMarks
import app.melobox.ui.common.playFrom
import app.melobox.ui.common.TrackMenu
import app.melobox.ui.Navigator
import app.melobox.data.db.TrackEntity

@Composable
fun SearchScreen(container: AppContainer, nav: Navigator) {
    var query by rememberSaveable { mutableStateOf("") }
    val dao = container.database.trackDao()
    val found by remember(query) { dao.search(query) }.collectAsState(initial = emptyList())
    val hidden = LocalTrackMarks.current.hidden
    val results = remember(found, hidden) { found.filter { it.id !in hidden } }
    val state by container.player.state.collectAsState()
    val favorites by remember { container.database.userDataDao().observeFavoriteIds() }.collectAsState(initial = emptyList())
    val favoriteSet = remember(favorites) { favorites.toHashSet() }
    var menuFor by remember { mutableStateOf<TrackEntity?>(null) }
    menuFor?.let { TrackMenu(container, nav, it, playlist = null, onDismiss = { menuFor = null }) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.cd_clear)) }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            textStyle = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().padding(16.dp).focusRequester(focus),
        )
        when {
            query.isBlank() -> EmptyState(stringResource(R.string.search_empty))
            results.isEmpty() -> EmptyState(stringResource(R.string.nothing_found))
            else -> LazyColumn(contentPadding = listPadding(bottom = 8.dp)) {
                itemsIndexed(results, key = { _, t -> t.id }) { i, t ->
                    ListRow(
                        title = t.title,
                        subtitle = listOfNotNull(t.artist, t.album).joinToString(" — "),
                        highlighted = state.trackId == t.id,
                        leading = { TrackCover(t) },
                        trailing = formatDuration(t.durationMs),
                        favorite = t.id in favoriteSet,
                        disliked = t.id in LocalTrackMarks.current.disliked,
                        onMore = { menuFor = t },
                        onClick = { container.player.playFrom(results, i) },
                    )
                }
            }
        }
    }
}
