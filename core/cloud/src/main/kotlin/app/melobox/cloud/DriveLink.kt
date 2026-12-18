package app.melobox.cloud

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * A connection to a personal drive, made by the desktop program and passed in its QR code.
 * Read-only where the drive allows it (Yandex Disk, OneDrive); Google Drive's `drive.file` has
 * no read-only form, so the phone simply has no code that writes or deletes.
 *
 * Formats (values percent-encoded like [R2Invite]; `a` is the account shown on the phone, `n` an
 * optional label; unknown parameters are ignored):
 * - `melobox:yadisk?v=1&t=<OAuth token>&x=<expires, Unix seconds>&a=<login>&n=<name>`
 * - `melobox:gdrive?v=1&r=<refresh token>&c=<client ID>&s=<client secret>&a=<e-mail>&n=<name>`
 * - `melobox:onedrive?v=1&r=<refresh token>&c=<client ID>&a=<account>&n=<name>`
 *
 * testdata/drive-invites.json holds strings both sides must produce and read.
 */
sealed interface DriveLink {
    val account: String
    val name: String?

    fun encode(): String

    /** Yandex Disk, scope `cloud_api:disk.read`. The token lives about a year; then a new QR. */
    data class YandexDisk(val token: String, val expiresEpochSec: Long, override val account: String, override val name: String? = null) : DriveLink {
        override fun encode() = build("yadisk", "t" to token, "x" to expiresEpochSec.toString(), "a" to account, "n" to name)
        override fun toString() = "YandexDisk(account=$account, expires=$expiresEpochSec, name=$name)"
    }

    /** Google Drive, scope `drive.file`: the "Melobox" folder the desktop program made. */
    data class GoogleDrive(
        val refreshToken: String,
        val clientId: String,
        val clientSecret: String,
        override val account: String,
        override val name: String? = null,
    ) : DriveLink {
        override fun encode() = build("gdrive", "r" to refreshToken, "c" to clientId, "s" to clientSecret, "a" to account, "n" to name)
        override fun toString() = "GoogleDrive(account=$account, name=$name)"
    }

    /** OneDrive, scope `Files.Read`. Microsoft hands out a new refresh token on every renewal. */
    data class OneDrive(val refreshToken: String, val clientId: String, override val account: String, override val name: String? = null) : DriveLink {
        override fun encode() = build("onedrive", "r" to refreshToken, "c" to clientId, "a" to account, "n" to name)
        override fun toString() = "OneDrive(account=$account, name=$name)"
    }

    companion object {
        const val VERSION = 1
        private val PREFIXES = listOf("yadisk", "gdrive", "onedrive").map { "melobox:$it?" }

        fun looksLikeLink(text: String) = PREFIXES.any { text.trim().startsWith(it, ignoreCase = true) }

        /** Null when [text] is not a drive link, is from a newer version or misses a field. */
        fun decode(text: String): DriveLink? {
            val t = text.trim()
            val q = t.indexOf('?')
            if (!looksLikeLink(t) || q < 0) return null
            val kind = t.substring("melobox:".length, q).lowercase()
            val p = t.substring(q + 1).split('&').mapNotNull { pair ->
                val eq = pair.indexOf('=')
                if (eq <= 0) null else pair.substring(0, eq) to runCatching { dec(pair.substring(eq + 1)) }.getOrNull()?.trim()
            }.toMap()
            if (p["v"]?.toIntOrNull() != VERSION) return null
            fun need(k: String) = p[k]?.takeIf { it.isNotEmpty() }
            val account = need("a") ?: return null
            val name = need("n")
            return when (kind) {
                "yadisk" -> YandexDisk(need("t") ?: return null, need("x")?.toLongOrNull() ?: 0, account, name)
                "gdrive" -> GoogleDrive(need("r") ?: return null, need("c") ?: return null, need("s") ?: return null, account, name)
                "onedrive" -> OneDrive(need("r") ?: return null, need("c") ?: return null, account, name)
                else -> null
            }
        }

        private fun build(kind: String, vararg fields: Pair<String, String?>) = buildString {
            append("melobox:").append(kind).append("?v=").append(VERSION)
            for ((k, v) in fields) if (v != null) append('&').append(k).append('=').append(enc(v))
        }

        private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
        private fun dec(s: String) = URLDecoder.decode(s, Charsets.UTF_8)
    }
}
