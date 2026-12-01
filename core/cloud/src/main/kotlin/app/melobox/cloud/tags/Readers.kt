package app.melobox.cloud.tags

/** FLAC: STREAMINFO (duration), VORBIS_COMMENT, PICTURE. May follow an ID3v2 tag. */
internal object FlacReader {
    suspend fun read(src: ByteSource, start: Long): AudioTags {
        var tags = AudioTags(format = "flac")
        var p = start + 4 // "fLaC"
        while (p + 4 <= src.size) {
            val h = src.read(p, 4)
            if (h.size < 4) break
            val last = (h[0].toInt() and 0x80) != 0
            val type = h[0].toInt() and 0x7F
            val len = Bytes.u24be(h, 1)
            p += 4
            when (type) {
                0 -> {
                    val si = src.read(p, len)
                    if (si.size >= 18) {
                        val rate = (Bytes.u24be(si, 10) shr 4)
                        val total = ((si[13].toLong() and 0x0F) shl 32) or Bytes.u32be(si, 14)
                        if (rate > 0 && total > 0) tags = tags.copy(durationMs = total * 1000 / rate)
                    }
                }
                4 -> tags = vorbisCommentsToTags(parseVorbisCommentList(src.read(p, len), 0), tags)
                6 -> if (tags.picture == null && len <= MAX_PICTURE) tags = tags.copy(picture = parsePictureBlock(src.read(p, len)))
            }
            p += len
            if (last) break
        }
        return tags
    }

    /** FLAC PICTURE block body (also the payload of METADATA_BLOCK_PICTURE). Big-endian. */
    fun parsePictureBlock(b: ByteArray): Picture? {
        var p = 4 // picture type
        if (p + 4 > b.size) return null
        val mimeLen = Bytes.u32be(b, p).toInt(); p += 4
        if (mimeLen < 0 || p + mimeLen > b.size) return null
        val mime = Bytes.ascii(b, p, mimeLen).ifEmpty { "image/jpeg" }; p += mimeLen
        if (p + 4 > b.size) return null
        val descLen = Bytes.u32be(b, p).toInt(); p += 4 + descLen
        p += 16 // width, height, depth, colors
        if (p + 4 > b.size) return null
        val dataLen = Bytes.u32be(b, p).toInt(); p += 4
        if (dataLen <= 0 || p + dataLen > b.size) return null
        return Picture(mime, b.copyOfRange(p, p + dataLen))
    }

    private const val MAX_PICTURE = 8 * 1024 * 1024
}

/** Ogg Vorbis and Opus: identification and comment packets, duration from the last page. */
internal object OggReader {
    suspend fun read(src: ByteSource): AudioTags {
        val packets = ArrayList<ByteArray>()
        val current = java.io.ByteArrayOutputStream()
        var p = 0L
        var serial = -1L
        var read = 0L
        while (packets.size < 2 && p + 27 <= src.size && read < MAX_HEADERS) {
            val h = src.read(p, 27)
            if (h.size < 27 || Bytes.ascii(h, 0, 4) != "OggS") break
            val pageSerial = Bytes.u32le(h, 14)
            val segments = h[26].toInt() and 0xFF
            val lacing = src.read(p + 27, segments)
            val bodyLen = lacing.sumOf { it.toInt() and 0xFF }
            val body = src.read(p + 27 + segments, bodyLen)
            if (serial == -1L) serial = pageSerial
            if (pageSerial == serial) {
                var off = 0
                for (l in lacing) {
                    val n = l.toInt() and 0xFF
                    current.write(body, off, minOf(n, body.size - off).coerceAtLeast(0))
                    off += n
                    if (n < 255) {
                        packets += current.toByteArray()
                        current.reset()
                        if (packets.size == 2) break
                    }
                }
            }
            p += 27 + segments + bodyLen
            read += 27 + segments + bodyLen
        }
        if (packets.isEmpty()) return AudioTags(format = "ogg")
        val id = packets[0]
        val opus = id.size >= 19 && Bytes.ascii(id, 0, 8) == "OpusHead"
        val vorbis = id.size >= 16 && id[0].toInt() == 1 && Bytes.ascii(id, 1, 6) == "vorbis"
        var tags = AudioTags(format = if (opus) "opus" else "ogg")
        val comments = packets.getOrNull(1)
        if (comments != null) {
            val list = when {
                opus && comments.size > 8 && Bytes.ascii(comments, 0, 8) == "OpusTags" -> parseVorbisCommentList(comments, 8)
                vorbis && comments.size > 7 && comments[0].toInt() == 3 -> parseVorbisCommentList(comments, 7)
                else -> emptyList()
            }
            tags = vorbisCommentsToTags(list, tags)
        }
        val granule = lastGranule(src, serial)
        val duration = when {
            granule == null -> null
            opus -> ((granule - Bytes.u16le(id, 10)) * 1000 / 48_000).takeIf { it > 0 }
            vorbis -> Bytes.u32le(id, 12).takeIf { it > 0 }?.let { granule * 1000 / it }
            else -> null
        }
        return tags.copy(durationMs = duration)
    }

    /** Granule position of the last page of the stream: the total sample count. */
    private suspend fun lastGranule(src: ByteSource, serial: Long): Long? {
        val tailLen = minOf(src.size, 64L * 1024).toInt()
        val tail = src.read(src.size - tailLen, tailLen)
        var i = tail.size - 27
        while (i >= 0) {
            if (tail[i] == 'O'.code.toByte() && Bytes.ascii(tail, i, 4) == "OggS" && Bytes.u32le(tail, i + 14) == serial) {
                val g = Bytes.u64le(tail, i + 6)
                if (g > 0) return g
            }
            i--
        }
        return null
    }

    private const val MAX_HEADERS = 8L * 1024 * 1024
}

/** MP4 / M4A: mvhd duration and iTunes ilst items. The moov box may be at the end of the file. */
internal object Mp4Reader {
    suspend fun read(src: ByteSource): AudioTags {
        // Walk top-level boxes by their headers only: mdat is skipped without reading it.
        var p = 0L
        var moov: ByteArray? = null
        while (p + 8 <= src.size) {
            val h = src.read(p, 16)
            if (h.size < 8) break
            var size = Bytes.u32be(h, 0)
            val type = Bytes.ascii(h, 4, 4)
            var header = 8
            if (size == 1L && h.size >= 16) { size = Bytes.u64be(h, 8); header = 16 }
            if (size == 0L) size = src.size - p
            if (size < header) break
            if (type == "moov") {
                if (size <= MAX_MOOV) moov = src.read(p + header, (size - header).toInt())
                break
            }
            p += size
        }
        val m = moov ?: return AudioTags(format = "m4a")
        var tags = AudioTags(format = "m4a")
        children(m, 0, m.size).firstOrNull { it.type == "mvhd" }?.let { b ->
            val v = m[b.start].toInt()
            val (scale, dur) = if (v == 1) Bytes.u32be(m, b.start + 20) to Bytes.u64be(m, b.start + 24)
            else Bytes.u32be(m, b.start + 12) to Bytes.u32be(m, b.start + 16)
            if (scale > 0) tags = tags.copy(durationMs = dur * 1000 / scale)
        }
        val ilst = findIlst(m, 0, m.size) ?: return tags
        val text = HashMap<String, String>()
        val free = ArrayList<Pair<String, String>>()
        var trkn: Int? = null
        var disk: Int? = null
        var picture: Picture? = null
        for (item in children(m, ilst.start, ilst.end)) {
            if (item.type == "----") {
                val kids = children(m, item.start, item.end)
                val name = kids.firstOrNull { it.type == "name" }?.let { String(m, it.start + 4, it.end - it.start - 4, Charsets.UTF_8) }
                val value = kids.firstOrNull { it.type == "data" }?.let { String(m, it.start + 8, it.end - it.start - 8, Charsets.UTF_8) }
                if (name != null && value != null) free += name to value
                continue
            }
            val data = children(m, item.start, item.end).firstOrNull { it.type == "data" } ?: continue
            val payload = data.start + 8
            val len = data.end - payload
            if (len <= 0) continue
            when (item.type) {
                "trkn" -> if (len >= 4) trkn = Bytes.u16be(m, payload + 2).takeIf { it > 0 }
                "disk" -> if (len >= 4) disk = Bytes.u16be(m, payload + 2).takeIf { it > 0 }
                "covr" -> if (picture == null) {
                    val kind = Bytes.u32be(m, data.start) and 0xFFFFFF
                    picture = Picture(if (kind == 14L) "image/png" else "image/jpeg", m.copyOfRange(payload, data.end))
                }
                else -> text[item.type] = String(m, payload, len, Charsets.UTF_8)
            }
        }
        return tags.copy(
            title = Text.clean(text["©nam"]),
            artist = Text.clean(text["©ART"]),
            albumArtist = Text.clean(text["aART"]),
            album = Text.clean(text["©alb"]),
            track = trkn,
            disc = disk,
            year = Text.year(text["©day"]),
            genre = Text.clean(text["©gen"]),
            loudness = free.filter { it.first.uppercase().startsWith("REPLAYGAIN_") },
            picture = picture,
        )
    }

    private data class Box(val type: String, val start: Int, val end: Int)

    /** Boxes directly inside [from, to); start points at the payload. */
    private fun children(b: ByteArray, from: Int, to: Int): List<Box> {
        val out = ArrayList<Box>()
        var p = from
        while (p + 8 <= to) {
            val size = Bytes.u32be(b, p).toInt()
            if (size < 8 || p + size > to) break
            out += Box(String(b, p + 4, 4, Charsets.ISO_8859_1), p + 8, p + size)
            p += size
        }
        return out
    }

    /** ilst lives in moov/udta/meta (meta is a full box: 4 bytes of version/flags first). */
    private fun findIlst(b: ByteArray, from: Int, to: Int): Box? {
        for (box in children(b, from, to)) {
            when (box.type) {
                "ilst" -> return box
                "udta", "trak", "mdia" -> findIlst(b, box.start, box.end)?.let { return it }
                "meta" -> findIlst(b, box.start + 4, box.end)?.let { return it }
            }
        }
        return null
    }

    private const val MAX_MOOV = 16L * 1024 * 1024
}

/** WAV: duration from fmt and data chunks. Tags in WAV are rare and nonstandard; skipped. */
internal object WavReader {
    suspend fun read(src: ByteSource): AudioTags {
        var p = 12L
        var byteRate = 0L
        while (p + 8 <= src.size) {
            val h = src.read(p, 16)
            if (h.size < 8) break
            val id = Bytes.ascii(h, 0, 4)
            val size = Bytes.u32le(h, 4)
            if (id == "fmt " && h.size >= 16) byteRate = Bytes.u32le(src.read(p + 8, 16), 8)
            if (id == "data") return AudioTags(format = "wav", durationMs = if (byteRate > 0) size * 1000 / byteRate else null)
            p += 8 + size + (size and 1)
        }
        return AudioTags(format = "wav")
    }
}

/** Picks the reader by the first bytes of the file; null for things that aren't audio we know. */
object TagReader {
    suspend fun read(src: ByteSource): AudioTags? {
        val head = src.read(0, 12)
        if (head.size < 4) return null
        val magic = Bytes.ascii(head, 0, 4)
        return when {
            magic == "fLaC" -> FlacReader.read(src, 0)
            magic.startsWith("ID3") -> {
                // FLAC files sometimes carry an ID3 tag in front.
                val after = Id3Reader.tagSize(src)
                if (Bytes.ascii(src.read(after, 4).let { if (it.size < 4) ByteArray(4) else it }, 0, 4) == "fLaC") FlacReader.read(src, after)
                else Id3Reader.read(src)
            }
            magic == "OggS" -> OggReader.read(src)
            head.size >= 8 && Bytes.ascii(head, 4, 4) == "ftyp" -> Mp4Reader.read(src)
            magic == "RIFF" && head.size >= 12 && Bytes.ascii(head, 8, 4) == "WAVE" -> WavReader.read(src)
            (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0 -> Id3Reader.read(src) // MP3 without ID3
            else -> null
        }
    }

    /** Audio by file extension: what the cloud scanner even looks at. */
    val AUDIO_EXTENSIONS = setOf("mp3", "flac", "ogg", "oga", "opus", "m4a", "mp4", "aac", "wav")

    fun isAudioKey(key: String): Boolean = key.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS
}
