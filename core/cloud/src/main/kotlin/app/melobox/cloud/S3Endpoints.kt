package app.melobox.cloud

import java.net.URI

/**
 * S3-compatible storages Melobox knows by their endpoint: the name to show and the region the
 * signature needs (R2 signs for "auto", B2 for the region in its host, Yandex for "ru-central1").
 * Must match desktop/internal/s3 endpoints.go: both are checked against testdata/s3-endpoints.json.
 */
object S3Endpoints {

    private class Known(pattern: String, val provider: String, val region: String?) {
        val host = Regex(pattern)
    }

    // region == null: the first group of the host.
    private val known = listOf(
        Known("""\.r2\.cloudflarestorage\.com$""", "Cloudflare R2", "auto"),
        Known("""^s3\.([a-z0-9-]+)\.backblazeb2\.com$""", "Backblaze B2", null),
        Known("""^storage\.yandexcloud\.net$""", "Yandex Object Storage", "ru-central1"),
        Known("""^s3\.wasabisys\.com$""", "Wasabi", "us-east-1"),
        Known("""^s3\.([a-z0-9-]+)\.wasabisys\.com$""", "Wasabi", null),
        Known("""^([a-z0-9-]+)\.your-objectstorage\.com$""", "Hetzner Object Storage", null),
        Known("""^s3\.([a-z0-9-]+)\.storage\.selcloud\.ru$""", "Selectel", null),
        Known("""^s3\.amazonaws\.com$""", "Amazon S3", "us-east-1"),
        Known("""^s3[.-]([a-z0-9-]+)\.amazonaws\.com$""", "Amazon S3", null),
    )

    private const val DEFAULT_REGION = "us-east-1"

    private fun hostOf(endpoint: String): String =
        runCatching { URI(endpoint.trim()).host }.getOrNull().orEmpty().lowercase()

    /** The storage's name, null when unknown. */
    fun provider(endpoint: String): String? {
        val h = hostOf(endpoint)
        return known.firstOrNull { it.host.containsMatchIn(h) }?.provider
    }

    /** The region requests to [endpoint] are signed for. */
    fun region(endpoint: String): String {
        val h = hostOf(endpoint)
        for (k in known) {
            val m = k.host.find(h) ?: continue
            return k.region ?: m.groupValues[1]
        }
        return DEFAULT_REGION
    }

    fun isR2(endpoint: String) = region(endpoint) == "auto"
}
