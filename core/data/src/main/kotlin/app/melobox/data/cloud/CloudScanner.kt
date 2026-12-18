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

/** One storage to scan, in its collection; a collection's storages come in order, main first. */
class StoreToScan(val store: String, val collection: String, val bucket: CloudBucket)

data class CloudScanReport(
    val audioObjects: Int,
    val read: Int,
    val unreadable: Int,
    val removed: Int,
    /** Per collection: files that are also in an earlier storage of it (a copy that takes space). */
    val copies: Map<String, Int> = emptyMap(),
    /** Storages that could not be read this time (a lost access, no network…); the others were. */
    val failed: Map<String, Throwable> = emptyMap(),
)

sealed interface CloudScanState {
    data object Idle : CloudScanState
    data class Running(val done: Int, val total: Int) : CloudScanState
    data class Done(val report: CloudScanReport, val at: Long) : CloudScanState
    data class Failed(val error: Throwable) : CloudScanState
}

/**
 * Brings the cloud half of the library in line with the storages. Only new or changed objects
 * (by ETag) are read, and only their headers: see TagReader. Objects that disappeared make
 * their tracks unavailable rather than deleting them, so favorites and playlists survive a
 * folder being moved back.
 *
 * Keys are "<storage>/<path>" (CloudKeys). A path already in an earlier storage of the same
 * collection is a copy: it makes no second track, only counts in [CloudScanReport.copies].
 * A track of a storage that isn't connected any more (the phone's single storage before
 * collections, a collection connected again) is taken over by the same path in a connected one,
 * favorites and playlists included.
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

    /** Scans one storage as the only one (tests, a single bucket). */
    suspend fun scan(bucket: CloudBucket, store: String = CloudKeys.LEGACY): CloudScanReport =
        scan(listOf(StoreToScan(store, store, bucket))).also { r -> r.failed.values.firstOrNull()?.let { throw it } }

    suspend fun scan(stores: List<StoreToScan>): CloudScanReport = running.withLock {
        try {
            scanLocked(stores).also { r ->
                if (stores.isNotEmpty() && r.failed.size == stores.size) {
                    _state.value = CloudScanState.Failed(r.failed.values.first())
                } else {
                    _state.value = CloudScanState.Done(r, now())
                }
            }
        } catch (e: Throwable) {
            _state.value = CloudScanState.Failed(e)
            throw e
        }
    }

    private class Listed(val s: StoreToScan, val objects: List<S3Object>, val audio: List<S3Object>)

    private suspend fun scanLocked(stores: List<StoreToScan>): CloudScanReport {
        _state.value = CloudScanState.Running(0, 0)
        val failed = LinkedHashMap<String, Throwable>()
        val listed = stores.mapNotNull { s ->
            try {
                val objects = s.bucket.listAll()
                Listed(s, objects, objects.filter { TagReader.isAudioKey(it.key) && it.size > 0 })
            } catch (e: IOException) {
                failed[s.store] = e; null
            } catch (e: RuntimeException) {
                failed[s.store] = e; null
            }
        }
        val connected = stores.mapTo(HashSet()) { it.store }
        val tracks = db.trackDao().getCloudKeyed().associateByTo(HashMap()) { it.cloudKey!! }
        // Tracks of storages that aren't connected, by path: taken over by the same path.
        val orphans = tracks.values.filter { CloudKeys.store(it.cloudKey!!) !in connected }
            .groupBy { CloudKeys.key(it.cloudKey!!) }.mapValuesTo(HashMap()) { (_, l) -> l.first() }

        // Paths already given to an earlier storage of the same collection.
        val taken = HashMap<String, HashSet<String>>()
        val copies = HashMap<String, Int>()
        val primary = listed.map { l ->
            val seen = taken.getOrPut(l.s.collection) { HashSet() }
            val (dup, own) = l.audio.partition { it.key in seen }
            if (dup.isNotEmpty()) copies[l.s.collection] = (copies[l.s.collection] ?: 0) + dup.size
            own.forEach { seen += it.key }
            l to own
        }

        val changed = primary.map { (l, own) ->
            val known = db.cloudObjectDao().getByPrefix(l.s.store + "/").associateBy { it.key }
            Triple(l, known, own.filter { o ->
                val q = CloudKeys.of(l.s.store, o.key)
                val k = known[q]
                k == null || k.etag != o.etag || (k.trackId != null && tracks[q] == null)
            })
        }
        val total = changed.sumOf { it.third.size }
        _state.value = CloudScanState.Running(0, total)

        var read = 0
        var unreadable = 0
        var removed = 0
        for ((l, known, todo) in changed) {
            val store = l.s.store
            val bucket = l.s.bucket
            val folderCovers = folderCovers(l.objects)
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

            try {
                for (batch in todo.chunked(BATCH)) {
                    val results = coroutineScope {
                        batch.chunked((batch.size + parallel - 1) / parallel)
                            .map { part -> async { part.map { o -> o to readTags(bucket, o) } } }
                            .awaitAll()
                            .flatten()
                    }
                    val rows = ArrayList<CloudObjectEntity>()
                    for ((o, tags) in results) {
                        val q = CloudKeys.of(store, o.key)
                        if (tags == null) {
                            unreadable++
                            rows += CloudObjectEntity(q, o.etag, o.size, o.lastModifiedMs, null)
                            continue
                        }
                        val artworkId = tags.picture?.let { artwork.save(it) } ?: folderCover(folderOf(o.key))
                        val existing = tracks[q] ?: orphans.remove(o.key)
                        val track = toTrack(store, o, tags, existing, artworkId)
                        db.withTransaction {
                            db.trackDao().upsert(listOf(track))
                            rows += CloudObjectEntity(q, o.etag, o.size, o.lastModifiedMs, db.trackDao().idByCloudKey(q))
                        }
                        existing?.cloudKey?.let { if (it != q) tracks.remove(it) }
                        tracks[q] = track
                        read++
                    }
                    db.cloudObjectDao().upsert(rows)
                    _state.value = CloudScanState.Running(read + unreadable, total)
                }
            } catch (e: IOException) {
                failed[store] = e
                continue
            }

            // Back in the storage after having been gone: available again without a re-read.
            val present = primary.first { it.first === l }.second.mapTo(HashSet()) { CloudKeys.of(store, it.key) }
            tracks.values
                .filter { !it.available && it.source == TrackSource.CLOUD && it.cloudKey in present }
                .map { it.id }
                .chunked(SQL_CHUNK).forEach { db.trackDao().setAvailable(it) }

            val gone = known.keys.filter { it !in present }
            val goneTracks = gone.mapNotNull { tracks[it] }.filter { it.source == TrackSource.CLOUD && it.available }.map { it.id }
            goneTracks.chunked(SQL_CHUNK).forEach { db.trackDao().setUnavailable(it) }
            gone.chunked(SQL_CHUNK).forEach { db.cloudObjectDao().delete(it) }
            removed += goneTracks.size
        }

        return CloudScanReport(
            audioObjects = listed.sumOf { it.audio.size }, read = read, unreadable = unreadable, removed = removed,
            copies = copies, failed = failed,
        )
    }

    /** Null for a file that is not audio we can read. A network error aborts the scan instead. */
    private suspend fun readTags(bucket: CloudBucket, o: S3Object): AudioTags? = try {
        TagReader.read(CachingSource(o.size) { s, e -> bucket.getRange(o.key, s, e) })
    } catch (e: IOException) {
        throw e
    } catch (_: RuntimeException) {
        null // malformed file
    }

    private fun toTrack(store: String, o: S3Object, t: AudioTags, existing: TrackEntity?, artworkId: Long?): TrackEntity {
        val path = PathNames.of(o.key)
        return TrackEntity(
            id = existing?.id ?: 0,
            // A downloaded copy stays a downloaded track; only its tags are refreshed.
            source = existing?.source?.takeIf { it == TrackSource.DOWNLOADED } ?: TrackSource.CLOUD,
            cloudKey = CloudKeys.of(store, o.key),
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
