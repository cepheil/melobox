package app.melobox.player.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayGainTest {

    @Test
    fun parsesReplayGainInAllCommonSpellings() {
        val l = ReplayGain.parse(
            listOf(
                "REPLAYGAIN_TRACK_GAIN" to "-7.23 dB",
                "replaygain_album_gain" to "-6,5 dB",
                "com.apple.iTunes:replaygain_track_peak" to "0.988",
                "REPLAYGAIN_ALBUM_PEAK" to "1.02",
                "TITLE" to "ignored",
            ),
        )
        assertEquals(-7.23f, l.trackGainDb!!, 1e-4f)
        assertEquals(-6.5f, l.albumGainDb!!, 1e-4f)
        assertEquals(0.988f, l.trackPeak!!, 1e-4f)
        assertEquals(1.02f, l.albumPeak!!, 1e-4f)
    }

    @Test
    fun opusR128IsShiftedToReplayGainReference() {
        // -512 / 256 = -2 dB relative to -23 LUFS → +3 dB relative to -18 LUFS.
        val l = ReplayGain.parse(listOf("R128_TRACK_GAIN" to "-512", "REPLAYGAIN_TRACK_GAIN" to "-9 dB"))
        assertEquals(3f, l.trackGainDb!!, 1e-4f)
    }

    @Test
    fun garbageIsIgnored() {
        val l = ReplayGain.parse(listOf("REPLAYGAIN_TRACK_GAIN" to "loud", "REPLAYGAIN_TRACK_PEAK" to "-1"))
        assertTrue(l.isEmpty)
        assertNull(l.trackPeak)
    }

    @Test
    fun autoUsesAlbumGainOnlyForAlbumsInOrder() {
        val l = Loudness(trackGainDb = -8f, albumGainDb = -6f)
        // Normal = -14 LUFS, 4 dB above the -18 reference.
        assertEquals(-2f, ReplayGain.gainDb(l, NormMode.AUTO, NormLevel.NORMAL, albumInOrder = true)!!, 1e-4f)
        assertEquals(-4f, ReplayGain.gainDb(l, NormMode.AUTO, NormLevel.NORMAL, albumInOrder = false)!!, 1e-4f)
        assertEquals(-2f, ReplayGain.gainDb(l, NormMode.ALBUM, NormLevel.NORMAL, albumInOrder = false)!!, 1e-4f)
        assertEquals(-4f, ReplayGain.gainDb(l, NormMode.TRACK, NormLevel.NORMAL, albumInOrder = true)!!, 1e-4f)
    }

    @Test
    fun levelsShiftTheTarget() {
        val l = Loudness(trackGainDb = -8f)
        assertEquals(-1f, ReplayGain.gainDb(l, NormMode.TRACK, NormLevel.LOUD, false)!!, 1e-4f)
        assertEquals(-9f, ReplayGain.gainDb(l, NormMode.TRACK, NormLevel.QUIET, false)!!, 1e-4f)
    }

    @Test
    fun missingDataFallsBackOrGivesNull() {
        assertEquals(-4f, ReplayGain.gainDb(Loudness(trackGainDb = -8f), NormMode.ALBUM, NormLevel.NORMAL, true)!!, 1e-4f)
        assertNull(ReplayGain.gainDb(Loudness(), NormMode.AUTO, NormLevel.NORMAL, true))
        assertNull(ReplayGain.gainDb(Loudness(trackGainDb = -8f), NormMode.OFF, NormLevel.NORMAL, true))
    }

    @Test
    fun peakLimitsPositiveGain() {
        // Quiet track wants +6 dB, but its peak 0.8 allows only ~+1.94 dB before clipping.
        val l = Loudness(trackGainDb = 2f, trackPeak = 0.8f)
        assertEquals(1.94f, ReplayGain.gainDb(l, NormMode.TRACK, NormLevel.NORMAL, false)!!, 0.01f)
    }
}
