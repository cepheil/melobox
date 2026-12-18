package app.melobox.cloud

import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap

private fun q(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")

private fun isoMs(s: String?): Long = s?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: 0

/** A download URL that works for a while without our token (Yandex, Microsoft). */
private class Links(private val ttlSeconds: Long, private val now: () -> Instant) {
    private val cache = ConcurrentHashMap<String, Pair<String, Instant>>()
    fun get(key: String, fetch: () -> String): String {
        cache[key]?.let { (url, at) -> if (now().isBefore(at.plusSeconds(ttlSeconds))) return url }
        return fetch().also { cache[key] = it to now() }
    }
    fun drop(key: String) { cache.remove(key) }
}

private fun Api.range(url: String, headers: Map<String, String>, start: Long, end: Long): ByteArray {
    val r = send("GET", url, headers + ("Range" to "bytes=$start-$end"))
    val want = (end - start + 1).toInt()
    // A server that ignores Range sends the whole file: cut the piece out.
    return if (r.code == 200 && r.body.size > want) r.body.copyOfRange(start.toInt().coerceAtMost(r.body.size), (start + want).toInt().coerceAtMost(r.body.size)) else r.body
}

/**
 * Yandex Disk, read-only token. Keys are paths from the Disk's root; the whole Disk's audio and
 * pictures are listed (the API keeps a flat list of them).
 */
class YandexDiskReader(
    private val link: DriveLink.YandexDisk,
    http: HttpTransport = OkHttpTransport(),
    private val base: String = "https://cloud-api.yandex.net/v1/disk",
    now: () -> Instant = Instant::now,
) : CloudReader {
    private val api = Api(http)
    private val auth = mapOf("Authorization" to "OAuth ${link.token}")
    private val links = Links(600, now)

    override suspend fun listAll(): List<S3Object> = io {
        val out = ArrayList<S3Object>()
        var offset = 0
        while (true) {
            val m = api.json("$base/resources/files?limit=$PAGE&offset=$offset&media_type=${q("audio,image")}" +
                "&fields=${q("items.path,items.size,items.md5,items.modified")}", auth)
            val items = m.list("items")
            for (it in items) {
                val key = it.str("path")?.removePrefix("disk:/") ?: continue
                out += S3Object(key, it.long("size") ?: 0, it.str("md5").orEmpty(), isoMs(it.str("modified")))
            }
            if (items.size < PAGE) return@io out
            offset += PAGE
        }
        @Suppress("UNREACHABLE_CODE") out
    }

    private fun href(key: String) = links.get(key) {
        api.json("$base/resources/download?path=${q("disk:/$key")}", auth).str("href") ?: throw S3Exception(404, "NoSuchKey", key)
    }

    override suspend fun getRange(key: String, start: Long, endInclusive: Long) = io {
        try {
            api.range(href(key), emptyMap(), start, endInclusive)
        } catch (e: S3Exception) {
            links.drop(key)
            throw e
        }
    }

    override fun streamTarget(key: String) = StreamTarget(href(key))

    override suspend fun probe(): Boolean = io {
        api.json("$base/resources/files?limit=1&media_type=audio&fields=items.path", auth).list("items").isNotEmpty()
    }

    private companion object { const val PAGE = 1000 }
}

/**
 * Google Drive through the desktop program's sign-in (`drive.file`): only the "Melobox" folder the
 * program made is seen; keys are paths inside it. Drive knows files by ID, so the paths → IDs are
 * kept from the last listing.
 */
class GoogleDriveReader(
    link: DriveLink.GoogleDrive,
    http: HttpTransport = OkHttpTransport(),
    private val base: String = "https://www.googleapis.com/drive/v3",
    tokenUrl: String = "https://oauth2.googleapis.com/token",
    now: () -> Instant = Instant::now,
) : CloudReader {
    private val api = Api(http)
    private val tokens = Tokens(api, tokenUrl, link.clientId, link.clientSecret, null, link.refreshToken, {}, now)
    @Volatile private var ids: Map<String, String>? = null

    private fun load(): List<S3Object> {
        data class F(val id: String, val name: String, val folder: Boolean, val parent: String?, val root: Boolean, val size: Long, val md5: String, val mod: Long)
        val all = ArrayList<F>()
        var page: String? = null
        do {
            val url = "$base/files?pageSize=1000&spaces=drive&q=${q("trashed = false")}" +
                "&fields=${q("nextPageToken,files(id,name,mimeType,parents,size,md5Checksum,modifiedTime,appProperties)")}" +
                (page?.let { "&pageToken=${q(it)}" } ?: "")
            val m = api.json(url, tokens.bearer())
            for (f in m.list("files")) {
                @Suppress("UNCHECKED_CAST")
                val parents = f["parents"] as? List<String>
                all += F(
                    f.str("id") ?: continue, f.str("name").orEmpty(), f.str("mimeType") == FOLDER, parents?.firstOrNull(),
                    f.obj("appProperties")?.str("melobox") == "root", f.long("size") ?: 0, f.str("md5Checksum").orEmpty(), isoMs(f.str("modifiedTime")),
                )
            }
            page = m.str("nextPageToken")
        } while (page != null)
        val root = all.firstOrNull { it.folder && it.root }?.id
        val byId = all.associateBy { it.id }
        val paths = HashMap<String, String>()
        root?.let { paths[it] = "" }
        fun pathOf(id: String, depth: Int): String? {
            paths[id]?.let { return it }
            val f = byId[id] ?: return null
            if (depth > 64) return null
            val parent = pathOf(f.parent ?: return null, depth + 1) ?: return null
            return (if (parent.isEmpty()) f.name else "$parent/${f.name}").also { paths[id] = it }
        }
        val out = ArrayList<S3Object>()
        val index = HashMap<String, String>()
        if (root != null) for (f in all) {
            if (f.folder) continue
            val p = pathOf(f.id, 0) ?: continue
            if (index.putIfAbsent(p, f.id) == null) out += S3Object(p, f.size, f.md5, f.mod)
        }
        ids = index
        return out
    }

    private fun idOf(key: String): String = (ids ?: load().let { ids!! })[key] ?: throw S3Exception(404, "NoSuchKey", key)

    override suspend fun listAll() = io { load() }

    override suspend fun getRange(key: String, start: Long, endInclusive: Long) = io {
        api.range("$base/files/${idOf(key)}?alt=media", tokens.bearer(), start, endInclusive)
    }

    override fun streamTarget(key: String) = StreamTarget("$base/files/${idOf(key)}?alt=media", tokens.bearer())

    override suspend fun probe() = io { tokens.bearer(); load().isNotEmpty() }

    private companion object { const val FOLDER = "application/vnd.google-apps.folder" }
}

/**
 * OneDrive (Microsoft Graph), read-only token. Keys are paths from the drive's root; the whole
 * drive is read through its change list. [onRefresh] keeps the new refresh token Microsoft sends.
 */
class OneDriveReader(
    link: DriveLink.OneDrive,
    http: HttpTransport = OkHttpTransport(),
    onRefresh: (String) -> Unit = {},
    private val base: String = "https://graph.microsoft.com/v1.0",
    tokenUrl: String = "https://login.microsoftonline.com/common/oauth2/v2.0/token",
    now: () -> Instant = Instant::now,
) : CloudReader {
    private val api = Api(http)
    private val tokens = Tokens(api, tokenUrl, link.clientId, null, SCOPE, link.refreshToken, onRefresh, now)
    private val links = Links(600, now)

    private fun item(key: String) = "$base/me/drive/root:/" + key.trim('/').split('/').joinToString("/") { q(it) } + ":"

    override suspend fun listAll(): List<S3Object> = io {
        data class I(val id: String, val name: String, val parent: String?, val root: Boolean, val file: Boolean, val size: Long, val hash: String, val mod: Long)
        val all = ArrayList<I>()
        var url: String? = "$base/me/drive/root/delta?\$select=${q("id,name,size,file,folder,root,deleted,parentReference,lastModifiedDateTime")}"
        while (url != null) {
            val m = api.json(url, tokens.bearer())
            for (it in m.list("value")) {
                if (it["deleted"] != null) continue
                val file = it.obj("file")
                val hashes = file?.obj("hashes")
                all += I(
                    it.str("id") ?: continue, it.str("name").orEmpty(), it.obj("parentReference")?.str("id"), it["root"] != null, file != null,
                    it.long("size") ?: 0, hashes?.str("quickXorHash") ?: hashes?.str("sha1Hash").orEmpty(), isoMs(it.str("lastModifiedDateTime")),
                )
            }
            url = m.str("@odata.nextLink")
        }
        val byId = all.associateBy { it.id }
        val paths = HashMap<String, String>()
        all.firstOrNull { it.root }?.let { paths[it.id] = "" }
        fun pathOf(id: String, depth: Int): String? {
            paths[id]?.let { return it }
            val i = byId[id] ?: return null
            if (depth > 64) return null
            val parent = pathOf(i.parent ?: return null, depth + 1) ?: return null
            return (if (parent.isEmpty()) i.name else "$parent/${i.name}").also { paths[id] = it }
        }
        all.filter { it.file }.mapNotNull { i -> pathOf(i.id, 0)?.let { S3Object(it, i.size, i.hash, i.mod) } }
    }

    private fun downloadUrl(key: String) = links.get(key) {
        api.json(item(key), tokens.bearer()).str("@microsoft.graph.downloadUrl") ?: throw S3Exception(404, "NoSuchKey", key)
    }

    override suspend fun getRange(key: String, start: Long, endInclusive: Long) = io {
        try {
            api.range(downloadUrl(key), emptyMap(), start, endInclusive)
        } catch (e: S3Exception) {
            links.drop(key)
            throw e
        }
    }

    override fun streamTarget(key: String) = StreamTarget(downloadUrl(key))

    override suspend fun probe() = io { api.json("$base/me/drive", tokens.bearer()); true }

    companion object { const val SCOPE = "Files.Read offline_access" }
}
