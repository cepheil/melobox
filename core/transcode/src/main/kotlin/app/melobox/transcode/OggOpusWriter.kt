package app.melobox.transcode

import java.io.OutputStream

/**
 * Writes an Ogg Opus stream (RFC 7845): OpusHead and OpusTags pages, then audio packets.
 *
 * Gapless: [preSkip] samples at the start are the encoder's lookahead and are dropped by the
 * player; the last page's granule position marks the true end, so padding is trimmed too.
 * Granule positions always count 48 kHz samples, whatever the source rate was.
 */
class OggOpusWriter(
    private val out: OutputStream,
    private val serial: Int,
    /** Page sequence number of the first page written by this writer. */
    firstSequence: Int = 0,
) {
    private var sequence = firstSequence
    private val packets = ArrayList<ByteArray>()
    private var pageBytes = 0
    private var lastGranule = 0L

    /** Header pages: OpusHead (beginning of stream) and OpusTags, each on its own page. */
    fun writeHeaders(channels: Int, preSkip: Int, inputSampleRate: Int, outputGainQ78: Int = 0, tags: OpusTags) {
        val head = ByteArray(19)
        "OpusHead".toByteArray(Charsets.US_ASCII).copyInto(head)
        head[8] = 1 // version
        head[9] = channels.toByte()
        le16(head, 10, preSkip)
        le32(head, 12, inputSampleRate)
        le16(head, 16, outputGainQ78)
        head[18] = 0 // channel mapping family 0: mono or stereo
        writePage(listOf(head), granule = 0, bos = true, eos = false)
        writeTagsPage(tags.encode())
    }

    /** The OpusTags packet on its own page (tags stay far below the 64 KB one page can hold). */
    fun writeTagsPage(packet: ByteArray) = writePage(listOf(packet), granule = 0, bos = false, eos = false)

    /** Adds an audio packet; [granuleAfter] is the 48 kHz sample position at its end (incl. pre-skip). */
    fun writePacket(packet: ByteArray, granuleAfter: Long) {
        // Keep pages near 4 KB and under the 255-segment limit, like libopusenc does.
        val segments = packets.sumOf { it.size / 255 + 1 } + packet.size / 255 + 1
        if (packets.isNotEmpty() && (pageBytes + packet.size > PAGE_TARGET || segments > 255)) flush(eos = false)
        packets += packet
        pageBytes += packet.size
        lastGranule = granuleAfter
    }

    /** Ends the stream; [finalGranule] = pre-skip + real sample count, which trims the padding. */
    fun finish(finalGranule: Long) {
        lastGranule = finalGranule
        flush(eos = true)
    }

    private fun flush(eos: Boolean) {
        writePage(packets.toList(), lastGranule, bos = false, eos = eos)
        packets.clear()
        pageBytes = 0
    }

    private fun writePage(packets: List<ByteArray>, granule: Long, bos: Boolean, eos: Boolean) {
        val lacing = ArrayList<Int>()
        for (p in packets) {
            var left = p.size
            while (left >= 255) { lacing += 255; left -= 255 }
            lacing += left // a packet that is a multiple of 255 ends with a 0 segment
        }
        require(lacing.size <= 255) { "too many segments for one page" }
        val body = packets.sumOf { it.size }
        val page = ByteArray(27 + lacing.size + body)
        "OggS".toByteArray(Charsets.US_ASCII).copyInto(page)
        page[4] = 0
        page[5] = ((if (bos) 2 else 0) or (if (eos) 4 else 0)).toByte()
        for (i in 0 until 8) page[6 + i] = (granule ushr (8 * i)).toByte()
        le32(page, 14, serial)
        le32(page, 18, sequence++)
        // CRC (bytes 22..25) is computed with the field zeroed.
        page[26] = lacing.size.toByte()
        lacing.forEachIndexed { i, v -> page[27 + i] = v.toByte() }
        var o = 27 + lacing.size
        for (p in packets) { p.copyInto(page, o); o += p.size }
        le32(page, 22, OggCrc.of(page))
        out.write(page)
    }

    val nextSequence: Int get() = sequence

    private companion object {
        const val PAGE_TARGET = 4000

        fun le16(b: ByteArray, at: Int, v: Int) {
            b[at] = v.toByte(); b[at + 1] = (v shr 8).toByte()
        }

        fun le32(b: ByteArray, at: Int, v: Int) {
            for (i in 0 until 4) b[at + i] = (v shr (8 * i)).toByte()
        }
    }
}

/** The Vorbis-comment style tag block of an Ogg Opus file. */
class OpusTags(private val vendor: String, private val comments: List<Pair<String, String>>) {
    fun encode(): ByteArray {
        val v = vendor.toByteArray(Charsets.UTF_8)
        val items = comments.map { (k, value) -> "${k.uppercase()}=$value".toByteArray(Charsets.UTF_8) }
        val buf = java.io.ByteArrayOutputStream()
        buf.write("OpusTags".toByteArray(Charsets.US_ASCII))
        fun u32(x: Int) { for (i in 0 until 4) buf.write(x shr (8 * i)) }
        u32(v.size); buf.write(v)
        u32(items.size)
        for (c in items) { u32(c.size); buf.write(c) }
        return buf.toByteArray()
    }
}

/** Ogg's CRC-32: polynomial 0x04C11DB7, not reflected, initial value 0. */
object OggCrc {
    private val table = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
        r
    }

    fun of(data: ByteArray, from: Int = 0, to: Int = data.size): Int {
        var crc = 0
        for (i in from until to) crc = (crc shl 8) xor table[((crc ushr 24) xor (data[i].toInt() and 0xff)) and 0xff]
        return crc
    }
}
