package app.melobox.cloud.tags

/** ID3v2.2/2.3/2.4 tags at the start of a file, plus MPEG audio duration for MP3. */
internal object Id3Reader {

    /** Size of the ID3v2 tag at [offset] including header (and footer), or 0 if there is none. */
    suspend fun tagSize(src: ByteSource, offset: Long = 0): Long {
        val h = src.read(offset, 10)
        if (h.size < 10 || Bytes.ascii(h, 0, 3) != "ID3") return 0
        val footer = if (h[3].toInt() == 4 && (h[5].toInt() and 0x10) != 0) 10 else 0
        return 10L + Bytes.syncsafe(h, 6) + footer
    }

    suspend fun read(src: ByteSource): AudioTags {
        val size = tagSize(src)
        var tags = AudioTags(format = "mp3")
        if (size > 0) tags = parseTag(src.read(0, size.coerceAtMost(MAX_TAG).toInt()), tags)
        val duration = MpegDuration.estimate(src, audioStart = size)
        return tags.copy(durationMs = duration)
    }

    fun parseTag(tag: ByteArray, base: AudioTags): AudioTags {
        if (tag.size < 10) return base
        val major = tag[3].toInt()
        val flags = tag[5].toInt() and 0xFF
        var body = tag.copyOfRange(10, tag.size)
        // ID3v2.3 whole-tag unsynchronisation: every 0xFF 0x00 was 0xFF.
        if (major <= 3 && (flags and 0x80) != 0) body = deunsync(body)
        var p = 0
        if ((flags and 0x40) != 0 && major >= 3) {
            val ext = if (major == 4) Bytes.syncsafe(body, 0) else (Bytes.u32be(body, 0).toInt() + 4)
            p += ext
        }
        val idLen = if (major == 2) 3 else 4
        val headerLen = if (major == 2) 6 else 10
        val frames = HashMap<String, String>()
        val txxx = ArrayList<Pair<String, String>>()
        var picture: Picture? = null
        while (p + headerLen <= body.size) {
            val id = Bytes.ascii(body, p, idLen)
            if (id[0] == '\u0000' || !id.all { it.isLetterOrDigit() }) break
            val size = when (major) {
                2 -> Bytes.u24be(body, p + 3)
                4 -> Bytes.syncsafe(body, p + 4)
                else -> Bytes.u32be(body, p + 4).toInt()
            }
            val fflags = if (major >= 3) Bytes.u16be(body, p + 8) else 0
            val start = p + headerLen
            if (size <= 0 || start + size > body.size) break
            var data = body.copyOfRange(start, start + size)
            if (major == 4) {
                if ((fflags and 0x0001) != 0 && data.size >= 4) data = data.copyOfRange(4, data.size) // data length indicator
                if ((fflags and 0x0002) != 0) data = deunsync(data)
            }
            when {
                id == "TXXX" || id == "TXX" -> decodeUserText(data)?.let { txxx += it }
                id == "APIC" || id == "PIC" -> if (picture == null) picture = decodePicture(data, isV22 = id == "PIC")
                id.startsWith("T") -> decodeText(data)?.let { frames.putIfAbsent(id, it) }
            }
            p = start + size
        }
        fun f(vararg ids: String) = ids.firstNotNullOfOrNull { frames[it] }
        return base.copy(
            title = Text.clean(f("TIT2", "TT2")),
            artist = Text.clean(f("TPE1", "TP1")),
            albumArtist = Text.clean(f("TPE2", "TP2")),
            album = Text.clean(f("TALB", "TAL")),
            track = Text.leadingInt(f("TRCK", "TRK")),
            disc = Text.leadingInt(f("TPOS", "TPA")),
            year = Text.year(f("TDRC", "TYER", "TYE", "TDOR", "TORY")),
            genre = genre(f("TCON", "TCO")),
            loudness = txxx.filter { it.first.uppercase().startsWith("REPLAYGAIN_") || it.first.uppercase().startsWith("R128_") },
            picture = picture,
        )
    }

    /** "(17)Rock" → "Rock"; a bare "(17)" or "17" (ID3v1 index) is dropped rather than shown as a number. */
    private fun genre(s: String?): String? {
        val t = Text.clean(s) ?: return null
        val stripped = t.replace(Regex("""^\(\d+\)"""), "").trim()
        return stripped.takeIf { it.isNotEmpty() && !it.all(Char::isDigit) }
    }

    private fun deunsync(b: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            out.write(b[i].toInt())
            if ((b[i].toInt() and 0xFF) == 0xFF && i + 1 < b.size && b[i + 1].toInt() == 0) i++
            i++
        }
        return out.toByteArray()
    }

    /** Text frame: encoding byte + text; ID3v2.4 may list several values separated by NUL. */
    private fun decodeText(d: ByteArray): String? {
        if (d.isEmpty()) return null
        return decodeString(d[0].toInt(), d, 1, d.size).first.split('\u0000').firstOrNull()
    }

    private fun decodeUserText(d: ByteArray): Pair<String, String>? {
        if (d.isEmpty()) return null
        val enc = d[0].toInt()
        val (desc, next) = decodeString(enc, d, 1, d.size, terminated = true)
        val (value, _) = decodeString(enc, d, next, d.size)
        return desc to value.trimEnd('\u0000')
    }

    private fun decodePicture(d: ByteArray, isV22: Boolean): Picture? {
        if (d.size < 4) return null
        val enc = d[0].toInt()
        var p = 1
        val mime: String
        if (isV22) {
            mime = when (Bytes.ascii(d, 1, 3).uppercase()) { "PNG" -> "image/png"; else -> "image/jpeg" }
            p = 4
        } else {
            val end = (p until d.size).firstOrNull { d[it].toInt() == 0 } ?: return null
            mime = Bytes.ascii(d, p, end - p).ifEmpty { "image/jpeg" }.let { if (!it.contains('/')) "image/" + it.lowercase() else it }
            p = end + 1
        }
        p += 1 // picture type
        val (_, afterDesc) = decodeString(enc, d, p, d.size, terminated = true)
        if (afterDesc >= d.size) return null
        return Picture(mime, d.copyOfRange(afterDesc, d.size))
    }

    /**
     * Decodes text in ID3 encoding [enc] from [start]; when [terminated], stops at the NUL
     * terminator. Returns the text and the index right after it.
     */
    private fun decodeString(enc: Int, d: ByteArray, start: Int, end: Int, terminated: Boolean = false): Pair<String, Int> {
        val wide = enc == 1 || enc == 2
        var stop = end
        var next = end
        if (terminated) {
            var i = start
            while (i < end) {
                if (wide) {
                    if (i + 1 < end && d[i].toInt() == 0 && d[i + 1].toInt() == 0) { stop = i; next = i + 2; break }
                    i += 2
                } else {
                    if (d[i].toInt() == 0) { stop = i; next = i + 1; break }
                    i++
                }
            }
        }
        val bytes = d.copyOfRange(start, stop.coerceAtLeast(start))
        val text = when (enc) {
            1 -> String(bytes, Charsets.UTF_16) // BOM decides the byte order
            2 -> String(bytes, Charsets.UTF_16BE)
            3 -> String(bytes, Charsets.UTF_8)
            else -> Text.latin1OrCp1251(bytes)
        }
        return text to next
    }

    private const val MAX_TAG = 8L * 1024 * 1024
}

/** MP3 duration from the first MPEG frame: Xing/Info or VBRI frame count, else constant bitrate. */
internal object MpegDuration {
    private val bitratesV1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val bitratesV2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

    suspend fun estimate(src: ByteSource, audioStart: Long): Long? {
        val buf = src.read(audioStart, 16 * 1024)
        var i = 0
        while (i + 4 <= buf.size) {
            if ((buf[i].toInt() and 0xFF) == 0xFF && (buf[i + 1].toInt() and 0xE0) == 0xE0) {
                parseFrame(buf, i, src.size - audioStart - i)?.let { return it }
            }
            i++
        }
        return null
    }

    private fun parseFrame(b: ByteArray, i: Int, audioBytes: Long): Long? {
        val h1 = b[i + 1].toInt() and 0xFF
        val h2 = b[i + 2].toInt() and 0xFF
        val h3 = b[i + 3].toInt() and 0xFF
        val version = (h1 shr 3) and 3 // 3 = MPEG1, 2 = MPEG2, 0 = MPEG2.5
        val layer = (h1 shr 1) and 3 // 1 = Layer III
        if (version == 1 || layer != 1) return null
        val bitrateIdx = (h2 shr 4) and 0xF
        val rateIdx = (h2 shr 2) and 3
        if (bitrateIdx == 0 || bitrateIdx == 15 || rateIdx == 3) return null
        val mpeg1 = version == 3
        val sampleRate = when (version) {
            3 -> intArrayOf(44100, 48000, 32000)
            2 -> intArrayOf(22050, 24000, 16000)
            else -> intArrayOf(11025, 12000, 8000)
        }[rateIdx]
        val samplesPerFrame = if (mpeg1) 1152 else 576
        val mono = ((h3 shr 6) and 3) == 3
        val sideInfo = if (mpeg1) (if (mono) 17 else 32) else (if (mono) 9 else 17)
        val xing = i + 4 + sideInfo
        if (xing + 12 <= b.size) {
            val tag = Bytes.ascii(b, xing, 4)
            if (tag == "Xing" || tag == "Info") {
                val flags = Bytes.u32be(b, xing + 4)
                if ((flags and 1L) != 0L) {
                    val frames = Bytes.u32be(b, xing + 8)
                    if (frames > 0) return frames * samplesPerFrame * 1000 / sampleRate
                }
            }
        }
        val vbri = i + 4 + 32
        if (vbri + 18 <= b.size && Bytes.ascii(b, vbri, 4) == "VBRI") {
            val frames = Bytes.u32be(b, vbri + 14)
            if (frames > 0) return frames * samplesPerFrame * 1000 / sampleRate
        }
        val kbps = (if (mpeg1) bitratesV1 else bitratesV2)[bitrateIdx]
        return if (audioBytes > 0) audioBytes * 8 / kbps else null
    }
}
