package app.melobox.data.cloud

import app.melobox.cloud.CloudCollection
import app.melobox.cloud.S3Exception
import app.melobox.data.db.CloudPlaylistEntity
import app.melobox.data.db.CloudPlaylistItemEntity
import app.melobox.data.db.MeloboxDatabase

/**
 * Brings the cloud playlists in line with `Melobox/collection.json`, which Melobox for Windows
 * keeps in the cloud. Data reaches the phone only this way. No file means no cloud playlists.
 */
class CloudPlaylistSync(private val db: MeloboxDatabase) {

    sealed interface Result {
        data class Read(val playlists: Int) : Result
        /** A newer or broken file: what the phone had is kept. */
        data object Skipped : Result
    }

    /** One storage as the only one (tests, a single bucket). */
    suspend fun sync(bucket: CloudBucket, store: String = CloudKeys.LEGACY): Result = sync(store, bucket, listOf(store))

    /**
     * Reads collection.json of [collection] from [bucket], its main storage. [stores] are the
     * collection's storages, main first: a song's file is looked for in its own storage first,
     * then in the others (the same file may be there as a copy).
     */
    suspend fun sync(collection: String, bucket: CloudBucket, stores: List<String>): Result {
        val bytes = try {
            bucket.getRange(CloudCollection.KEY, 0, CloudCollection.MAX_BYTES - 1)
        } catch (e: S3Exception) {
            // 416: an empty file.
            if (e.status != 404 && e.status != 416) throw e
            db.cloudPlaylistDao().clear(collection)
            return Result.Read(0)
        }
        if (bytes.size >= CloudCollection.MAX_BYTES) return Result.Skipped
        val parsed = try {
            CloudCollection.parse(bytes)
        } catch (_: RuntimeException) {
            return Result.Skipped
        }
        if (parsed !is CloudCollection.Parsed.Playlists) return Result.Skipped
        val known = db.trackDao().getCloudKeyed().mapTo(HashSet()) { it.cloudKey!! }
        fun where(store: String?, key: String?): String? {
            key ?: return null
            val order = if (store != null && store in stores) listOf(store) + (stores - store) else stores
            return order.map { CloudKeys.of(it, key) }.firstOrNull { it in known } ?: CloudKeys.of(order.firstOrNull() ?: return null, key)
        }
        db.cloudPlaylistDao().replaceAll(
            collection,
            parsed.playlists.mapIndexed { i, p ->
                CloudPlaylistEntity(collection = collection, cloudId = p.id, name = p.name, source = p.source, kind = p.kind, position = i) to
                    p.songs.map { s ->
                        CloudPlaylistItemEntity(
                            playlistId = 0, position = 0,
                            title = s.title.ifBlank { s.key?.substringAfterLast('/') ?: "?" },
                            artist = s.artist.ifBlank { null }, album = s.album, durationMs = s.durationMs, cloudKey = where(s.store, s.key),
                        )
                    }
            },
        )
        return Result.Read(parsed.playlists.size)
    }
}
