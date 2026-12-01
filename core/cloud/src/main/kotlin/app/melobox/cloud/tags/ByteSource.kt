package app.melobox.cloud.tags

/**
 * Random access to a file that may be remote. Parsers ask only for the bytes they need, so a
 * cloud file is never downloaded whole to read its tags.
 */
interface ByteSource {
    val size: Long

    /** Up to [length] bytes from [offset]; fewer only at the end of the file. */
    suspend fun read(offset: Long, length: Int): ByteArray
}

class ArraySource(private val bytes: ByteArray) : ByteSource {
    override val size: Long get() = bytes.size.toLong()
    override suspend fun read(offset: Long, length: Int): ByteArray {
        if (offset >= bytes.size) return ByteArray(0)
        val end = minOf(bytes.size.toLong(), offset + length).toInt()
        return bytes.copyOfRange(offset.toInt(), end)
    }
}

/**
 * Reads a remote file in blocks and keeps them, so the many small reads of a parser turn into
 * a few ranged requests. The first request fetches [prefetch] bytes at once: for most files
 * that already holds all the tags.
 */
class CachingSource(
    override val size: Long,
    private val prefetch: Int = 256 * 1024,
    private val block: Int = 64 * 1024,
    /** Fetches bytes start..endInclusive. */
    private val fetch: suspend (start: Long, endInclusive: Long) -> ByteArray,
) : ByteSource {
    private val blocks = HashMap<Long, ByteArray>()
    var requests = 0
        private set

    override suspend fun read(offset: Long, length: Int): ByteArray {
        if (offset >= size || length <= 0) return ByteArray(0)
        val end = minOf(size, offset + length) // exclusive
        val first = offset / block
        val last = (end - 1) / block
        // Fetch missing blocks in contiguous runs; the very first fetch covers the prefetch window.
        var b = first
        while (b <= last) {
            if (blocks.containsKey(b)) { b++; continue }
            var runEnd = b
            val wanted = if (requests == 0 && b == 0L) maxOf(last, (prefetch - 1L) / block) else last
            while (runEnd + 1 <= wanted && !blocks.containsKey(runEnd + 1)) runEnd++
            val start = b * block
            val stop = minOf(size, (runEnd + 1) * block) - 1
            val data = fetch(start, stop)
            requests++
            var i = b
            var pos = 0
            while (i <= runEnd && pos < data.size) {
                val n = minOf(block, data.size - pos)
                blocks[i] = data.copyOfRange(pos, pos + n)
                pos += n
                i++
            }
            b = runEnd + 1
        }
        val out = ByteArray((end - offset).toInt())
        var written = 0
        var pos = offset
        while (pos < end) {
            val bi = pos / block
            val chunk = blocks[bi] ?: break
            val inBlock = (pos - bi * block).toInt()
            val n = minOf(chunk.size - inBlock, (end - pos).toInt())
            if (n <= 0) break
            System.arraycopy(chunk, inBlock, out, written, n)
            written += n
            pos += n
        }
        return if (written == out.size) out else out.copyOf(written)
    }
}
