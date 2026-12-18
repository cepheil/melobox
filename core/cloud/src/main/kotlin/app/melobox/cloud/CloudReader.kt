package app.melobox.cloud

import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the player opens a cloud track: a URL and, for Google Drive, the token header. */
data class StreamTarget(val url: String, val headers: Map<String, String> = emptyMap()) {
    override fun toString() = "StreamTarget($url)"
}

/**
 * What the phone does with any cloud: list it, read pieces of files (tags, covers) and open a
 * track for streaming. Read-only by design: nothing here writes or deletes.
 */
interface CloudReader {
    suspend fun listAll(): List<S3Object>
    suspend fun getRange(key: String, start: Long, endInclusive: Long): ByteArray

    /** Blocking (the player's loader thread). */
    fun streamTarget(key: String): StreamTarget

    /** A small request to check the connection; true when there are files. */
    suspend fun probe(): Boolean
}

/** An S3-compatible bucket. */
class S3Reader(private val client: S3Client) : CloudReader {
    override suspend fun listAll() = client.listAll()
    override suspend fun getRange(key: String, start: Long, endInclusive: Long) = client.getRange(key, start, endInclusive)
    override fun streamTarget(key: String) = StreamTarget(client.presignedUrl(key))
    override suspend fun probe() = client.list(maxKeys = 1).objects.isNotEmpty()
}

/** HTTP for the drives' JSON APIs: errors become [S3Exception], so the screens treat them alike. */
internal class Api(private val http: HttpTransport) {

    /** Blocking; retries network failures and 5xx twice. */
    fun send(method: String, url: String, headers: Map<String, String> = emptyMap(), body: ByteArray? = null): HttpResponse {
        var attempt = 0
        while (true) {
            try {
                val r = http.execute(HttpRequest(method, url, headers + ("accept-encoding" to "identity"), body))
                if (r.code in 200..299) return r
                val e = error(r)
                if (r.code < 500 || attempt >= 2) throw e
            } catch (e: S3Exception) {
                if (e.status < 500 || attempt >= 2) throw e
            } catch (e: IOException) {
                if (attempt >= 2) throw e
            }
            Thread.sleep(500L shl attempt)
            attempt++
        }
    }

    fun json(url: String, headers: Map<String, String>): Map<String, Any?> =
        Json.obj(String(send("GET", url, headers + ("Accept" to "application/json")).body, Charsets.UTF_8))

    private fun error(r: HttpResponse): S3Exception {
        val m = runCatching { Json.obj(String(r.body, Charsets.UTF_8)) }.getOrNull().orEmpty()
        // Yandex: {"error": "DiskNotFoundError", "message"}; Google / Microsoft: {"error": {"code", "message"}}.
        val inner = m.obj("error")
        val code = when (r.code) {
            401, 403 -> "AccessDenied"
            404 -> "NoSuchKey"
            else -> m.str("error") ?: inner?.str("code") ?: inner?.str("status")
        }
        val message = m.str("message") ?: inner?.str("message") ?: m.str("error_description") ?: ""
        return S3Exception(r.code, code, message)
    }
}

internal suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    }
}

/**
 * An access token renewed with a refresh token (Google, Microsoft). Microsoft sends a new refresh
 * token every time: [onRefresh] keeps it.
 */
internal class Tokens(
    private val api: Api,
    private val tokenUrl: String,
    private val clientId: String,
    private val clientSecret: String?,
    private val scope: String?,
    @Volatile private var refresh: String,
    private val onRefresh: (String) -> Unit,
    private val now: () -> Instant,
) {
    private var access: String? = null
    private var expires: Instant = Instant.EPOCH

    @Synchronized
    fun bearer(): Map<String, String> {
        if (access == null || now().isAfter(expires.minusSeconds(60))) renew()
        return mapOf("Authorization" to "Bearer $access")
    }

    @Synchronized
    fun forget() { access = null }

    private fun renew() {
        val form = buildList {
            add("grant_type" to "refresh_token"); add("refresh_token" to refresh); add("client_id" to clientId)
            clientSecret?.let { add("client_secret" to it) }
            scope?.let { add("scope" to it) }
        }.joinToString("&") { (k, v) -> k + "=" + java.net.URLEncoder.encode(v, Charsets.UTF_8) }
        val r = try {
            api.send("POST", tokenUrl, mapOf("Content-Type" to "application/x-www-form-urlencoded"), form.toByteArray())
        } catch (e: S3Exception) {
            // invalid_grant: the access was taken back or the token is too old: a new QR is needed.
            if (e.status in 400..499) throw S3Exception(401, "AccessDenied", e.message ?: "") else throw e
        }
        val m = Json.obj(String(r.body, Charsets.UTF_8))
        access = m.str("access_token") ?: throw S3Exception(401, "AccessDenied", "no access token")
        expires = now().plusSeconds(m.long("expires_in") ?: 3600)
        m.str("refresh_token")?.takeIf { it != refresh }?.let { refresh = it; onRefresh(it) }
    }
}
