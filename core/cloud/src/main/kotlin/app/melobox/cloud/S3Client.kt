package app.melobox.cloud

import java.io.IOException
import java.net.URI
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.w3c.dom.Element

/**
 * Where the user's music lives: a bucket of an S3-compatible storage. [endpoint] is e.g.
 * "https://<account id>.r2.cloudflarestorage.com" or "https://s3.us-west-004.backblazeb2.com";
 * the signing [region] follows from it ([S3Endpoints]).
 */
data class R2Config(
    val endpoint: String,
    val bucket: String,
    val accessKey: String,
    val secretKey: String,
    val region: String = S3Endpoints.region(endpoint),
) {
    override fun toString() = "R2Config(endpoint=$endpoint, bucket=$bucket, accessKey=$accessKey, secretKey=***)"
}

data class S3Object(
    val key: String,
    val size: Long,
    /** Without the surrounding quotes; changes whenever the content changes. */
    val etag: String,
    val lastModifiedMs: Long,
)

data class ListPage(val objects: List<S3Object>, val nextToken: String?)

/** A request the storage rejected, with S3's error code when it sent one ("AccessDenied", "NoSuchBucket"). */
class S3Exception(val status: Int, val code: String?, message: String) : IOException("$status ${code ?: ""} $message".trim()) {
    /** Wrong key or secret, or a key without access to this bucket. */
    val isAuth: Boolean get() = status == 401 || status == 403 || code in setOf("AccessDenied", "InvalidAccessKeyId", "SignatureDoesNotMatch")
    val isNoSuchBucket: Boolean get() = code == "NoSuchBucket"
}

/** The tiny HTTP surface the client needs; a fake in tests, OkHttp in the app. Blocking. */
fun interface HttpTransport {
    fun execute(request: HttpRequest): HttpResponse
}

/** [body] only for a form POST (renewing a sign-in token); everything else is a GET or HEAD. */
data class HttpRequest(val method: String, val url: String, val headers: Map<String, String>, val body: ByteArray? = null) {
    override fun toString() = "HttpRequest($method $url)" // headers may hold a token
}

class HttpResponse(val code: Int, val headers: Map<String, String>, val body: ByteArray)

/**
 * Minimal S3 client for Cloudflare R2: list, ranged reads, HEAD and presigned URLs, path-style.
 * Read-only on purpose: the phone only ever holds a read-only key.
 */
class S3Client(
    private val config: R2Config,
    private val http: HttpTransport = OkHttpTransport(),
    private val now: () -> Instant = Instant::now,
) {
    private val signer = SigV4(config.accessKey, config.secretKey, config.region)
    private val base = config.endpoint.trimEnd('/')
    private val host = URI(base).host

    /** One page of up to [maxKeys] objects under [prefix]. */
    suspend fun list(prefix: String? = null, continuationToken: String? = null, maxKeys: Int = 1000): ListPage {
        val query = buildMap {
            put("list-type", "2")
            put("max-keys", maxKeys.toString())
            prefix?.let { put("prefix", it) }
            continuationToken?.let { put("continuation-token", it) }
        }
        return parseList(call("GET", "/${config.bucket}", query).body)
    }

    /** Every object under [prefix], page by page. */
    suspend fun listAll(prefix: String? = null): List<S3Object> {
        val all = ArrayList<S3Object>()
        var token: String? = null
        do {
            val page = list(prefix, token)
            all += page.objects
            token = page.nextToken
        } while (token != null)
        return all
    }

    /** Bytes [start]..[endInclusive] of an object (fewer if the object is shorter). */
    suspend fun getRange(key: String, start: Long, endInclusive: Long): ByteArray =
        call("GET", objectPath(key), headers = mapOf("range" to "bytes=$start-$endInclusive")).body

    /** The last [bytes] of an object, e.g. an MP4 index stored at the end. */
    suspend fun getTail(key: String, bytes: Long): ByteArray =
        call("GET", objectPath(key), headers = mapOf("range" to "bytes=-$bytes")).body

    /** Metadata of an object, or null when it doesn't exist. */
    suspend fun head(key: String): S3Object? = try {
        val r = call("HEAD", objectPath(key))
        val h = r.headers.mapKeys { it.key.lowercase() }
        S3Object(
            key = key,
            size = h["content-length"]?.toLongOrNull() ?: 0,
            etag = h["etag"].orEmpty().trim('"'),
            lastModifiedMs = h["last-modified"]?.let { runCatching { Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(it)).toEpochMilli() }.getOrNull() } ?: 0,
        )
    } catch (e: S3Exception) {
        if (e.status == 404) null else throw e
    }

    /** A URL a player can stream from for [expiresSeconds], without our keys. */
    fun presignedUrl(key: String, expiresSeconds: Long = 6 * 3600): String {
        val path = objectPath(key)
        return base + SigV4.encodePath(path) + "?" + signer.presign("GET", host, path, amzDate(), expiresSeconds)
    }

    private fun objectPath(key: String) = "/${config.bucket}/$key"

    private fun amzDate(): String = AMZ_DATE.format(now().atOffset(ZoneOffset.UTC))

    /**
     * Signs and sends a request; retries network failures and 5xx twice with a short backoff.
     * 4xx are not retried: they won't get better.
     */
    private suspend fun call(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ): HttpResponse = withContext(Dispatchers.IO) {
        var attempt = 0
        while (true) {
            // Identity encoding: transparent gzip would break ranged reads.
            val wire = headers + mapOf("host" to host, "accept-encoding" to "identity")
            val signed = signer.sign(method, path, query, wire - "accept-encoding", amzDate())
            val qs = SigV4.canonicalQuery(query)
            val url = base + SigV4.encodePath(path) + if (qs.isEmpty()) "" else "?$qs"
            try {
                val r = http.execute(HttpRequest(method, url, wire - "host" + signed))
                if (r.code in 200..299) return@withContext r
                val err = S3Exception(r.code, errorCode(r.body), errorMessage(r.body))
                if (r.code < 500 || attempt >= MAX_RETRIES) throw err
            } catch (e: CancellationException) {
                throw e
            } catch (e: S3Exception) {
                if (e.status < 500 || attempt >= MAX_RETRIES) throw e
            } catch (e: IOException) {
                if (attempt >= MAX_RETRIES) throw e
            }
            delay(500L shl attempt)
            attempt++
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    companion object {
        private const val MAX_RETRIES = 2
        private val AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")

        internal fun parseList(xml: ByteArray): ListPage {
            val root = parse(xml)
            val objects = root.children("Contents").map { c ->
                S3Object(
                    key = c.text("Key"),
                    size = c.text("Size").toLongOrNull() ?: 0,
                    etag = c.text("ETag").trim('"'),
                    lastModifiedMs = runCatching { Instant.parse(c.text("LastModified")).toEpochMilli() }.getOrDefault(0),
                )
            }
            val truncated = root.text("IsTruncated") == "true"
            return ListPage(objects, root.text("NextContinuationToken").ifEmpty { null }.takeIf { truncated })
        }

        private fun errorCode(body: ByteArray): String? = runCatching { parse(body).text("Code").ifEmpty { null } }.getOrNull()
        private fun errorMessage(body: ByteArray): String = runCatching { parse(body).text("Message") }.getOrDefault("")

        private fun parse(xml: ByteArray): Element =
            DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
                .newDocumentBuilder().parse(xml.inputStream()).documentElement

        private fun Element.children(tag: String): List<Element> =
            (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }.filter { it.tagName == tag }

        private fun Element.text(tag: String): String = children(tag).firstOrNull()?.textContent?.trim().orEmpty()
    }
}
