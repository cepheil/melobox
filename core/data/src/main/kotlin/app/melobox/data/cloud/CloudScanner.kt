package app.melobox.data.cloud

import androidx.room.withTransaction
import app.melobox.cloud.S3Object
import app.melobox.cloud.tags.AudioTags
import app.melobox.cloud.tags.CachingSource
import app.melobox.cloud.tags.Picture
import app.melobox.cloud.tags.TagReader
import app.melobox.data.db.CloudObjectEntity
import app.melobox.data.db.MeloboxDatabase
import app.melobox.data.db.TrackEntity
import app.melobox.model.TrackSource
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the scanner needs from the bucket: S3Client in the app, a map in tests. */
interface CloudBucket {
    suspend fun listAll(): List<S3Object>
    suspend fun getRange(key: String, start: Long, endInclusive: Long): ByteArray
}

data class CloudScanReport(
    val audioObjects: Int,
    val read: Int,
    val unreadable: Int,
    val removed: Int,
)

sealed interface CloudScanState {
    data object Idle : CloudScanState
    data class Running(val done: Int, val total: Int) : CloudScanState
    data class Done(val report: CloudScanReport, val at: Long) : CloudScanState
    data class Failed(val error: Throwable) : CloudScanState
}

/**
 * Brings the cloud half of the library in line with the bucket. Only new or changed objects
 * (by ETag) are read, and only their headers: see TagReader. Objects that disappeared make
 * their tracks unavailable rather than deleting them, so favorites and playlists survive a
 * folder being moved back.
 */
class CloudScanner(
    private val db: MeloboxDatabase,
    private val artwork: ArtworkStore,
    private val now: () -> Long = System::currentTimeMillis,
    private val parallel: Int = 4,
) {
    private val _state = MutableStateFlow<CloudScanState>(CloudScanState.Idle)
    val state: StateFlow<CloudScanState> = _state.asStateFlow()
    private val running = Mutex()

    suspend fun scan(bucket: CloudBucket): CloudScanReport = running.withLock {
        try {
            scanLocked(bucket).also { _state.value = CloudScanState.Done(it, now()) }
        } catch (e: Throwable) {
            _state.value = CloudScanState.Failed(e)
            throw e
        }
    }

    private suspend fun scanLocked(bucket: CloudBucket): CloudScanReport {
        _state.value = CloudScanState.Running(0, 0)
        val objects = bucket.listAll()
        val audio = objects.filter { TagReader.isAudioKey(it.key) && it.size > 0 }
        val folderCovers = folderCovers(objects)
        val known = db.cloudObjectDao().getAll().associateBy { it.key }
        val tracks = db.trackDao().getCloudKeyed().associateBy { it.cloudKey!! }

        val changed = audio.filter { o ->
            val k = known[o.key]
            k == null || k.etag != o.etag || (k.trackId != null && tracks[o.key] == null)
        }
        _state.value = CloudScanState.Running(0, changed.size)

        // A folder cover is fetched at most once per scan, and only when a track needs it.
        val coverCache = HashMap<String, Long?>()
        val coverLock = Mutex()
        suspend fun folderCover(folder: String): Long? = coverLock.withLock {
            if (folder in coverCache) return@withLock coverCache[folder]
            val o = folderCovers[folder]
            val id = if (o == null) null else try {
                val bytes = bucket.getRange(o.key, 0, o.size - 1)
                artwork.save(Picture(if (o.key.endsWith(".png", true)) "image/png" else "image/jpeg", bytes))
            } catch (_: IOException) {
                null
            }
            coverCache[folder] = id
            id
        }

        var read = 0
        var unreadable = 0
        for (batch in changed.chunked(BATCH)) {
            val results = coroutineScope {
                batch.chunked((batch.size + parallel - 1) / parallel)
                    .map { part -> async { part.map { o -> o to readTags(bucket, o) } } }
                    .awaitAll()
                    .flatten()
            }
            val rows = ArrayList<CloudObjectEntity>()
            for ((o, tags) in results) {
                if (tags == null) {
                    unreadable++
                    rows += CloudObjectEntity(o.key, o.etag, o.size, o.lastModifiedMs, null)
                    continue
                }
                val artworkId = tags.picture?.let { artwork.save(it) } ?: folderCover(folderOf(o.key))
                val track = toTrack(o, tags, tracks[o.key], artworkId)
                db.withTransaction {
                    db.trackDao().upsert(listOf(track))
                    rows += CloudObjectEntity(o.key, o.etag, o.size, o.lastModifiedMs, db.trackDao().idByCloudKey(o.key))
                }
                read++
            }
            db.cloudObjectDao().upsert(rows)
            _state.value = CloudScanState.Running(read + unreadable, changed.size)
        }

        // Back in the bucket after having been gone: available again without a re-read.
        val present = audio.mapTo(HashSet()) { it.key }
        tracks.values
            .filter { !it.available && it.source == TrackSource.CLOUD && it.cloudKey in present }
            .map { it.id }
            .chunked(SQL_CHUNK).forEach { db.trackDao().setAvailable(it) }

        val gone = known.keys.filter { it !in present }
        val goneTracks = gone.mapNotNull { tracks[it] }.filter { it.source == TrackSource.CLOUD && it.available }.map { it.id }
        goneTracks.chunked(SQL_CHUNK).forEach { db.trackDao().setUnavailable(it) }
        gone.chunked(SQL_CHUNK).forEach { db.cloudObjectDao().delete(it) }

        return CloudScanReport(audioObjects = audio.size, read = read, unreadable = unreadable, removed = goneTracks.size)
    }

    /** Null for a file that is not audio we can read. A network error aborts the scan instead. */
    private suspend fun readTags(bucket: CloudBucket, o: S3Object): AudioTags? = try {
        TagReader.read(CachingSource(o.size) { s, e -> bucket.getRange(o.key, s, e) })
    } catch (e: IOException) {
        throw e
    } catch (_: RuntimeException) {
        null // malformed file
    }

    private fun toTrack(o: S3Object, t: AudioTags, existing: TrackEntity?, artworkId: Long?): TrackEntity {
        val path = PathNames.of(o.key)
        return TrackEntity(
            id = existing?.id ?: 0,
            // A downloaded copy stays a downloaded track; only its tags are refreshed.
            source = existing?.source?.takeIf { it == TrackSource.DOWNLOADED } ?: TrackSource.CLOUD,
            cloudKey = o.key,
            localUri = existing?.localUri,
            folder = folderOf(o.key),
            title = t.title ?: path.title,
            artist = t.artist ?: path.artist,
            albumArtist = t.albumArtist,
            album = t.album ?: path.album,
            trackNumber = t.track ?: path.trackNumber,
            discNumber = t.disc,
            year = t.year,
            genre = t.genre,
            durationMs = t.durationMs ?: 0,
            mimeType = MIME[t.format],
            sizeBytes = o.size,
            artworkId = artworkId ?: existing?.artworkId,
            dateAdded = existing?.dateAdded ?: now(),
            dateModified = o.lastModifiedMs,
            available = true,
        )
    }

    private fun folderCovers(objects: List<S3Object>): Map<String, S3Object> =
        objects.filter { it.key.substringAfterLast('/').lowercase() in COVER_NAMES && it.size in 1..ArtworkStore.MAX_BYTES }
            .groupBy { folderOf(it.key) }
            .mapValues { (_, list) -> list.minBy { COVER_NAMES.indexOf(it.key.substringAfterLast('/').lowercase()) } }

    companion object {
        private const val BATCH = 16
        private const val SQL_CHUNK = 900
        private val COVER_NAMES = listOf("cover.jpg", "cover.jpeg", "cover.png", "folder.jpg", "folder.jpeg", "folder.png", "front.jpg", "front.png")
        private val MIME = mapOf(
            "mp3" to "audio/mpeg", "flac" to "audio/flac", "ogg" to "audio/ogg", "opus" to "audio/ogg",
            "m4a" to "audio/mp4", "wav" to "audio/wav",
        )

        /** "Кино/Группа крови/01.mp3" → "Кино/Группа крови/"; "" for the bucket root. */
        fun folderOf(key: String): String = key.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
    }
}

/**
 * Names guessed from the object key when tags are missing: Artist/Album/NN - Title.ext.
 * Deeper paths use the last two folders.
 */
internal data class PathNames(val title: String, val artist: String?, val album: String?, val trackNumber: Int?) {
    companion object {
        private val leadingNumber = Regex("""^(\d{1,3})\s*(?:[-._)]\s*|\s+)(.+)$""")

        fun of(key: String): PathNames {
            val parts = key.split('/').filter { it.isNotBlank() }
            val base = parts.last().substringBeforeLast('.').replace('_', ' ').trim()
            val m = leadingNumber.find(base)
            val title = m?.groupValues?.get(2)?.trim()?.ifEmpty { null } ?: base.ifEmpty { parts.last() }
            return PathNames(
                title = title,
                artist = parts.getOrNull(parts.size - 3),
                album = parts.getOrNull(parts.size - 2),
                trackNumber = m?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 },
            )
        }
    }
}
