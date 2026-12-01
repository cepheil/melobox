package app.melobox.cloud.tags

import java.nio.charset.Charset

data class Picture(val mime: String, val data: ByteArray) {
    override fun equals(other: Any?) = other is Picture && mime == other.mime && data.contentEquals(other.data)
    override fun hashCode() = 31 * mime.hashCode() + data.contentHashCode()
}

/** What we learn about an audio file from its tags and headers. Everything may be missing. */
data class AudioTags(
    val format: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val track: Int? = null,
    val disc: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val durationMs: Long? = null,
    /** Raw loudness tags (REPLAYGAIN_*, R128_*), parsed by the player. */
    val loudness: List<Pair<String, String>> = emptyList(),
    val picture: Picture? = null,
)

internal object Bytes {
    fun u16be(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
    fun u24be(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 16) or u16be(b, i + 1)
    fun u32be(b: ByteArray, i: Int): Long = ((b[i].toLong() and 0xFF) shl 24) or u24be(b, i + 1).toLong()
    fun u64be(b: ByteArray, i: Int): Long = (u32be(b, i) shl 32) or u32be(b, i + 4)
    fun u16le(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
    fun u32le(b: ByteArray, i: Int): Long = (u16le(b, i).toLong()) or (u16le(b, i + 2).toLong() shl 16)
    fun u64le(b: ByteArray, i: Int): Long = u32le(b, i) or (u32le(b, i + 4) shl 32)
    fun ascii(b: ByteArray, i: Int, n: Int) = String(b, i, n, Charsets.ISO_8859_1)
    /** ID3 "syncsafe" integer: 7 bits per byte. */
    fun syncsafe(b: ByteArray, i: Int) =
        ((b[i].toInt() and 0x7F) shl 21) or ((b[i + 1].toInt() and 0x7F) shl 14) or ((b[i + 2].toInt() and 0x7F) shl 7) or (b[i + 3].toInt() and 0x7F)
}

internal object Text {
    private val cp1251: Charset = Charset.forName("windows-1251")

    /**
     * Single-byte text that claims to be Latin-1. Old Russian taggers wrote Windows-1251 there,
     * which shows up as "Ãðóïïà". If most high bytes fall in the 1251 Cyrillic letter range,
     * decode as 1251.
     */
    fun latin1OrCp1251(b: ByteArray): String {
        val high = b.count { (it.toInt() and 0xFF) >= 0x80 }
        if (high == 0) return String(b, Charsets.ISO_8859_1)
        val cyrillic = b.count { (it.toInt() and 0xFF) in 0xC0..0xFF || (it.toInt() and 0xFF) == 0xA8 || (it.toInt() and 0xFF) == 0xB8 }
        return if (cyrillic * 10 >= high * 8) String(b, cp1251) else String(b, Charsets.ISO_8859_1)
    }

    fun clean(s: String?): String? = s?.replace('\u0000', ' ')?.trim()?.ifEmpty { null }

    /** "3/12" → 3. */
    fun leadingInt(s: String?): Int? = s?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull()?.takeIf { it > 0 }

    /** "2001-05-14", "2001" → 2001. */
    fun year(s: String?): Int? = s?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1000..2999 }
}

/** Vorbis comments (FLAC, Ogg Vorbis, Opus) → tags. Keys are case-insensitive. */
internal fun vorbisCommentsToTags(comments: List<Pair<String, String>>, base: AudioTags): AudioTags {
    fun get(vararg keys: String) = keys.firstNotNullOfOrNull { k -> comments.firstOrNull { it.first.equals(k, true) }?.second }
    val loudness = comments.filter { it.first.uppercase().startsWith("REPLAYGAIN_") || it.first.uppercase().startsWith("R128_") }
    val picture = get("METADATA_BLOCK_PICTURE")?.let { b64 ->
        runCatching { FlacReader.parsePictureBlock(java.util.Base64.getDecoder().decode(b64.trim())) }.getOrNull()
    }
    return base.copy(
        title = Text.clean(get("TITLE")),
        artist = Text.clean(get("ARTIST")),
        albumArtist = Text.clean(get("ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST")),
        album = Text.clean(get("ALBUM")),
        track = Text.leadingInt(get("TRACKNUMBER", "TRACK")),
        disc = Text.leadingInt(get("DISCNUMBER", "DISC")),
        year = Text.year(get("DATE", "YEAR", "ORIGINALDATE")),
        genre = Text.clean(get("GENRE")),
        loudness = loudness,
        picture = picture ?: base.picture,
    )
}

/** Reads Vorbis comment lists: [vendor len][vendor][count][len][KEY=value]..., little-endian. */
internal fun parseVorbisCommentList(b: ByteArray, start: Int): List<Pair<String, String>> {
    var p = start
    if (p + 4 > b.size) return emptyList()
    val vendorLen = Bytes.u32le(b, p).toInt()
    p += 4 + vendorLen
    if (p + 4 > b.size || vendorLen < 0) return emptyList()
    val count = Bytes.u32le(b, p).toInt()
    p += 4
    val out = ArrayList<Pair<String, String>>()
    repeat(count.coerceAtMost(10_000)) {
        if (p + 4 > b.size) return out
        val len = Bytes.u32le(b, p).toInt()
        p += 4
        if (len < 0 || p + len > b.size) return out
        val s = String(b, p, len, Charsets.UTF_8)
        p += len
        val eq = s.indexOf('=')
        if (eq > 0) out += s.substring(0, eq) to s.substring(eq + 1)
    }
    return out
}
