package app.melobox.cloud.tags

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic files built byte by byte, so every field the readers rely on is known. */
class TagReaderTest {

    private fun out(block: ByteArrayOutputStream.() -> Unit) = ByteArrayOutputStream().apply(block).toByteArray()
    private fun ByteArrayOutputStream.u8(v: Int) = write(v and 0xFF)
    private fun ByteArrayOutputStream.be16(v: Int) { u8(v shr 8); u8(v) }
    private fun ByteArrayOutputStream.be24(v: Int) { u8(v shr 16); be16(v) }
    private fun ByteArrayOutputStream.be32(v: Long) { u8((v shr 24).toInt()); be24(v.toInt()) }
    private fun ByteArrayOutputStream.le32(v: Long) { u8(v.toInt()); u8((v shr 8).toInt()); u8((v shr 16).toInt()); u8((v shr 24).toInt()) }
    private fun ByteArrayOutputStream.le64(v: Long) { le32(v and 0xFFFFFFFFL); le32(v ushr 32) }
    private fun ByteArrayOutputStream.ascii(s: String) = write(s.toByteArray(Charsets.ISO_8859_1))
    private fun ByteArrayOutputStream.bytes(b: ByteArray) = write(b)
    private fun syncsafe(n: Int) = byteArrayOf((n shr 21 and 0x7F).toByte(), (n shr 14 and 0x7F).toByte(), (n shr 7 and 0x7F).toByte(), (n and 0x7F).toByte())

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())

    // ---- MP3 ----

    private fun id3Frame(id: String, data: ByteArray) = out { ascii(id); be32(data.size.toLong()); be16(0); bytes(data) }

    private fun mp3(frames: List<ByteArray>, audio: ByteArray): ByteArray {
        val body = frames.fold(ByteArray(0)) { a, f -> a + f }
        return out { ascii("ID3"); u8(3); u8(0); u8(0); bytes(syncsafe(body.size)); bytes(body); bytes(audio) }
    }

    /** One MPEG-1 Layer III 128 kbps 44.1 kHz stereo frame header, optionally with a Xing frame count. */
    private fun mpegFrame(xingFrames: Long? = null) = out {
        u8(0xFF); u8(0xFB); u8(0x90); u8(0x00)
        repeat(32) { u8(0) } // side info
        if (xingFrames != null) { ascii("Xing"); be32(1); be32(xingFrames) }
        repeat(200) { u8(0) }
    }

    @Test
    fun mp3Id3v23WithUtf16Cp1251ReplayGainCoverAndXingDuration() = runTest {
        val title = out { u8(1); bytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte())); bytes("Группа крови".toByteArray(Charsets.UTF_16LE)) }
        // Latin-1 by the spec, really Windows-1251: what old Russian taggers wrote.
        val artist = out { u8(0); bytes("Кино".toByteArray(Charset.forName("windows-1251"))) }
        val album = out { u8(3); ascii(""); bytes("Группа крови".toByteArray(Charsets.UTF_8)) }
        val txxx = out { u8(0); ascii("REPLAYGAIN_TRACK_GAIN"); u8(0); ascii("-7.20 dB") }
        val apic = out { u8(0); ascii("image/jpeg"); u8(0); u8(3); u8(0); bytes(jpeg) }
        val file = mp3(
            listOf(
                id3Frame("TIT2", title), id3Frame("TPE1", artist), id3Frame("TALB", album),
                id3Frame("TRCK", out { u8(0); ascii("3/11") }), id3Frame("TYER", out { u8(0); ascii("1988") }),
                id3Frame("TCON", out { u8(0); ascii("(17)Rock") }), id3Frame("TXXX", txxx), id3Frame("APIC", apic),
            ),
            mpegFrame(xingFrames = 10_000),
        )
        val t = TagReader.read(ArraySource(file))!!
        assertEquals("mp3", t.format)
        assertEquals("Группа крови", t.title)
        assertEquals("Кино", t.artist)
        assertEquals("Группа крови", t.album)
        assertEquals(3, t.track)
        assertEquals(1988, t.year)
        assertEquals("Rock", t.genre)
        assertEquals(listOf("REPLAYGAIN_TRACK_GAIN" to "-7.20 dB"), t.loudness)
        assertEquals("image/jpeg", t.picture!!.mime)
        assertArrayEquals(jpeg, t.picture!!.data)
        // 10000 frames * 1152 samples / 44100 Hz = 261.2 s
        assertEquals(261_224L, t.durationMs)
    }

    @Test
    fun mp3WithoutXingUsesConstantBitrate() = runTest {
        val audio = mpegFrame() + ByteArray(160_000 - 236)
        val t = TagReader.read(ArraySource(mp3(emptyList(), audio)))!!
        // 160000 bytes at 128 kbps = 10 s
        assertEquals(10_000L, t.durationMs)
    }

    // ---- FLAC ----

    private fun flacBlock(type: Int, last: Boolean, body: ByteArray) = out { u8((if (last) 0x80 else 0) or type); be24(body.size); bytes(body) }

    private fun vorbisComments(vararg kv: String) = out {
        le32(3); ascii("vnd"); le32(kv.size.toLong())
        kv.forEach { val b = it.toByteArray(Charsets.UTF_8); le32(b.size.toLong()); bytes(b) }
    }

    private fun pictureBlock() = out {
        be32(3); be32(10); ascii("image/jpeg"); be32(0); repeat(4) { be32(0) }; be32(jpeg.size.toLong()); bytes(jpeg)
    }

    @Test
    fun flacStreamInfoCommentsAndPicture() = runTest {
        val streamInfo = ByteArray(34).also {
            // sample rate 44100 (20 bits) then channels/bps, then 36-bit total samples = 44100 * 200
            val total = 44_100L * 200
            it[10] = (44_100 shr 12).toByte(); it[11] = (44_100 shr 4).toByte(); it[12] = ((44_100 and 0xF) shl 4).toByte()
            it[13] = ((total shr 32) and 0x0F).toByte()
            it[14] = (total shr 24).toByte(); it[15] = (total shr 16).toByte(); it[16] = (total shr 8).toByte(); it[17] = total.toByte()
        }
        val file = out {
            ascii("fLaC")
            bytes(flacBlock(0, false, streamInfo))
            bytes(flacBlock(4, false, vorbisComments("TITLE=Тишина", "ARTIST=Сад камней", "ALBUMARTIST=Сад камней", "ALBUM=Тишина", "TRACKNUMBER=2", "DISCNUMBER=1", "DATE=2022-03-01", "REPLAYGAIN_ALBUM_GAIN=-5.1 dB")))
            bytes(flacBlock(6, true, pictureBlock()))
            repeat(100) { u8(0) }
        }
        val t = TagReader.read(ArraySource(file))!!
        assertEquals("flac", t.format)
        assertEquals("Тишина", t.title)
        assertEquals("Сад камней", t.albumArtist)
        assertEquals(2, t.track)
        assertEquals(2022, t.year)
        assertEquals(200_000L, t.durationMs)
        assertEquals(listOf("REPLAYGAIN_ALBUM_GAIN" to "-5.1 dB"), t.loudness)
        assertArrayEquals(jpeg, t.picture!!.data)
    }

    // ---- Ogg Opus ----

    private fun oggPage(serial: Long, seq: Long, granule: Long, packet: ByteArray) = out {
        ascii("OggS"); u8(0); u8(0); le64(granule); le32(serial); le32(seq); le32(0)
        val lacing = ArrayList<Int>()
        var left = packet.size
        while (left >= 255) { lacing += 255; left -= 255 }
        lacing += left
        u8(lacing.size); lacing.forEach { u8(it) }; bytes(packet)
    }

    @Test
    fun opusHeadTagsAndDurationFromLastPage() = runTest {
        val head = out { ascii("OpusHead"); u8(1); u8(2); u8(312); u8(312 shr 8); le32(48_000); be16(0); u8(0) }
        val tags = out { ascii("OpusTags"); bytes(vorbisComments("TITLE=Ёлка", "ARTIST=Квартал 9", "R128_TRACK_GAIN=-512")) }
        val file = out {
            bytes(oggPage(7, 0, 0, head))
            bytes(oggPage(7, 1, 0, tags))
            bytes(oggPage(7, 2, 48_000L * 180 + 312, ByteArray(500)))
        }
        val t = TagReader.read(ArraySource(file))!!
        assertEquals("opus", t.format)
        assertEquals("Ёлка", t.title)
        assertEquals(listOf("R128_TRACK_GAIN" to "-512"), t.loudness)
        assertEquals(180_000L, t.durationMs)
    }

    // ---- MP4 / M4A ----

    private fun box(type: String, body: ByteArray) = out { be32(8L + body.size); ascii(type); bytes(body) }
    private fun dataBox(kind: Int, value: ByteArray) = box("data", out { be32(kind.toLong()); be32(0); bytes(value) })

    private fun m4a(moovAtEnd: Boolean, mdatSize: Int): ByteArray {
        val mvhd = box("mvhd", out { u8(0); be24(0); be32(0); be32(0); be32(1000); be32(240_000); repeat(80) { u8(0) } })
        val ilst = box(
            "ilst",
            box("©nam", dataBox(1, "Night Ferry".toByteArray())) +
                box("©ART", dataBox(1, "Glass Harbor".toByteArray())) +
                box("trkn", dataBox(0, byteArrayOf(0, 0, 0, 4, 0, 9, 0, 0))) +
                box("covr", dataBox(13, jpeg)) +
                box("----", box("mean", out { be32(0); ascii("com.apple.iTunes") }) + box("name", out { be32(0); ascii("replaygain_track_gain") }) + dataBox(1, "-6.0 dB".toByteArray())),
        )
        val meta = box("meta", out { be32(0); bytes(box("hdlr", ByteArray(25))); bytes(ilst) })
        val moov = box("moov", mvhd + box("udta", meta))
        val ftyp = box("ftyp", out { ascii("M4A "); be32(0); ascii("M4A isom") })
        val mdat = box("mdat", ByteArray(mdatSize))
        return if (moovAtEnd) ftyp + mdat + moov else ftyp + moov + mdat
    }

    @Test
    fun m4aWithIndexAtTheEndIsReadWithoutDownloadingTheAudio() = runTest {
        val file = m4a(moovAtEnd = true, mdatSize = 3_000_000)
        var fetched = 0L
        val counting = CachingSource(file.size.toLong()) { s, e -> fetched += e - s + 1; file.copyOfRange(s.toInt(), e.toInt() + 1) }
        val t = TagReader.read(counting)!!
        assertEquals("Night Ferry", t.title)
        assertEquals("Glass Harbor", t.artist)
        assertEquals(4, t.track)
        assertEquals(240_000L, t.durationMs)
        assertEquals(listOf("replaygain_track_gain" to "-6.0 dB"), t.loudness)
        assertArrayEquals(jpeg, t.picture!!.data)
        assertTrue("read ${fetched} of ${file.size} bytes", fetched < 600_000)
    }

    @Test
    fun m4aWithIndexAtTheStart() = runTest {
        assertEquals("Night Ferry", TagReader.read(ArraySource(m4a(moovAtEnd = false, mdatSize = 1000)))!!.title)
    }

    // ---- others ----

    @Test
    fun wavDurationFromHeader() = runTest {
        val file = out {
            ascii("RIFF"); le32(0); ascii("WAVE")
            ascii("fmt "); le32(16); u8(1); u8(0); u8(2); u8(0); le32(44_100); le32(176_400); u8(4); u8(0); u8(16); u8(0)
            ascii("data"); le32(176_400L * 3)
        }
        assertEquals(3_000L, TagReader.read(ArraySource(file))!!.durationMs)
    }

    @Test
    fun notAudioIsNull() = runTest {
        assertNull(TagReader.read(ArraySource("<html>".toByteArray())))
        assertTrue(TagReader.isAudioKey("Кино/01.FLAC"))
        assertTrue(!TagReader.isAudioKey("cover.jpg"))
    }

    @Test
    fun cachingSourceFetchesPrefetchWindowOnceThenOnlyMissingBlocks() = runTest {
        val file = ByteArray(1_000_000) { it.toByte() }
        val ranges = ArrayList<LongRange>()
        val src = CachingSource(file.size.toLong()) { s, e -> ranges += s..e; file.copyOfRange(s.toInt(), e.toInt() + 1) }
        src.read(0, 10)
        src.read(100_000, 50) // inside the 256 KB prefetch: no new request
        assertEquals(1, ranges.size)
        val tail = src.read(999_990, 10)
        assertEquals(2, ranges.size)
        assertEquals(file[999_995], tail[5])
    }
}
