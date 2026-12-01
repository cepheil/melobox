package app.melobox.cloud

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * A whole R2 connection in one string: what the connect helper page (and later the home program)
 * puts into a QR code, so the user scans instead of typing four fields.
 *
 * Format: `melobox:r2?v=1&e=<endpoint or account ID>&b=<bucket>&k=<access key ID>&s=<secret>&n=<name>`,
 * values percent-encoded (JS `encodeURIComponent`). `n` is optional: a label for the collection,
 * e.g. whose music it is. Unknown parameters are ignored, so later versions can add fields.
 */
data class R2Invite(val config: R2Config, val name: String? = null) {

    fun encode(): String = buildString {
        append(PREFIX).append("v=").append(VERSION)
        append("&e=").append(enc(config.endpoint))
        append("&b=").append(enc(config.bucket))
        append("&k=").append(enc(config.accessKey))
        append("&s=").append(enc(config.secretKey))
        name?.let { append("&n=").append(enc(it)) }
    }

    override fun toString() = "R2Invite(config=$config, name=$name)"

    companion object {
        const val PREFIX = "melobox:r2?"
        const val VERSION = 1

        fun looksLikeInvite(text: String) = text.trim().startsWith(PREFIX, ignoreCase = true)

        /** Null when [text] is not an invite, is from a newer incompatible version or misses a field. */
        fun decode(text: String): R2Invite? {
            val t = text.trim()
            if (!looksLikeInvite(t)) return null
            val params = t.substring(PREFIX.length).split('&').mapNotNull { pair ->
                val eq = pair.indexOf('=')
                if (eq <= 0) null else pair.substring(0, eq) to runCatching { dec(pair.substring(eq + 1)) }.getOrNull()
            }.toMap()
            if (params["v"]?.toIntOrNull() != VERSION) return null
            val endpoint = params["e"]?.let(R2Endpoint::parse) ?: return null
            val bucket = params["b"]?.trim()?.takeIf { it.isNotEmpty() } ?: endpoint.bucket ?: return null
            val key = params["k"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val secret = params["s"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val name = params["n"]?.trim()?.takeIf { it.isNotEmpty() }
            return R2Invite(R2Config(endpoint.endpoint, bucket, key, secret), name)
        }

        // URLEncoder writes spaces as '+'; %20 is what encodeURIComponent produces and both decode alike.
        private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
        private fun dec(s: String) = URLDecoder.decode(s, Charsets.UTF_8)
    }
}

/** What a value copied from the Cloudflare dashboard is, judged by its shape. */
sealed interface PastedValue {
    data class Invite(val invite: R2Invite) : PastedValue
    data class Address(val parsed: ParsedEndpoint) : PastedValue
    /** 32 hex chars: an Access Key ID, or an account ID (they look the same). */
    data class Hex32(val value: String) : PastedValue
    /** 64 hex chars: a Secret Access Key. */
    data class Secret(val value: String) : PastedValue
    data class Bucket(val value: String) : PastedValue
    /** The "Token value" from the same Cloudflare screen: Melobox does not need it. */
    data object ApiToken : PastedValue
    data object Unknown : PastedValue

    companion object {
        private val hex32 = Regex("^[0-9a-fA-F]{32}$")
        private val hex64 = Regex("^[0-9a-fA-F]{64}$")
        // R2 bucket naming rules: lowercase letters, digits, hyphens; 3-63 chars; no hyphen at the ends.
        private val bucket = Regex("^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$")
        // Cloudflare API tokens: 40 chars of base64url.
        private val apiToken = Regex("^[A-Za-z0-9_-]{40}$")

        fun classify(text: String): PastedValue {
            val t = text.trim()
            return when {
                t.isEmpty() -> Unknown
                R2Invite.looksLikeInvite(t) -> R2Invite.decode(t)?.let(::Invite) ?: Unknown
                hex64.matches(t) -> Secret(t)
                hex32.matches(t) -> Hex32(t)
                t.contains("://") || t.contains(".r2.cloudflarestorage.com", ignoreCase = true) ->
                    R2Endpoint.parse(t)?.let(::Address) ?: Unknown
                bucket.matches(t) -> Bucket(t)
                apiToken.matches(t) -> ApiToken
                else -> Unknown
            }
        }
    }
}
