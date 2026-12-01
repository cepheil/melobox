package app.melobox.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.melobox.player.sound.EqAudioProcessor
import app.melobox.player.sound.Loudness
import app.melobox.player.sound.ReplayGain
import app.melobox.player.sound.SoundConfig
import app.melobox.player.sound.SoundRenderersFactory
import app.melobox.player.sound.SoundSettings
import app.melobox.player.sound.dbToLinear
import kotlin.math.min
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch

/**
 * Owns the player while music plays: background playback, the media notification,
 * lock screen and headset controls all come from the MediaSession.
 *
 * Sound: the equalizer runs inside the audio sink ([EqAudioProcessor]); loudness normalization
 * is applied as player volume on each track change, so it switches exactly at track boundaries.
 * Volume can only attenuate: positive gains are capped at 0 dB for now.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val eq = EqAudioProcessor()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sound = SoundConfig()
    private val queueStore by lazy { QueueStore(this) }
    private var ticker: Job? = null
    private val favorites: FavoritesBridge? get() = (application as? PlayerHost)?.favorites
    private var likeWatcher: Job? = null
    private var liked = false
    private val likeCommand = SessionCommand(CMD_TOGGLE_LIKE, Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this, SoundRenderersFactory(this, eq))
            .setMediaSourceFactory(DefaultMediaSourceFactory(CloudStreams.dataSourceFactory(this, (application as? PlayerHost)?.streams)))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            // Pause when headphones are unplugged or Bluetooth disconnects.
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                applyNormalization()
                // Don't "play" silence: stop and let the UI say which codec is missing.
                if (unsupportedAudioCodec(tracks) != null) player.pause()
            }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                applyNormalization()
                savePosition()
            }
            override fun onRepeatModeChanged(repeatMode: Int) = savePosition()
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) saveQueue()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                savePosition()
                watchLike()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                savePosition()
                // While playing, remember the position now and then: the process may be killed.
                ticker?.cancel()
                if (isPlaying) ticker = scope.launch {
                    while (true) {
                        delay(10_000)
                        savePosition()
                    }
                }
            }
        })

        val builder = MediaSession.Builder(this, player).setCallback(ResumptionCallback())
        packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            builder.setSessionActivity(
                PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
        session = builder.build()
        watchLike()

        scope.launch { restoreQueue(player) }
        scope.launch {
            SoundSettings(this@PlaybackService).config.collect {
                sound = it
                eq.params = it.eq
                applyNormalization()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /**
     * The app was swiped away from Recents. By default that stops playback and removes the
     * media card; the "keep playing after closing" setting lets music go on.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!sound.keepPlayingOnClose || !isPlaybackOngoing) pauseAllPlayersAndStopSelf()
    }

    /**
     * Android 13+ keeps a media card in the shade after the app is gone. Its play button asks
     * us to resume: answer with the saved queue, at the saved position.
     */
    /** Heart in the notification follows the current track's favorite state, live. */
    private fun watchLike() {
        likeWatcher?.cancel()
        val id = session?.player?.currentMediaItem?.mediaId?.toLongOrNull()
        val bridge = favorites
        if (id == null || bridge == null) {
            session?.setMediaButtonPreferences(emptyList())
            return
        }
        likeWatcher = scope.launch {
            bridge.isFavorite(id).collect {
                liked = it
                session?.setMediaButtonPreferences(listOf(likeButton()))
            }
        }
    }

    private fun likeButton(): CommandButton =
        CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(getString(if (liked) R.string.player_unlike else R.string.player_like))
            .setSessionCommand(likeCommand)
            .build()

    private inner class ResumptionCallback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val result = MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(likeCommand).build(),
                )
            // The system's notification and lock-screen card get no seeking: on HyperOS one tap
            // on its seek bar made the card fall back to a layout without the bar, for good.
            // Without the command the bar stays as a plain progress indicator. The app's own
            // player (a regular controller) still seeks.
            if (session.isMediaNotificationController(controller)) {
                result.setAvailablePlayerCommands(
                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                        .remove(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                        .build(),
                )
            }
            return result.build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == CMD_TOGGLE_LIKE) {
                val id = session.player.currentMediaItem?.mediaId?.toLongOrNull()
                val bridge = favorites
                if (id != null && bridge != null) {
                    val target = !liked
                    scope.launch { bridge.setFavorite(id, target) }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            scope.launch {
                val saved = queueStore.load()
                if (saved == null) {
                    result.setException(UnsupportedOperationException("Nothing to resume"))
                } else {
                    result.set(
                        MediaSession.MediaItemsWithStartPosition(
                            saved.items.map { toMediaItem(it, saved.albumInOrder) },
                            saved.index,
                            saved.positionMs,
                        ),
                    )
                }
            }
            return result
        }
    }

    override fun onDestroy() {
        session?.player?.let { p -> runBlocking { savePositionNow(p) } }
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    /** Puts the last queue back, paused where it stopped. Never replaces a queue the user already started. */
    private suspend fun restoreQueue(player: Player) {
        val saved = queueStore.load() ?: return
        if (player.mediaItemCount > 0) return
        player.setMediaItems(saved.items.map { toMediaItem(it, saved.albumInOrder) }, saved.index, saved.positionMs)
        player.shuffleModeEnabled = saved.shuffle
        player.repeatMode = when (saved.repeat) {
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        }
        player.prepare()
    }

    private fun saveQueue() {
        val p = session?.player ?: return
        val items = (0 until p.mediaItemCount).mapNotNull { toPlayItem(p.getMediaItemAt(it)) }
        val albumInOrder = p.currentMediaItem?.mediaMetadata?.extras?.getBoolean(EXTRA_ALBUM_IN_ORDER) == true
        scope.launch { queueStore.saveQueue(items, albumInOrder) }
        savePosition()
    }

    private fun savePosition() {
        val p = session?.player ?: return
        scope.launch { savePositionNow(p) }
    }

    private suspend fun savePositionNow(p: Player) {
        if (p.mediaItemCount == 0) return
        queueStore.savePosition(
            index = p.currentMediaItemIndex,
            positionMs = p.currentPosition,
            shuffle = p.shuffleModeEnabled,
            repeat = when (p.repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                else -> RepeatMode.OFF
            },
        )
    }

    private fun applyNormalization() {
        val s = session ?: return
        val player = s.player
        val albumInOrder = player.currentMediaItem?.mediaMetadata?.extras?.getBoolean(EXTRA_ALBUM_IN_ORDER) == true &&
            !player.shuffleModeEnabled
        val loudness = loudnessOf(player.currentTracks)
        val gainDb = ReplayGain.gainDb(loudness, sound.normMode, sound.normLevel, albumInOrder)
        player.volume = gainDb?.let { min(1f, dbToLinear(it)) } ?: 1f
        // The UI shows the applied gain on the player screen.
        s.setSessionExtras(
            Bundle().apply {
                if (gainDb != null) putFloat(EXTRA_GAIN_DB, min(0f, gainDb))
                putBoolean(EXTRA_HAS_LOUDNESS, !loudness.isEmpty)
            },
        )
    }

    private fun loudnessOf(tracks: Tracks): Loudness {
        val tags = ArrayList<Pair<String, String>>()
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                val metadata = group.getTrackFormat(i).metadata ?: continue
                for (j in 0 until metadata.length()) {
                    when (val e = metadata.get(j)) {
                        is TextInformationFrame -> if (e.id == "TXXX") e.description?.let { d -> e.values.firstOrNull()?.let { tags += d to it } }
                        is VorbisComment -> tags += e.key to e.value
                        is InternalFrame -> tags += e.description to e.text
                    }
                }
            }
        }
        return ReplayGain.parse(tags)
    }

    companion object {
        /** MediaItem extra: the queue is an album played in order (selects album gain in Auto mode). */
        const val EXTRA_ALBUM_IN_ORDER = "melobox.album_in_order"
        /** Session extras: applied normalization gain, dB, absent when none. */
        const val EXTRA_GAIN_DB = "melobox.gain_db"
        const val EXTRA_HAS_LOUDNESS = "melobox.has_loudness"
        private const val CMD_TOGGLE_LIKE = "melobox.toggle_like"
    }
}
