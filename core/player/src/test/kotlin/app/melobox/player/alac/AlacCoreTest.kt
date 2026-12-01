package app.melobox.player.alac

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Lossless means bit-exact: each fixture is raw PCM plus the same audio encoded to ALAC by ffmpeg
 * (`ffmpeg -c:a alac`, 24-bit with `-sample_fmt s32p`); decoding the ALAC must give back the PCM byte for byte.
 */
class AlacCoreTest {

    @Test fun stereo16WithSilence() = check("s16_stereo", 16, 2, 44100)
    @Test fun stereo24() = check("s24_stereo", 24, 2, 48000)
    @Test fun mono16() = check("s16_mono", 16, 1, 22050)
    @Test fun incompressibleNoiseUsesVerbatimFrames() = check("noise_stereo", 16, 2, 44100)

    @Test
    fun cookieParsesBareOrWrappedInItsAtom() {
        val (cookie, _) = Mp4.alacTrack(resource("s16_stereo.m4a"))
        val bare = AlacConfig.parse(cookie)
        val wrapped = AlacConfig.parse(ByteBuffer.allocate(36).putInt(36).put("alac".toByteArray()).putInt(0).put(cookie.copyOfRange(0, 24)).array())
        assertEquals(bare.frameLength, wrapped.frameLength)
        assertEquals(bare.sampleRate, wrapped.sampleRate)
        assertEquals(2, wrapped.numChannels)
    }

    private fun check(name: String, bits: Int, channels: Int, rate: Int) {
        val (cookie, frames) = Mp4.alacTrack(resource("$name.m4a"))
        val config = AlacConfig.parse(cookie)
        assertEquals(bits, config.bitDepth)
        assertEquals(channels, config.numChannels)
        assertEquals(rate, config.sampleRate)
        val core = AlacCore(config)
        val out = ByteArray(config.frameLength * channels * config.outputBytesPerSample)
        val pcm = ByteArrayOutputStream()
        for (f in frames) {
            val samples = core.decode(f, f.size, out)
            pcm.write(out, 0, samples * channels * config.outputBytesPerSample)
        }
        val expected = resource("$name.pcm")
        assertEquals("decoded length", expected.size, pcm.size())
        assertArrayEquals(expected, pcm.toByteArray())
    }

    private fun resource(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/alac/$name")) { "missing fixture $name" }.use { it.readBytes() }
}

/** Just enough MP4 parsing to pull the ALAC cookie and frames out of an ffmpeg-made .m4a. */
private object Mp4 {
    fun alacTrack(file: ByteArray): Pair<ByteArray, List<ByteArray>> {
        val b = ByteBuffer.wrap(file)
        val stbl = path(b, 0, file.size, "moov", "trak", "mdia", "minf", "stbl")
        val stsd = child(b, stbl.first, stbl.second, "stsd")
        // stsd: version/flags, count, then the 'alac' sample entry (36 bytes of audio entry fields)
        // whose child is the 'alac' atom: size, type, version/flags, then the 24-byte cookie.
        val inner = stsd.first + 8 + 36
        check(String(file, inner + 4, 4) == "alac") { "no alac atom" }
        val cookie = file.copyOfRange(inner + 12, inner + 12 + 24)

        val stsz = child(b, stbl.first, stbl.second, "stsz")
        val fixed = b.getInt(stsz.first + 4)
        val count = b.getInt(stsz.first + 8)
        val sizes = IntArray(count) { if (fixed != 0) fixed else b.getInt(stsz.first + 12 + 4 * it) }
        val stco = child(b, stbl.first, stbl.second, "stco")
        val chunks = IntArray(b.getInt(stco.first + 4)) { b.getInt(stco.first + 8 + 4 * it) }
        val stsc = child(b, stbl.first, stbl.second, "stsc")
        val entries = b.getInt(stsc.first + 4)
        val perChunk = IntArray(chunks.size)
        for (e in 0 until entries) {
            val first = b.getInt(stsc.first + 8 + 12 * e) - 1
            val spc = b.getInt(stsc.first + 12 + 12 * e)
            val next = if (e + 1 < entries) b.getInt(stsc.first + 8 + 12 * (e + 1)) - 1 else chunks.size
            for (c in first until next) perChunk[c] = spc
        }
        val frames = ArrayList<ByteArray>()
        var s = 0
        for (c in chunks.indices) {
            var off = chunks[c]
            repeat(perChunk[c]) {
                frames += file.copyOfRange(off, off + sizes[s])
                off += sizes[s++]
            }
        }
        return cookie to frames
    }

    private fun path(b: ByteBuffer, start: Int, end: Int, vararg names: String): Pair<Int, Int> {
        var range = start to end
        for (n in names) range = child(b, range.first, range.second, n)
        return range
    }

    /** Payload range (after the 8-byte header) of the first child box [type] in [start, end). */
    private fun child(b: ByteBuffer, start: Int, end: Int, type: String): Pair<Int, Int> {
        var p = start
        while (p + 8 <= end) {
            val size = b.getInt(p)
            val t = String(ByteArray(4) { b.get(p + 4 + it) })
            if (t == type) return (p + 8) to (p + size)
            p += size
        }
        error("box $type not found")
    }
}
