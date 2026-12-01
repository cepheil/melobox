package app.melobox.player.sound

import java.util.Locale
import kotlin.math.min

/** Loudness tags of one track. Gains are dB relative to the ReplayGain 2.0 reference (-18 LUFS). */
data class Loudness(
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null,
    /** Sample peaks, linear (1.0 = full scale). */
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
) {
    val isEmpty: Boolean get() = trackGainDb == null && albumGainDb == null
}

enum class NormMode { AUTO, ALBUM, TRACK, OFF }

/** Target loudness, the way streaming services offer it. */
enum class NormLevel(val lufs: Float) { LOUD(-11f), NORMAL(-14f), QUIET(-19f) }

object ReplayGain {

    private const val REFERENCE_LUFS = -18f
    /** Opus R128 gains are relative to -23 LUFS: 5 dB below the ReplayGain reference. */
    private const val R128_OFFSET_DB = 5f

    /**
     * Reads ReplayGain (ID3 TXXX, Vorbis comments, iTunes freeform) and Opus R128 tags.
     * Keys are matched case-insensitively; iTunes keys like "com.apple.iTunes:replaygain_track_gain"
     * are reduced to their last part.
     */
    fun parse(tags: List<Pair<String, String>>): Loudness {
        var l = Loudness()
        for ((rawKey, rawValue) in tags) {
            val key = rawKey.substringAfterLast(':').trim().uppercase(Locale.ROOT)
            val value = rawValue.trim()
            l = when (key) {
                "REPLAYGAIN_TRACK_GAIN" -> l.copy(trackGainDb = l.trackGainDb ?: parseDb(value))
                "REPLAYGAIN_ALBUM_GAIN" -> l.copy(albumGainDb = l.albumGainDb ?: parseDb(value))
                "REPLAYGAIN_TRACK_PEAK" -> l.copy(trackPeak = l.trackPeak ?: parsePeak(value))
                "REPLAYGAIN_ALBUM_PEAK" -> l.copy(albumPeak = l.albumPeak ?: parsePeak(value))
                // R128 tags are written by Opus tools and win over ReplayGain ones if both exist.
                "R128_TRACK_GAIN" -> parseQ78(value)?.let { l.copy(trackGainDb = it + R128_OFFSET_DB) } ?: l
                "R128_ALBUM_GAIN" -> parseQ78(value)?.let { l.copy(albumGainDb = it + R128_OFFSET_DB) } ?: l
                else -> l
            }
        }
        return l
    }

    /**
     * Gain to apply, dB, or null when normalization is off or the track has no loudness data.
     * In [NormMode.AUTO] the album gain is used when an album plays in order, the track gain
     * otherwise (shuffle, playlists), like streaming services do. The result never pushes the
     * peak above full scale.
     */
    fun gainDb(l: Loudness, mode: NormMode, level: NormLevel, albumInOrder: Boolean): Float? {
        val album = when (mode) {
            NormMode.OFF -> return null
            NormMode.ALBUM -> true
            NormMode.TRACK -> false
            NormMode.AUTO -> albumInOrder
        }
        val base = (if (album) l.albumGainDb ?: l.trackGainDb else l.trackGainDb ?: l.albumGainDb) ?: return null
        val peak = if (album) l.albumPeak ?: l.trackPeak else l.trackPeak ?: l.albumPeak
        val gain = base + (level.lufs - REFERENCE_LUFS)
        return if (peak != null && peak > 0f) min(gain, linearToDb(1f / peak)) else gain
    }

    /** "-7.23 dB", "+1.5dB", "-7,23 dB" → dB. */
    private fun parseDb(v: String): Float? =
        v.replace(',', '.').removeSuffix("dB").removeSuffix("db").trim().toFloatOrNull()?.takeIf { it in -60f..60f }

    private fun parsePeak(v: String): Float? = v.replace(',', '.').toFloatOrNull()?.takeIf { it > 0f && it < 10f }

    /** Q7.8 fixed point: the integer divided by 256. */
    private fun parseQ78(v: String): Float? = v.toIntOrNull()?.let { it / 256f }
}
