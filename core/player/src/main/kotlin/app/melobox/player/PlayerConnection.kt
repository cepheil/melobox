package app.melobox.player

import app.melobox.player.alac.AlacConfig
import androidx.media3.common.MimeTypes
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.C
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A track handed to the player. [id] is the library track id. */
data class PlayItem(
    val id: Long,
    val uri: String,
    val title: String,
    val artist: String?,
    val album: String?,
    /** Cover for the notification and the player when [uri] has none of its own (cloud tracks). */
    val artUri: String? = null,
)

/** An internet radio station handed to the player. */
data class RadioItem(
    /** The catalogue's station id. */
    val id: String,
    val url: String,
    val name: String,
    /** Where it broadcasts from ("London, UK"), shown under the name. */
    val place: String?,
    /** Station logo; null when logos are off. */
    val artUri: String? = null,
    val hls: Boolean = false,
)

/** A track streamed from a free-licence catalog without adding it to the library. */
data class CatalogItem(
    /** "jamendo:2069449" and the like. */
    val id: String,
    val url: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val artUri: String? = null,
)

enum class RepeatMode { OFF, ALL, ONE }

/** One queue row: the player's item [index] (stable until the queue changes) and what it plays. */
data class QueueEntry(val index: Int, val item: PlayItem)

/**
 * The queue in play order (shuffle applied): what already played, the current track, what comes
 * next. With [shuffled] the play order is not the stored order, so rows can't be dragged.
 */
data class PlayQueue(
    val played: List<QueueEntry> = emptyList(),
    val current: QueueEntry? = null,
    val upcoming: List<QueueEntry> = emptyList(),
    val shuffled: Boolean = false,
)

data class PlayerUiState(
    val connected: Boolean = false,
    val trackId: Long? = null,
    val title: String = "",
    val artist: String? = null,
    val album: String? = null,
    /** URI of the playing file; its embedded cover is the artwork. */
    val uri: String? = null,
    /** Where the cover comes from: the stored artwork of a cloud track, or the file itself. */
    val artUri: String? = null,
    /** Set when the current track could not be played. */
    val failed: Boolean = false,
    val blocked: StreamBlockedException.Reason? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    /** Normalization gain applied to the current track, dB; null when none applies. */
    val gainDb: Float? = null,
    /** Whether the current file has loudness (ReplayGain/R128) tags at all. */
    val hasLoudness: Boolean = false,
    /** Codec of the current track when the phone has no decoder for it (e.g. "ALAC"); null otherwise. */
    val unsupportedCodec: String? = null,
    /** What the decoder reports about the current file; null until the tracks are known. */
    val audioFormat: AudioFormatInfo? = null,
    /** Set while a radio station plays: its catalogue id, name, and what it says is on air. */
    val stationId: String? = null,
    val station: String? = null,
    val streamTitle: String? = null,
    /** Set while a catalog track plays that is not in the library. */
    val catalogId: String? = null,
) {
    val hasTrack: Boolean get() = trackId != null || stationId != null || catalogId != null
    val isRadio: Boolean get() = stationId != null
}

/**
 * The UI side of playback: a MediaController bound to [PlaybackService].
 * Create once per process; call [connect] early and keep it for the app's lifetime.
 */
class PlayerConnection(context: Context) {

    private val appContext = context.applicationContext
    private var controller: MediaController? = null
    private var connecting = false
    /** Commands issued before the controller is ready run once it connects. */
    private val pending = ArrayList<(MediaController) -> Unit>()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val _queue = MutableStateFlow(PlayQueue())
    val queue: StateFlow<PlayQueue> = _queue.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            publish(player)
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                publishQueue(player)
            }
        }
    }

    fun connect() {
        if (controller != null || connecting) return
        connecting = true
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) = publish(controller)
                override fun onDisconnected(controller: MediaController) {
                    if (this@PlayerConnection.controller === controller) {
                        this@PlayerConnection.controller = null
                        _state.value = PlayerUiState()
                        _queue.value = PlayQueue()
                    }
                }
            })
            .buildAsync()
        future.addListener({
            connecting = false
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(listener)
            publish(c)
            publishQueue(c)
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(appContext))
    }

    /**
     * Disconnects from the service, e.g. when the app is closed. Without this the service stays
     * bound and keeps a paused player in the notification shade. [connect] works again afterwards.
     */
    fun release() {
        controller?.let {
            it.removeListener(listener)
            it.release()
        }
        controller = null
        pending.clear()
        _state.value = PlayerUiState()
        _queue.value = PlayQueue()
    }

    /** Current position; read on demand because it changes continuously. */
    fun positionMs(): Long = controller?.currentPosition ?: 0

    /**
     * [albumInOrder]: the queue is one album in track order. In Auto normalization mode that
     * selects the album gain, so quiet album tracks stay quiet.
     */
    fun play(items: List<PlayItem>, startIndex: Int = 0, shuffle: Boolean = false, albumInOrder: Boolean = false) = withController { c ->
        c.setMediaItems(items.map { toMediaItem(it, albumInOrder) }, startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)), 0)
        c.shuffleModeEnabled = shuffle
        c.prepare()
        c.play()
    }

    /**
     * Puts [items] right after the current track; with an empty queue simply plays them. With
     * shuffle on, the player's shuffle order places new items where it likes.
     */
    fun playNext(items: List<PlayItem>) = withController { c ->
        if (items.isEmpty()) return@withController
        if (c.mediaItemCount == 0) {
            c.setMediaItems(items.map { toMediaItem(it, albumInOrder = false) })
            c.prepare()
            c.play()
        } else {
            c.addMediaItems(c.currentMediaItemIndex + 1, items.map { toMediaItem(it, albumInOrder = false) })
        }
    }

    /** Adds [items] to the end of the queue; with an empty queue simply plays them. */
    fun addToQueue(items: List<PlayItem>) = withController { c ->
        if (items.isEmpty()) return@withController
        if (c.mediaItemCount == 0) {
            c.setMediaItems(items.map { toMediaItem(it, albumInOrder = false) })
            c.prepare()
            c.play()
        } else {
            c.addMediaItems(items.map { toMediaItem(it, albumInOrder = false) })
        }
    }

    /**
     * Plays [stations] as the queue, starting at [index]: next / previous switch stations. A station
     * replaces the track queue (it has none of its own).
     */
    fun playRadio(stations: List<RadioItem>, index: Int) = withController { c ->
        c.setMediaItems(stations.map(::toMediaItem), index.coerceIn(0, (stations.size - 1).coerceAtLeast(0)), C.TIME_UNSET)
        c.shuffleModeEnabled = false
        c.repeatMode = Player.REPEAT_MODE_ALL
        c.prepare()
        c.play()
    }

    /** Streams catalog tracks (not in the library) as the queue, from [index]. */
    fun playCatalog(items: List<CatalogItem>, index: Int) = withController { c ->
        c.setMediaItems(items.map(::toMediaItem), index.coerceIn(0, (items.size - 1).coerceAtLeast(0)), 0)
        c.shuffleModeEnabled = false
        c.prepare()
        c.play()
    }

    fun togglePlay() = withController { c -> if (c.isPlaying) c.pause() else c.play() }

    /**
     * Stops playback and empties the queue: the mini player and the media notification go away,
     * and nothing is restored on the next start (the service saves the now empty queue).
     */
    fun close() = withController { c ->
        c.stop()
        c.clearMediaItems()
    }

    /**
     * The file of [trackId] moved, or went away / came back (an SD card): points every queued copy
     * at [uri]. The current one keeps its position and play/pause state, so a paused track resumes
     * instead of failing on a path that no longer exists. Call on the main thread.
     */
    fun relocate(trackId: Long, uri: String) = withController { c ->
        val id = trackId.toString()
        for (i in 0 until c.mediaItemCount) {
            val m = c.getMediaItemAt(i)
            if (m.mediaId != id || m.localConfiguration?.uri?.toString() == uri) continue
            val current = i == c.currentMediaItemIndex
            val position = c.currentPosition
            val playWhenReady = c.playWhenReady
            c.replaceMediaItem(i, m.buildUpon().setUri(Uri.parse(uri)).build())
            if (current) {
                c.seekTo(i, position)
                c.playWhenReady = playWhenReady
                // After a failed resume the player is idle: get it ready again on the new path.
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
            }
        }
    }
    fun next() = withController { it.seekToNextMediaItem() }

    /** Plays the queue item at [index] (a [QueueEntry.index]) from its start. */
    fun playQueueItem(index: Int) = withController { c ->
        if (index !in 0 until c.mediaItemCount) return@withController
        c.seekTo(index, 0)
        c.play()
    }

    fun removeFromQueue(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount && index != c.currentMediaItemIndex) c.removeMediaItem(index)
    }

    /** Moves a queue item (stored order: only meaningful without shuffle). */
    fun moveInQueue(from: Int, to: Int) = withController { c ->
        if (from != to && from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) c.moveMediaItem(from, to)
    }

    /** Removes everything that would play after the current track. */
    fun clearUpcoming() = withController { c ->
        _queue.value.upcoming.map { it.index }.sortedDescending().forEach { c.removeMediaItem(it) }
    }
    /** Restarts the track if more than a few seconds in, like every other player. */
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms) }
    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else { pending += block; connect() }
    }

    private fun publishQueue(p: Player) {
        val timeline = p.currentTimeline
        if (timeline.isEmpty) {
            _queue.value = PlayQueue()
            return
        }
        val shuffle = p.shuffleModeEnabled
        val order = ArrayList<Int>(timeline.windowCount)
        var i = timeline.getFirstWindowIndex(shuffle)
        while (i != C.INDEX_UNSET && order.size < timeline.windowCount) {
            order += i
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, shuffle)
        }
        val entries = order.mapNotNull { idx -> toPlayItem(p.getMediaItemAt(idx))?.let { QueueEntry(idx, it) } }
        val at = entries.indexOfFirst { it.index == p.currentMediaItemIndex }
        _queue.value = if (at < 0) PlayQueue(upcoming = entries, shuffled = shuffle) else PlayQueue(
            played = entries.subList(0, at).toList(),
            current = entries[at],
            upcoming = entries.subList(at + 1, entries.size).toList(),
            shuffled = shuffle,
        )
    }

    private fun publish(p: Player) {
        val meta = p.mediaMetadata
        val extras = (p as? MediaController)?.sessionExtras ?: Bundle.EMPTY
        val stationId = p.currentMediaItem?.mediaId?.takeIf { it.startsWith(RADIO_PREFIX) }?.removePrefix(RADIO_PREFIX)
        val station = p.currentMediaItem?.mediaMetadata?.station?.toString()
        _state.value = PlayerUiState(
            catalogId = p.currentMediaItem?.mediaId?.takeIf { it.startsWith(CATALOG_PREFIX) }?.removePrefix(CATALOG_PREFIX),
            stationId = stationId,
            station = station,
            // ICY "StreamTitle" from the stream replaces the item's title (the station name).
            streamTitle = if (stationId == null) null else meta.title?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != station },
            connected = true,
            trackId = p.currentMediaItem?.mediaId?.toLongOrNull(),
            title = meta.title?.toString().orEmpty(),
            artist = meta.artist?.toString(),
            album = meta.albumTitle?.toString(),
            uri = p.currentMediaItem?.localConfiguration?.uri?.toString(),
            // A local file is its own thumbnail source; a network stream (radio, catalog) never is.
            artUri = meta.artworkUri?.toString()
                ?: p.currentMediaItem?.localConfiguration?.uri?.toString()?.takeUnless { it.startsWith("http://") || it.startsWith("https://") },
            blocked = (p.playerError?.cause as? StreamBlockedException)?.reason,
            failed = p.playerError != null,
            isPlaying = p.isPlaying,
            durationMs = p.duration.takeIf { it > 0 } ?: 0,
            shuffle = p.shuffleModeEnabled,
            repeat = when (p.repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                else -> RepeatMode.OFF
            },
            gainDb = if (extras.containsKey(PlaybackService.EXTRA_GAIN_DB)) extras.getFloat(PlaybackService.EXTRA_GAIN_DB) else null,
            hasLoudness = extras.getBoolean(PlaybackService.EXTRA_HAS_LOUDNESS),
            unsupportedCodec = unsupportedAudioCodec(p.currentTracks),
            audioFormat = audioFormatOf(p.currentTracks),
        )
    }

}

internal const val RADIO_PREFIX = "radio:"
internal const val CATALOG_PREFIX = "catalog:"

internal fun toMediaItem(c: CatalogItem): MediaItem = MediaItem.Builder()
    .setMediaId(CATALOG_PREFIX + c.id)
    .setUri(Uri.parse(c.url))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(c.title)
            .setArtist(c.artist)
            .setAlbumTitle(c.album)
            .setArtworkUri(c.artUri?.let(Uri::parse))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build(),
    )
    .build()

internal fun toMediaItem(r: RadioItem): MediaItem = MediaItem.Builder()
    .setMediaId(RADIO_PREFIX + r.id)
    .setUri(Uri.parse(r.url))
    .apply { if (r.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(r.name)
            .setStation(r.name)
            .setArtist(r.place)
            .setArtworkUri(r.artUri?.let(Uri::parse))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build(),
    )
    .build()

internal fun toMediaItem(item: PlayItem, albumInOrder: Boolean): MediaItem = MediaItem.Builder()
    .setMediaId(item.id.toString())
    .setUri(Uri.parse(item.uri))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setArtworkUri(item.artUri?.let(Uri::parse))
            .setTitle(item.title)
            .setArtist(item.artist)
            .setAlbumTitle(item.album)
            .setExtras(Bundle().apply { putBoolean(PlaybackService.EXTRA_ALBUM_IN_ORDER, albumInOrder) })
            .build(),
    )
    .build()

/** Null for items without a library id or a URI (nothing to restore them from). */
internal fun toPlayItem(m: MediaItem): PlayItem? {
    val id = m.mediaId.toLongOrNull() ?: return null
    val uri = m.localConfiguration?.uri?.toString() ?: return null
    val meta = m.mediaMetadata
    return PlayItem(id, uri, meta.title?.toString().orEmpty(), meta.artist?.toString(), meta.albumTitle?.toString(), meta.artworkUri?.toString())
}

/**
 * When a file has audio but no decoder on this phone can play it, ExoPlayer silently drops the
 * audio track and the position keeps moving over silence. Returns the codec name for that case.
 */
internal fun unsupportedAudioCodec(tracks: Tracks): String? {
    val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    if (audio.isEmpty() || audio.any { it.isSupported }) return null
    val mime = audio.first().mediaTrackGroup.getFormat(0).sampleMimeType ?: return "?"
    return mime.substringAfter('/').removePrefix("x-").uppercase()
}

/** Technical details of the playing file, for the line under the artist. Unknown values are null. */
data class AudioFormatInfo(
    val codec: String,
    val sampleRateHz: Int?,
    val channels: Int?,
    val bitsPerSample: Int?,
    val bitrate: Int?,
)

internal fun audioFormatOf(tracks: Tracks): AudioFormatInfo? {
    val group = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO } ?: return null
    val f = group.mediaTrackGroup.getFormat(0)
    val mime = f.sampleMimeType ?: return null
    val codec = when (mime) {
        MimeTypes.AUDIO_FLAC -> "FLAC"
        MimeTypes.AUDIO_MPEG -> "MP3"
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_VORBIS -> "Vorbis"
        MimeTypes.AUDIO_ALAC -> "ALAC"
        MimeTypes.AUDIO_RAW -> "PCM"
        else -> mime.substringAfter('/').removePrefix("x-").uppercase()
    }
    val bits = when (f.pcmEncoding) {
        C.ENCODING_PCM_8BIT -> 8
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
        // ALAC: the extractor leaves pcmEncoding unset; the bit depth is in the decoder config.
        else -> if (mime == MimeTypes.AUDIO_ALAC) f.initializationData.firstOrNull()
            ?.let { runCatching { AlacConfig.parse(it).bitDepth }.getOrNull() } else null
    }
    return AudioFormatInfo(
        codec = codec,
        sampleRateHz = f.sampleRate.takeIf { it != Format.NO_VALUE },
        channels = f.channelCount.takeIf { it != Format.NO_VALUE },
        bitsPerSample = bits,
        bitrate = (f.averageBitrate.takeIf { it != Format.NO_VALUE } ?: f.bitrate.takeIf { it != Format.NO_VALUE }),
    )
}
