package app.melobox.cloud

import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/** One storage of a collection: a bucket or a drive, under the code the desktop program gave it. */
sealed interface StorageLink {
    val id: String

    /** The single-storage string (an [R2Invite] or a [DriveLink]) without the code. */
    fun text(): String

    /** The same bucket or the same drive account, whatever its code and keys. */
    fun place(): String

    data class S3(override val id: String, val config: R2Config) : StorageLink {
        override fun text() = R2Invite(config).encode()
        override fun place() = "s3:" + config.endpoint.trimEnd('/').lowercase() + "/" + config.bucket
        override fun toString() = "S3($id, ${config.bucket})"
    }

    data class Drive(override val id: String, val link: DriveLink) : StorageLink {
        override fun text() = link.encode()
        override fun place() = kind(link) + ":" + link.account.lowercase()
        override fun toString() = "Drive($id, $link)"
    }

    companion object {
        fun kind(link: DriveLink) = when (link) {
            is DriveLink.YandexDisk -> "yadisk"
            is DriveLink.GoogleDrive -> "gdrive"
            is DriveLink.OneDrive -> "onedrive"
        }
    }
}

/**
 * What the phone's QR connects: one owner's collection of storages, read-only.
 *
 * Format (desktop/internal/invite/collection.go makes it): a header line, then a line per storage,
 * each an ordinary single-storage string with `&i=<storage code>` added; lines end with `\n`.
 * ```
 * melobox:collection?v=1&c=<collection code>&m=<main storage code>&n=<collection name>
 * melobox:r2?v=1&e=…&b=…&k=…&s=…&i=<storage code>
 * melobox:yadisk?v=1&t=…&x=…&a=…&i=<storage code>
 * ```
 * A second QR with the same collection code (OneDrive's: its token doesn't fit with the rest)
 * joins the collection. A single-storage QR (older desktop program, the connect page) is read as
 * a collection of its own, with a code made from the bucket or the account, so scanning it again
 * finds the same collection. testdata/collection-invites.json holds strings both sides must produce.
 */
data class CollectionInvite(
    val id: String,
    val name: String? = null,
    /** The storage that keeps `Melobox/collection.json` (the playlists); null: try every one. */
    val main: String? = null,
    val storages: List<StorageLink>,
) {
    fun encode(): String = buildString {
        append(PREFIX).append("v=").append(VERSION).append("&c=").append(enc(id))
        main?.let { append("&m=").append(enc(it)) }
        name?.let { append("&n=").append(enc(it)) }
        for (s in storages) append('\n').append(s.text()).append("&i=").append(enc(s.id))
    }

    override fun toString() = "CollectionInvite($id, $name, main=$main, $storages)"

    companion object {
        const val PREFIX = "melobox:collection?"
        const val VERSION = 1

        fun looksLikeInvite(text: String): Boolean {
            val t = text.trim()
            return t.startsWith(PREFIX, ignoreCase = true) || R2Invite.looksLikeInvite(t) || DriveLink.looksLikeLink(t)
        }

        /** Null when [text] isn't a Melobox QR, is from a newer version or misses a field. */
        fun decode(text: String): CollectionInvite? {
            val lines = text.trim().replace("\r\n", "\n").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            val head = lines.firstOrNull() ?: return null
            if (!head.startsWith(PREFIX, ignoreCase = true)) return single(head)
            val p = params(head.substring(PREFIX.length))
            if (p["v"]?.toIntOrNull() != VERSION) return null
            val id = p["c"]?.takeIf { it.isNotEmpty() } ?: return null
            val storages = lines.drop(1).map { line ->
                val i = line.lastIndexOf("&i=")
                if (i < 0) return null
                val code = runCatching { dec(line.substring(i + 3)) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                storage(code, line.substring(0, i)) ?: return null
            }
            if (storages.isEmpty() || storages.distinctBy { it.id }.size != storages.size) return null
            return CollectionInvite(id, p["n"]?.takeIf { it.isNotEmpty() }, p["m"]?.takeIf { it.isNotEmpty() }, storages)
        }

        /** An old single-storage QR as a collection of one. */
        private fun single(text: String): CollectionInvite? {
            val s = storage("", text) ?: return null
            val code = codeOf(s.place())
            val name = R2Invite.decode(text)?.name ?: DriveLink.decode(text)?.name
            val stripped = when (s) { // the name belongs to the collection
                is StorageLink.S3 -> s.copy(id = code)
                is StorageLink.Drive -> s.copy(id = code, link = withoutName(s.link))
            }
            return CollectionInvite(code, name, code, listOf(stripped))
        }

        private fun storage(id: String, text: String): StorageLink? {
            R2Invite.decode(text)?.let { return StorageLink.S3(id, it.config) }
            return DriveLink.decode(text)?.let { StorageLink.Drive(id, withoutName(it)) }
        }

        private fun withoutName(l: DriveLink): DriveLink = when (l) {
            is DriveLink.YandexDisk -> l.copy(name = null)
            is DriveLink.GoogleDrive -> l.copy(name = null)
            is DriveLink.OneDrive -> l.copy(name = null)
        }

        /** 8 characters of [a-z0-9], the same for the same bucket or account. */
        fun codeOf(place: String): String {
            val h = MessageDigest.getInstance("SHA-256").digest(place.toByteArray(Charsets.UTF_8))
            val abc = "abcdefghijklmnopqrstuvwxyz0123456789"
            return (0 until 8).map { abc[(h[it].toInt() and 0xff) % abc.length] }.joinToString("")
        }

        private fun params(q: String) = q.split('&').mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) null else pair.substring(0, eq) to (runCatching { dec(pair.substring(eq + 1)) }.getOrNull()?.trim() ?: "")
        }.toMap()

        private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
        private fun dec(s: String) = URLDecoder.decode(s, Charsets.UTF_8)
    }
}
