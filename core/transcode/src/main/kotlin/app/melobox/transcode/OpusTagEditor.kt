package app.melobox.transcode

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.log10
import kotlin.math.pow

/**
 * Reads and rewrites the OpusTags of an Ogg Opus file without touching the audio: pages are
 * copied as they are, only renumbered (and their CRC redone) if the tag block changed size in pages.
 */
object OpusTagEditor {

    fun read(file: File): List<Pair<String, String>> = read(file.readBytes())

    fun read(data: ByteArray): List<Pair<String, String>> = parseTags(readHeaders(data).tagsPacket).second

    /** Replaces the comments with [edit] of the current ones; written to a temp file, then renamed. */
    fun edit(file: File, edit: (List<Pair<String, String>>) -> List<Pair<String, String>>) {
        val bytes = edit(file.readBytes(), edit)
        val tmp = File(file.path + ".tags")
        tmp.writeBytes(bytes)
        try {
            // Atomic replace: a player reading the old file keeps its open copy.
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
    }

    /** The whole file with new comments; for files reachable only as streams (the user's folder). */
    fun edit(data: ByteArray, edit: (List<Pair<String, String>>) -> List<Pair<String, String>>): ByteArray {
        val h = readHeaders(data)
        val (vendor, comments) = parseTags(h.tagsPacket)
        val newTags = OpusTags(vendor, edit(comments)).encode()
        val serial = le32(data, 14)

        val out = ByteArrayOutputStream(data.size + 1024)
        out.write(data, 0, h.headPageEnd) // OpusHead page, unchanged
        val w = OggOpusWriter(out, serial, firstSequence = 1)
        w.writeTagsPage(newTags)
        var seq = w.nextSequence
        // Audio pages: same bytes, new sequence numbers if the tag pages changed in count.
        var p = h.tagsEnd
        while (p < data.size) {
            val len = pageLength(data, p)
            val page = data.copyOfRange(p, p + len)
            if (le32(page, 18) != seq) {
                putLe32(page, 18, seq)
                putLe32(page, 22, 0)
                putLe32(page, 22, OggCrc.of(page))
            }
            out.write(page)
            seq++
            p += len
        }
        return out.toByteArray()
    }

    private class Headers(val headPageEnd: Int, val tagsPacket: ByteArray, val tagsEnd: Int)

    private fun readHeaders(data: ByteArray): Headers {
        if (data.size < 27 || String(data, 0, 4, Charsets.US_ASCII) != "OggS") throw IOException("not an Ogg file")
        val headEnd = pageLength(data, 0)
        // The tag packet may span pages: collect segments until one shorter than 255 ends it.
        val packet = ByteArrayOutputStream()
        var p = headEnd
        while (true) {
            if (p >= data.size) throw IOException("no OpusTags")
            val segs = data[p + 26].toInt() and 0xff
            var o = p + 27 + segs
            var done = false
            for (i in 0 until segs) {
                val l = data[p + 27 + i].toInt() and 0xff
                packet.write(data, o, l)
                o += l
                if (l < 255) { done = true; break }
            }
            p += pageLength(data, p)
            if (done) break
        }
        val tags = packet.toByteArray()
        if (tags.size < 8 || String(tags, 0, 8, Charsets.US_ASCII) != "OpusTags") throw IOException("not Ogg Opus")
        return Headers(headEnd, tags, p)
    }

    private fun parseTags(t: ByteArray): Pair<String, List<Pair<String, String>>> {
        var o = 8
        val vLen = le32(t, o); o += 4
        val vendor = String(t, o, vLen, Charsets.UTF_8); o += vLen
        val n = le32(t, o); o += 4
        val list = ArrayList<Pair<String, String>>(n)
        repeat(n) {
            val len = le32(t, o); o += 4
            val c = String(t, o, len, Charsets.UTF_8); o += len
            val eq = c.indexOf('=')
            if (eq > 0) list += c.substring(0, eq).uppercase() to c.substring(eq + 1)
        }
        return vendor to list
    }

    private fun pageLength(d: ByteArray, p: Int): Int {
        val segs = d[p + 26].toInt() and 0xff
        var body = 0
        for (i in 0 until segs) body += d[p + 27 + i].toInt() and 0xff
        return 27 + segs + body
    }

    private fun le32(b: ByteArray, at: Int) =
        (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8) or ((b[at + 2].toInt() and 0xff) shl 16) or (b[at + 3].toInt() shl 24)

    private fun putLe32(b: ByteArray, at: Int, v: Int) {
        for (i in 0 until 4) b[at + i] = (v shr (8 * i)).toByte()
    }
}

/** Album loudness from its tracks' loudness and durations. */
object AlbumLoudness {
    /**
     * Energy average weighted by duration. Exact for gating-free audio and within a few tenths
     * of a dB of a full album measurement for real albums (the per-track gates differ slightly).
     */
    fun combine(tracks: List<Pair<Double, Long>>): Double? {
        val total = tracks.sumOf { it.second }
        if (tracks.isEmpty() || total <= 0) return null
        val energy = tracks.sumOf { (lufs, ms) -> 10.0.pow(lufs / 10.0) * ms } / total
        return 10.0 * log10(energy)
    }

    /** Loudness back from an R128 gain tag (Q7.8 dB relative to -23 LUFS). */
    fun lufsFromR128(q78: String): Double? = q78.trim().toIntOrNull()?.let { -23.0 - it / 256.0 }
}
