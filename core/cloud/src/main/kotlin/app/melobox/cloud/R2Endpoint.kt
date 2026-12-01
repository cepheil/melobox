package app.melobox.cloud

import java.net.URI

/** What the user typed or pasted into the "address" field, understood. */
data class ParsedEndpoint(
    /** "https://<account>.r2.cloudflarestorage.com", without a trailing slash. */
    val endpoint: String,
    /** Bucket name when the pasted URL ended with one (Cloudflare shows the S3 URL that way). */
    val bucket: String?,
)

object R2Endpoint {

    private val accountId = Regex("^[0-9a-fA-F]{32}$")

    /**
     * Accepts a bare account ID, the account S3 URL, or the bucket S3 URL as Cloudflare shows it
     * ("https://<id>.r2.cloudflarestorage.com/<bucket>"). Any other https S3-compatible endpoint
     * is accepted as is. Returns null for input that can't be an endpoint.
     */
    fun parse(input: String): ParsedEndpoint? {
        val text = input.trim()
        if (text.isEmpty()) return null
        if (accountId.matches(text)) return ParsedEndpoint("https://${text.lowercase()}.r2.cloudflarestorage.com", null)
        val withScheme = if (text.contains("://")) text else "https://$text"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https" || uri.host.isNullOrBlank()) return null
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val bucket = uri.path.orEmpty().trim('/').substringBefore('/').ifEmpty { null }
        return ParsedEndpoint("https://${uri.host.lowercase()}$port", bucket)
    }
}
