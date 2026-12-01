package app.melobox.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import androidx.core.net.toUri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Embedded cover art of an audio file, as extracted by MediaStore (API 29+).
 * Older devices and files without a cover get null and show the placeholder.
 */
object Artwork {
    private const val SIZE_PX = 512
    private const val ARTWORK = "artwork:"

    /** Decodes a stored cover scaled down to about [SIZE_PX]: originals can be 3000 px wide. */
    private fun decodeFile(path: String): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= SIZE_PX && bounds.outHeight / (sample * 2) >= SIZE_PX) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    /** Bitmaps up to ~1/8 of the app heap. */
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** URIs known to have no cover, so they are not decoded again on every scroll. */
    private val misses: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /** Where ArtworkStore keeps cover files; set by the Application. */
    @Volatile var storedDir: File? = null

    /** "artwork:<id>" (album rows, track rows) → file:// URI of the stored cover. */
    fun resolve(uri: String): String =
        if (uri.startsWith(ARTWORK)) storedDir?.let { "file://" + File(it, uri.removePrefix(ARTWORK)).path } ?: uri else uri

    fun cached(uri: String?): ImageBitmap? = uri?.let { cache.get(it)?.asImageBitmap() }

    suspend fun load(context: Context, uri: String): ImageBitmap? {
        cache.get(uri)?.let { return it.asImageBitmap() }
        if (uri in misses) return null
        val real = resolve(uri)
        val bitmap = withContext(Dispatchers.IO) {
            when {
                real.startsWith("file://") -> decodeFile(real.removePrefix("file://"))
                // Cloud tracks without a stored cover: nothing to load from the stream URI.
                real.startsWith("melobox-cloud:") -> null
                Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> null
                else -> runCatching { context.contentResolver.loadThumbnail(real.toUri(), Size(SIZE_PX, SIZE_PX), null) }.getOrNull()
            }
        }
        if (bitmap == null) misses += uri else cache.put(uri, bitmap)
        return bitmap?.asImageBitmap()
    }
}

@Composable
fun rememberArtwork(uri: String?): ImageBitmap? {
    val context = LocalContext.current
    val art by produceState(initialValue = Artwork.cached(uri), uri) {
        value = uri?.let { Artwork.load(context.applicationContext, it) }
    }
    return art
}
