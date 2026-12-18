package app.melobox.ui.common

import app.melobox.catalog.CatalogStreams
import androidx.compose.ui.draw.alpha
import app.melobox.player.PlayerConnection
import app.melobox.player.CloudUri
import app.melobox.model.TrackSource
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import app.melobox.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.melobox.data.db.TrackEntity
import app.melobox.player.PlayItem
import kotlin.math.abs

/**
 * Album cover: the embedded artwork of [artUri] when there is one, otherwise a placeholder
 * gradient picked from [seed] with initials. The same seed always gives the same colors.
 */
@Composable
fun Cover(
    seed: String,
    label: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    fontSize: Int = 24,
    artUri: String? = null,
) {
    val art = rememberArtwork(artUri)
    if (art != null) {
        Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.aspectRatio(1f).clip(shape))
        return
    }
    val hue = (abs(seed.hashCode()) % 360).toFloat()
    val brush = Brush.linearGradient(
        listOf(Color.hsv(hue, 0.55f, 0.62f), Color.hsv((hue + 40f) % 360f, 0.6f, 0.32f)),
    )
    Box(
        modifier.aspectRatio(1f).clip(shape).background(brush),
        contentAlignment = Alignment.BottomStart,
    ) {
        Text(
            initials(label),
            color = Color.White.copy(alpha = 0.92f),
            style = TextStyle(fontSize = fontSize.sp, fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(10.dp),
        )
    }
}

fun initials(text: String): String =
    text.split(' ', '-', '_').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Why a track can't be played right now; null when it can. */
@Composable
fun unavailableReason(t: TrackEntity): String? = when {
    t.available -> null
    t.cloudKey != null && t.localUri == null -> stringResource(R.string.track_gone_cloud)
    else -> stringResource(R.string.track_gone_local)
}

/**
 * "Play" and "Shuffle": every track that can play, without gone ones and without "Don't like"
 * ones. Shuffle starts at a random track. Returns false when nothing is left to play.
 */
fun PlayerConnection.playAll(tracks: List<TrackEntity>, shuffle: Boolean = false, albumInOrder: Boolean = false): Boolean {
    val playable = tracks.filter { it.available && it.id !in Dislikes.ids && it.id !in HiddenCopies.ids }
    if (playable.isEmpty()) return false
    play(playable.toPlayItems(), if (shuffle) playable.indices.random() else 0, shuffle = shuffle, albumInOrder = albumInOrder)
    return true
}

/**
 * A tapped track: it plays even when marked "Don't like", and the rest of [tracks] follows
 * without gone and "Don't like" ones.
 */
fun PlayerConnection.playFrom(tracks: List<TrackEntity>, index: Int, albumInOrder: Boolean = false) {
    val tapped = tracks.getOrNull(index) ?: return
    val playable = tracks.filter { it.available && it.id !in HiddenCopies.ids && (it === tapped || it.id !in Dislikes.ids) }
    val start = playable.indexOf(tapped).takeIf { it >= 0 } ?: return
    play(playable.toPlayItems(), start, albumInOrder = albumInOrder)
}

/** "Play next" for a track or a whole album/playlist; gone tracks are left out. Returns how many. */
fun PlayerConnection.playNextTracks(tracks: List<TrackEntity>): Int {
    val items = tracks.filter { it.available }.toPlayItems()
    playNext(items)
    return items.size
}

/**
 * "Add to queue" for a track, album, artist or playlist; gone tracks are left out, "Don't like"
 * ones stay (the user picked them). Returns how many.
 */
fun PlayerConnection.addToQueueTracks(tracks: List<TrackEntity>): Int {
    val items = tracks.filter { it.available }.toPlayItems()
    addToQueue(items)
    return items.size
}

/** Every track is playable: local files by URI, cloud tracks by streaming (see CloudUri). */
fun List<TrackEntity>.toPlayItems(): List<PlayItem> = mapNotNull { t ->
    val missing = t.id in MissingFiles.ids && t.cloudKey != null
    val catalogMissing = t.id in MissingFiles.ids
    val uri = (if (missing || catalogMissing) null else t.localUri) ?: t.cloudKey?.let(CloudUri::of)
        ?: CatalogStreams.urls[t.id] ?: return@mapNotNull null
    // Cloud and downloaded tracks have their cover stored apart; MediaStore files carry their own.
    val art = if (t.source != TrackSource.MEDIASTORE) t.coverUri?.let(Artwork::resolve) ?: CatalogStreams.covers[t.id] else null
    PlayItem(t.id, uri, t.title, t.artist, t.album, art)
}

private const val DISLIKED_ALPHA = 0.45f

/** A two-line list row with optional leading content and trailing text. */
@Composable
fun ListRow(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    trailing: String? = null,
    favorite: Boolean = false,
    /** Marked "Don't like": title and leading content dimmed, a broken heart instead of a heart. */
    disliked: Boolean = false,
    onMore: (() -> Unit)? = null,
    end: (@Composable () -> Unit)? = null,
    /** A track whose file is gone: greyed out, with the reason as [subtitle]. */
    unavailable: Boolean = false,
) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp)
            .alpha(if (unavailable) 0.5f else 1f)
            .padding(start = 16.dp, end = if (onMore != null || end != null) 4.dp else 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.alpha(if (disliked) DISLIKED_ALPHA else 1f)) { leading?.invoke() }
        Column(Modifier.weight(1f).alpha(if (disliked) DISLIKED_ALPHA else 1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (highlighted) FontWeight.SemiBold else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (unavailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (favorite) {
            Icon(painterResource(R.drawable.ic_heart), stringResource(R.string.favorites), Modifier.size(16.dp), tint = HeartRed)
        } else if (disliked) {
            Icon(painterResource(R.drawable.ic_heart_broken), stringResource(R.string.dont_like), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onMore != null) {
            IconButton(onClick = onMore, modifier = Modifier.size(40.dp)) {
                Icon(painterResource(R.drawable.ic_more), stringResource(R.string.cd_more), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        end?.invoke()
    }
}

@Composable
fun TrackNumber(number: Int?, playing: Boolean, width: Dp = 28.dp) {
    Text(
        if (playing) "▶" else number?.toString() ?: "–",
        modifier = Modifier.width(width),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
        color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun SmallCover(seed: String, label: String, artUri: String? = null) =
    Cover(seed, label, Modifier.size(48.dp), RoundedCornerShape(8.dp), fontSize = 14, artUri = artUri)

/** A track's cover in lists; a cloud badge marks tracks that are streamed, not on the phone. */
@Composable
fun TrackCover(t: TrackEntity) {
    Box {
        SmallCover((t.albumKey ?: t.titleKey) + t.albumArtistKey, t.album ?: t.title, t.coverUri)
        val marks = LocalTrackMarks.current
        val (badge, label) = when {
            !t.available && t.cloudKey != null && t.localUri == null -> R.drawable.ic_cloud_off to R.string.cd_unavailable
            !t.available -> R.drawable.ic_music_off to R.string.cd_unavailable
            t.id in marks.queued -> R.drawable.ic_download to R.string.cd_queued
            marks.isMissing(t) -> R.drawable.ic_cloud to R.string.cd_missing
            t.source == TrackSource.DOWNLOADED -> R.drawable.ic_download_done to R.string.cd_downloaded
            marks.isCached(t) -> R.drawable.ic_cloud_done to R.string.cd_cached
            t.source == TrackSource.CLOUD -> R.drawable.ic_cloud to R.string.cd_in_cloud
            t.source == TrackSource.CATALOG -> R.drawable.ic_cloud to R.string.cd_from_catalog
            else -> null to null
        }
        marks.badges.forKey(t.cloudKey)?.let { b ->
            CollectionBadgeDot(b, Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-4).dp), size = 16.dp)
        }
        if (badge != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp),
            ) {
                Icon(
                    painterResource(badge),
                    label?.let { stringResource(it) },
                    tint = if (t.available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(2.dp).size(14.dp),
                )
            }
        }
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** Album artist as shown to the user: the compilation marker is localized. */
@Composable
fun displayArtist(name: String?): String? =
    if (name == app.melobox.data.mediastore.AlbumGrouping.VARIOUS_ARTISTS) stringResource(R.string.various_artists) else name
