package app.melobox.ui.player

import app.melobox.ui.common.EmptyState
import app.melobox.data.db.TextMatch
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.melobox.AppContainer
import app.melobox.R
import app.melobox.player.QueueEntry
import app.melobox.ui.common.ListRow
import app.melobox.ui.common.LocalTrackMarks
import app.melobox.ui.common.SmallCover
import app.melobox.ui.common.listPadding
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * The Queue tab of the library: what already played (folded), the current track, and what comes
 * next in play order. Rows are dragged by the handle (not while shuffled or filtered: the shown
 * order is then not the stored one) and removed with a swipe. [match] filters by title, artist
 * and album (the library's search field).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueTab(container: AppContainer, match: TextMatch) {
    val player = container.player
    val queue by player.queue.collectAsState()
    val state by player.state.collectAsState()
    val marks = LocalTrackMarks.current
    var showPlayed by rememberSaveable { mutableStateOf(false) }

    // The list shown while dragging: rows move here first, the player gets one move on drop.
    var shown by remember { mutableStateOf(queue.upcoming) }
    var dragFrom by remember { mutableStateOf<Int?>(null) }
    val keep = { e: QueueEntry -> match.matches(e.item.title, e.item.artist, e.item.album) }
    LaunchedEffect(queue, match) { if (dragFrom == null) shown = queue.upcoming.filter(keep) }
    val lazyState = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    val reorder = rememberReorderableLazyListState(lazyState) { from, to ->
        val a = shown.indexOfFirst { it.index == from.key }
        val b = shown.indexOfFirst { it.index == to.key }
        if (a >= 0 && b >= 0) {
            shown = shown.toMutableList().apply { add(b, removeAt(a)) }
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }
    val canReorder = !queue.shuffled && match.isEmpty
    val played = queue.played.filter(keep)
    val current = queue.current?.takeIf(keep)

    if (state.isRadio) return EmptyState(stringResource(R.string.queue_radio))
    if (state.catalogId != null) return EmptyState(stringResource(R.string.queue_catalog))
    if (queue.current == null && queue.upcoming.isEmpty()) return EmptyState(stringResource(R.string.queue_none))
    if (!match.isEmpty && played.isEmpty() && current == null && shown.isEmpty()) return EmptyState(stringResource(R.string.nothing_found))
    Column(Modifier.fillMaxSize()) {
        LazyColumn(state = lazyState, contentPadding = listPadding(bottom = 16.dp)) {
            if (played.isNotEmpty()) {
                item("played") {
                    Row(
                        Modifier.fillMaxWidth().clickable { showPlayed = !showPlayed }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.queue_played, played.size),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            painterResource(R.drawable.ic_down),
                            stringResource(if (showPlayed) R.string.queue_hide_played else R.string.queue_show_played),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp).rotate(if (showPlayed) 180f else 0f),
                        )
                    }
                }
                if (showPlayed) items(played, key = { "p" + it.index }) { e ->
                    QueueRow(e, playing = false, disliked = e.item.id in marks.disliked, onClick = { player.playQueueItem(e.index) })
                }
            }
            current?.let { cur ->
                item("now") { Section(stringResource(R.string.queue_now)) }
                item("c" + cur.index) {
                    QueueRow(cur, playing = true, disliked = cur.item.id in marks.disliked, onClick = { if (!state.isPlaying) player.togglePlay() })
                }
            }
            item("next") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        Section(stringResource(R.string.queue_next) + if (queue.shuffled) " · " + stringResource(R.string.queue_shuffled) else "")
                    }
                    if (queue.upcoming.isNotEmpty() && match.isEmpty) {
                        TextButton(onClick = player::clearUpcoming, modifier = Modifier.padding(end = 8.dp, top = 8.dp)) { Text(stringResource(R.string.queue_clear)) }
                    }
                }
                if (queue.shuffled && shown.size > 1) {
                    Text(
                        stringResource(R.string.queue_shuffled_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }
            }
            if (shown.isEmpty() && match.isEmpty) item("empty") {
                Text(
                    stringResource(R.string.queue_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            items(shown, key = { it.index }) { e ->
                ReorderableItem(reorder, key = e.index, enabled = canReorder) { dragging ->
                    val swipe = rememberSwipeToDismissBoxState()
                    SwipeToDismissBox(
                        state = swipe,
                        backgroundContent = {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp), contentAlignment = Alignment.CenterEnd) {
                                Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.queue_remove), tint = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        },
                        enableDismissFromStartToEnd = false,
                        gesturesEnabled = dragFrom == null,
                        onDismiss = { player.removeFromQueue(e.index) },
                    ) {
                        Surface(shadowElevation = if (dragging) 6.dp else 0.dp, color = MaterialTheme.colorScheme.surface) {
                            QueueRow(e, playing = false, disliked = e.item.id in marks.disliked, onClick = { player.playQueueItem(e.index) }) {
                                if (canReorder) Icon(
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
                                            // The item lands where the one now at its new place was stored.
                                            if (from != null && to >= 0 && from != to) player.moveInQueue(e.index, queue.upcoming[to].index)
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun QueueRow(e: QueueEntry, playing: Boolean, disliked: Boolean, onClick: () -> Unit, end: (@Composable () -> Unit)? = null) {
    val item = e.item
    ListRow(
        title = item.title,
        subtitle = listOfNotNull(item.artist, item.album).joinToString(" — "),
        onClick = onClick,
        highlighted = playing,
        leading = { SmallCover((item.album ?: item.title) + (item.artist ?: ""), item.album ?: item.title, item.artUri ?: item.uri) },
        disliked = disliked,
        end = end,
    )
}
