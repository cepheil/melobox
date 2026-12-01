package app.melobox.transcode

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscodeMathTest {

    // ---------- Ogg ----------

    @Test
    fun oggCrcMatchesTheReferenceCheckValue() {
        // CRC-32/CKSUM("123456789") = 0x765E7680 = Ogg's CRC with the final XOR applied.
        assertEquals(0x765E7680 xor -1, OggCrc.of("123456789".toByteArray()))
    }

    @Test
    fun oggPagesAreWellFormed() {
        val out = ByteArrayOutputStream()
        val w = OggOpusWriter(out, serial = 0x1234)
        w.writeHeaders(channels = 2, preSkip = 312, inputSampleRate = 44100, tags = OpusTags("Melobox", listOf("title" to "Кукушка")))
        // 600 packets of 300 bytes (multi-segment lacing), 20 ms each.
        repeat(600) { i -> w.writePacket(ByteArray(300) { (i + it).toByte() }, granuleAfter = 312L + (i + 1) * 960) }
        w.finish(finalGranule = 312L + 600 * 960 - 100)

        val pages = parse(out.toByteArray())
        assertTrue(pages.size > 3)
        assertEquals(2, pages[0].flags) // BOS
        assertEquals("OpusHead", String(pages[0].packets[0], 0, 8))
        assertEquals(312, ByteBuffer.wrap(pages[0].packets[0]).order(ByteOrder.LITTLE_ENDIAN).getShort(10).toInt())
        assertEquals("OpusTags", String(pages[1].packets[0], 0, 8))
        assertTrue(String(pages[1].packets[0], Charsets.UTF_8).contains("TITLE=Кукушка"))
        assertEquals(4, pages.last().flags) // EOS
        assertEquals(312L + 600 * 960 - 100, pages.last().granule)
        assertEquals((0 until pages.size).toList(), pages.map { it.sequence })
        assertEquals(600, pages.drop(2).sumOf { it.packets.size })
        assertTrue(pages.drop(2).all { p -> p.packets.all { it.size == 300 } })
    }

    private class Page(val flags: Int, val granule: Long, val sequence: Int, val packets: List<ByteArray>)

    private fun parse(data: ByteArray): List<Page> {
        val pages = ArrayList<Page>()
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        var p = 0
        while (p < data.size) {
            assertEquals("OggS", String(data, p, 4))
            val segs = data[p + 26].toInt() and 0xff
            val lacing = (0 until segs).map { data[p + 27 + it].toInt() and 0xff }
            val len = 27 + segs + lacing.sum()
            val crc = b.getInt(p + 22)
            val copy = data.copyOfRange(p, p + len).also { for (i in 22..25) it[i] = 0 }
            assertEquals("page CRC", crc, OggCrc.of(copy))
            val packets = ArrayList<ByteArray>()
            var o = p + 27 + segs
            var cur = ByteArrayOutputStream()
            for (l in lacing) {
                cur.write(data, o, l); o += l
                if (l < 255) { packets += cur.toByteArray(); cur = ByteArrayOutputStream() }
            }
            pages += Page(data[p + 5].toInt(), b.getLong(p + 6), b.getInt(p + 18), packets)
            p += len
        }
        return pages
    }

    // ---------- Resampler ----------

    private fun sine(rate: Int, hz: Double, seconds: Double, amp: Double, channels: Int = 2): FloatArray {
        val n = (rate * seconds).toInt()
        return FloatArray(n * channels) { i -> (amp * sin(2 * PI * hz * (i / channels) / rate)).toFloat() }
    }

    private fun resampleAll(input: FloatArray, inRate: Int, outRate: Int, channels: Int, chunk: Int = 1000): FloatArray {
        val r = Resampler(inRate, outRate, channels)
        val out = ArrayList<FloatArray>()
        var i = 0
        while (i < input.size) {
            val end = minOf(input.size, i + chunk * channels)
            out += r.process(input.copyOfRange(i, end))
            i = end
        }
        out += r.finish()
        return out.fold(FloatArray(0)) { a, b -> a + b }
    }

    @Test
    fun cdRateSineBecomesTheSame48kHzSine() {
        val inFrames = 44100
        val out = resampleAll(sine(44100, 1000.0, 1.0, 0.5), 44100, 48000, 2)
        assertEquals(48000 * 2, out.size) // ceil(44100 * 160 / 147) frames, both channels
        // Away from the edges the output is the ideal 48 kHz sine to better than -90 dB.
        var maxErr = 0.0
        for (n in 2000 until 46000) {
            val ideal = 0.5 * sin(2 * PI * 1000.0 * n / 48000)
            maxErr = maxOf(maxErr, abs(out[2 * n] - ideal), abs(out[2 * n + 1] - ideal))
        }
        assertTrue("max error $maxErr", 20 * log10(maxErr / 0.5) < -90)
        assertEquals(inFrames, 44100)
    }

    @Test
    fun chunkSizeDoesNotChangeTheOutput() {
        val input = sine(44100, 3000.0, 0.3, 0.7)
        val a = resampleAll(input, 44100, 48000, 2, chunk = 37)
        val b = resampleAll(input, 44100, 48000, 2, chunk = 5000)
        assertEquals(a.size, b.size)
        for (i in a.indices) assertEquals(a[i], b[i], 1e-6f)
    }

    @Test
    fun downsamplingRemovesWhatCannotFitBelow24kHz() {
        // 30 kHz in a 96 kHz file can't exist at 48 kHz: it must be filtered, not folded to 18 kHz.
        val out = resampleAll(sine(96000, 30000.0, 0.5, 0.5, channels = 1), 96000, 48000, 1)
        assertEquals(24000, out.size)
        val rms = sqrt(out.copyOfRange(2000, 22000).map { it.toDouble() * it }.average())
        assertTrue("alias level ${20 * log10(rms / 0.354)}", 20 * log10(rms / 0.354) < -60)
    }

    // ---------- Loudness (EBU Tech 3341 test signals) ----------

    private fun loudnessOf(pcm: FloatArray, rate: Int, channels: Int = 2) =
        Loudness(rate, channels).apply { add(pcm) }.integrated()!!

    @Test
    fun stereoSineAtMinus23dBFSIsMinus23LUFS() {
        val amp = 10.0.pow(-23.0 / 20)
        assertEquals(-23.0, loudnessOf(sine(48000, 1000.0, 20.0, amp), 48000), 0.1)
        assertEquals(-23.0, loudnessOf(sine(44100, 1000.0, 20.0, amp), 44100), 0.1)
    }

    @Test
    fun stereoSineAtMinus33dBFSIsMinus33LUFS() {
        assertEquals(-33.0, loudnessOf(sine(48000, 1000.0, 20.0, 10.0.pow(-33.0 / 20)), 48000), 0.1)
    }

    @Test
    fun gatingIgnoresSilenceAndVeryQuietParts() {
        // Tech 3341 case 3: -36 dBFS 10 s, -23 dBFS 60 s, -36 dBFS 10 s → -23 LUFS (relative gate).
        val q = sine(48000, 1000.0, 10.0, 10.0.pow(-36.0 / 20))
        val l = sine(48000, 1000.0, 60.0, 10.0.pow(-23.0 / 20))
        assertEquals(-23.0, loudnessOf(q + l + q, 48000), 0.1)
        assertEquals(-23.0, loudnessOf(l + FloatArray(48000 * 2 * 10), 48000), 0.1)
        assertNull(Loudness(48000, 2).apply { add(FloatArray(48000 * 2 * 5)) }.integrated())
    }

    @Test
    fun r128GainIsRelativeToMinus23() {
        assertEquals(0, Loudness.r128GainQ78(-23.0))
        assertEquals(-9 * 256, Loudness.r128GainQ78(-14.0)) // a loud master gets turned down 9 dB
    }
}

class OpusTagEditorTest {
    @org.junit.Rule @JvmField val tmp = org.junit.rules.TemporaryFolder()

    @Test
    fun rewritesTagsAndKeepsAudioPagesIntact() {
        val f = tmp.newFile("a.opus")
        f.outputStream().use { out ->
            val w = OggOpusWriter(out, serial = 77)
            w.writeHeaders(2, 312, 44100, tags = OpusTags("v", listOf("TITLE" to "A", "R128_TRACK_GAIN" to "-512")))
            repeat(200) { i -> w.writePacket(ByteArray(400) { (it * i).toByte() }, 312L + (i + 1) * 960) }
            w.finish(312L + 200 * 960)
        }
        val before = f.readBytes()
        assertEquals("-512", OpusTagEditor.read(f).toMap()["R128_TRACK_GAIN"])

        OpusTagEditor.edit(f) { it.filterNot { t -> t.first == "R128_ALBUM_GAIN" } + ("R128_ALBUM_GAIN" to "-300") }
        val tags = OpusTagEditor.read(f).toMap()
        assertEquals("A", tags["TITLE"])
        assertEquals("-300", tags["R128_ALBUM_GAIN"])
        // Same number of pages, every CRC valid, audio bytes unchanged.
        val after = f.readBytes()
        assertEquals(before.size + "R128_ALBUM_GAIN=-300".length + 4, after.size)
        var p = 0
        var pages = 0
        while (p < after.size) {
            val segs = after[p + 26].toInt() and 0xff
            val len = 27 + segs + (0 until segs).sumOf { after[p + 27 + it].toInt() and 0xff }
            val page = after.copyOfRange(p, p + len)
            val crc = java.nio.ByteBuffer.wrap(page, 22, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
            for (i in 22..25) page[i] = 0
            assertEquals(crc, OggCrc.of(page))
            p += len; pages++
        }
        assertTrue(after.copyOfRange(after.size - 1000, after.size).contentEquals(before.copyOfRange(before.size - 1000, before.size)))
    }

    @Test
    fun albumLoudnessIsEnergyAverageByDuration() {
        assertEquals(-14.0, AlbumLoudness.combine(listOf(-14.0 to 1000L, -14.0 to 3000L))!!, 1e-9)
        // A quiet intro barely moves a loud album.
        val l = AlbumLoudness.combine(listOf(-30.0 to 60_000L, -10.0 to 240_000L))!!
        assertTrue(l > -11.0 && l < -10.9)
        assertEquals(-21.0, AlbumLoudness.lufsFromR128("-512")!!, 1e-9)
    }
}
