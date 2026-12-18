package app.melobox.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.io.IOException

/**
 * A cloud track is queued as `melobox-cloud:<object key>`. The URL (a signed S3 URL, a drive's
 * download link) is made only when
 * the player opens the track, so a queue restored days later still plays, and the cache is
 * keyed by the object, not by a URL that changes every time.
 */
object CloudUri {
    const val SCHEME = "melobox-cloud"

    fun of(key: String): String = "$SCHEME:" + Uri.encode(key)

    fun keyOf(uri: Uri): String? = if (uri.scheme == SCHEME) Uri.decode(uri.encodedSchemeSpecificPart) else null
}

/** Where a cloud track is read from: a URL, plus headers when the cloud wants a token with it. */
data class CloudSource(val url: String, val headers: Map<String, String> = emptyMap()) {
    override fun toString() = "CloudSource($url)"
}

/** What streaming needs from the app: the cloud account and the user's settings. */
interface StreamHost {
    /** Where to read [key] from now (a signed URL, a drive's download link…), or null when no cloud is connected. */
    fun cloudSource(key: String): CloudSource?

    /** False on mobile data when the user turned streaming over it off. */
    fun streamingAllowed(): Boolean

    /** Cache size limit; 0 turns the cache off. Read when the playback service starts. */
    val cacheBytes: Long
}

/** Why a cloud track would not open; shown to the user instead of a raw error. */
class StreamBlockedException(val reason: Reason) : IOException(reason.name) {
    enum class Reason { NOT_CONNECTED, MOBILE_DATA }
}

/** What the stream cache holds, for the "Offline" filter and the cached badge. */
@OptIn(UnstableApi::class)
object StreamCache {
    /**
     * Keys (of [lengths], bucket key → file size) whose whole file is cached, so they play without
     * network. Opens the same per-process cache the player uses; empty when caching is off.
     * Call off the main thread.
     */
    fun fullyCached(context: Context, host: StreamHost?, lengths: Map<String, Long>): Set<String> {
        val max = host?.cacheBytes ?: 0
        if (max <= 0 || lengths.isEmpty()) return emptySet()
        val cache = CloudStreams.cache(context.applicationContext, max)
        return lengths.filterTo(HashMap()) { (key, len) -> len > 0 && cache.isCached(CloudUri.of(key), 0, len) }.keys
    }
}

@OptIn(UnstableApi::class)
internal object CloudStreams {
    private var cache: SimpleCache? = null

    /** One cache per process: SimpleCache locks its folder. */
    @Synchronized
    internal fun cache(context: Context, maxBytes: Long): SimpleCache = cache ?: SimpleCache(
        File(context.cacheDir, "stream"),
        LeastRecentlyUsedCacheEvictor(maxBytes),
        StandaloneDatabaseProvider(context),
    ).also { cache = it }

    /** Local files read directly; cloud tracks through the cache and a fresh signed URL. */
    /** Generic on purpose: nothing about the user or the device. */
    const val USER_AGENT = "Melobox"

    fun dataSourceFactory(context: Context, host: StreamHost?): DataSource.Factory {
        // Files and plain web streams (internet radio). Stations often redirect between http and
        // https; cloud links below never do.
        val web = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setUserAgent(USER_AGENT)
        val local = DefaultDataSource.Factory(context, web)
        // Drives' download links redirect to their storage hosts (https to https).
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(false).setUserAgent(USER_AGENT)
        val resolving = ResolvingDataSource.Factory(http) { spec ->
            val key = CloudUri.keyOf(spec.uri) ?: return@Factory spec
            if (host == null) throw StreamBlockedException(StreamBlockedException.Reason.NOT_CONNECTED)
            if (!host.streamingAllowed()) throw StreamBlockedException(StreamBlockedException.Reason.MOBILE_DATA)
            val src = host.cloudSource(key) ?: throw StreamBlockedException(StreamBlockedException.Reason.NOT_CONNECTED)
            spec.withUri(Uri.parse(src.url)).withAdditionalHeaders(src.headers)
        }
        val maxBytes = host?.cacheBytes ?: 0
        val cloud: DataSource.Factory = if (maxBytes <= 0) resolving else CacheDataSource.Factory()
            .setCache(cache(context, maxBytes))
            .setUpstreamDataSourceFactory(resolving)
            // The spec still holds melobox-cloud:<key> here: resolving happens upstream of the cache.
            .setCacheKeyFactory { it.key ?: it.uri.toString() }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DataSource.Factory { SchemeRouter(local.createDataSource(), cloud.createDataSource()) }
    }

    /** Picks the source per opened URI. */
    private class SchemeRouter(private val local: DataSource, private val cloud: DataSource) : DataSource {
        private var current: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            local.addTransferListener(transferListener)
            cloud.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val s = if (dataSpec.uri.scheme == CloudUri.SCHEME) cloud else local
            current = s
            return s.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current!!.read(buffer, offset, length)
        override fun getUri(): Uri? = current?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
        override fun close() {
            current?.close()
            current = null
        }
    }
}
