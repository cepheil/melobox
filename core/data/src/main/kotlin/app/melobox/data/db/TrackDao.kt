package app.melobox.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.melobox.model.TrackSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * An album: tracks grouped by (album artist or artist, album) keys. The keys identify the album
 * in [TrackDao.observeAlbumTracks]; the names are one of the spellings found in the tags.
 */
data class AlbumRow(
    val albumArtistKey: String?,
    val albumKey: String,
    val albumArtist: String?,
    val album: String,
    val year: Int?,
    val trackCount: Int,
    val artworkId: Long?,
    /** A track of the album; its embedded cover stands in for the album cover. */
    val coverUri: String? = null,
)

data class ArtistRow(
    val key: String,
    val name: String,
    val albumCount: Int,
    val trackCount: Int,
)

// Ordering by keys gives case-insensitive order with ё sorted as е; Latin comes before Cyrillic.
@Dao
abstract class TrackDao {

    /** The only write path for tracks: name keys are recomputed here. */
    suspend fun upsert(tracks: List<TrackEntity>) = upsertRaw(tracks.map { it.withKeys() })

    /** A new row (catalog tracks); keys computed like in [upsert]. Returns its id. */
    suspend fun insertNew(track: TrackEntity): Long = insertRaw(track.withKeys())

    @androidx.room.Insert
    protected abstract suspend fun insertRaw(track: TrackEntity): Long

    @Query("SELECT * FROM track WHERE id = :id")
    abstract suspend fun get(id: Long): TrackEntity?

    @Query("DELETE FROM track WHERE id IN (:ids)")
    abstract suspend fun delete(ids: List<Long>)

    /** Every track, available or not: used to match tracks when importing a backup. */
    @Query("SELECT * FROM track")
    abstract suspend fun getAll(): List<TrackEntity>

    @Query("SELECT * FROM track WHERE source = :source")
    abstract suspend fun getBySource(source: TrackSource): List<TrackEntity>

    /** Keep [ids] under SQLite's 999 bound-parameter limit (API 26). */
    @Query("UPDATE track SET available = 0 WHERE id IN (:ids)")
    abstract suspend fun setUnavailable(ids: List<Long>)

    @Query("UPDATE track SET available = 1 WHERE id IN (:ids)")
    abstract suspend fun setAvailable(ids: List<Long>)

    /** A finished download: the same row (likes and playlists stay), now playing from [localUri]. */
    @Query(
        "UPDATE track SET source = 'DOWNLOADED', local_uri = :localUri, available = 1 " +
            "WHERE id = :id AND (cloud_key IS NOT NULL OR id IN (SELECT track_id FROM catalog_track))",
    )
    abstract suspend fun markDownloaded(id: Long, localUri: String)

    /**
     * Back to streaming after the file was deleted from the phone. Available only while the
     * object is still in the bucket.
     */
    @Query(
        """
        UPDATE track SET source = CASE WHEN cloud_key IS NULL THEN 'CATALOG' ELSE 'CLOUD' END, local_uri = NULL,
            available = CASE WHEN cloud_key IS NULL THEN 1 ELSE (cloud_key IN (SELECT `key` FROM cloud_object)) END
        WHERE id IN (:ids) AND source = 'DOWNLOADED'
        """,
    )
    abstract suspend fun markNotDownloaded(ids: List<Long>)

    @Query("SELECT * FROM track WHERE id IN (:ids)")
    abstract suspend fun getByIds(ids: List<Long>): List<TrackEntity>

    /** The downloaded file moved to another volume. */
    @Query("UPDATE track SET local_uri = :localUri WHERE id = :id AND source = 'DOWNLOADED'")
    abstract suspend fun setLocalUri(id: Long, localUri: String)

    /**
     * Everything on an artist's albums (the artist screen groups by album artist), in listening
     * order: albums from the oldest (no year: last), each in disc and track order.
     */
    @Query(
        """
        SELECT * FROM track t
        WHERE available AND album_artist_key = :artistKey
        ORDER BY COALESCE((SELECT MAX(year) FROM track a
                           WHERE a.available AND a.album_artist_key = t.album_artist_key AND a.album_key IS t.album_key), 99999),
                 album_key, COALESCE(disc_number, 1), COALESCE(track_number, 2147483647), title_key
        """,
    )
    abstract suspend fun getByAlbumArtist(artistKey: String): List<TrackEntity>

    @Query("UPDATE track SET available = 0 WHERE source = :source")
    abstract suspend fun setUnavailableBySource(source: TrackSource)

    /** Tracks that came from the bucket (cloud-only or downloaded). */
    @Query("SELECT * FROM track WHERE cloud_key IS NOT NULL")
    abstract suspend fun getCloudKeyed(): List<TrackEntity>

    @Query("SELECT id FROM track WHERE cloud_key = :key")
    abstract suspend fun idByCloudKey(key: String): Long?

    /** Hides the cloud tracks of one storage ([prefix] is "<storage code>/"); downloads stay. */
    @Query("UPDATE track SET available = 0 WHERE source = 'CLOUD' AND substr(cloud_key, 1, length(:prefix)) = :prefix")
    abstract suspend fun setUnavailableByCloudPrefix(prefix: String)

    /** Available cloud tracks per storage code. */
    @Query(
        "SELECT substr(cloud_key, 1, instr(cloud_key, '/') - 1) AS store, COUNT(*) AS tracks FROM track " +
            "WHERE available AND cloud_key IS NOT NULL GROUP BY store",
    )
    abstract fun observeCloudCountsByStore(): Flow<List<StoreCount>>

    @Query("SELECT COUNT(*) FROM track WHERE available AND cloud_key IS NOT NULL")
    abstract fun observeCloudCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM track WHERE available")
    abstract fun observeCount(): Flow<Int>

    @Query("SELECT * FROM track WHERE available ORDER BY title_key, id")
    abstract fun observeAll(): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT album_artist_key AS albumArtistKey, album_key AS albumKey,
               MIN(COALESCE(album_artist, artist)) AS albumArtist, MIN(album) AS album,
               MAX(year) AS year, COUNT(*) AS trackCount, MIN(artwork_id) AS artworkId,
               COALESCE(MIN(CASE WHEN source = 'MEDIASTORE' THEN local_uri END), 'artwork:' || MIN(artwork_id), MIN(local_uri)) AS coverUri
        FROM track
        WHERE available AND album_key IS NOT NULL
        GROUP BY album_artist_key, album_key
        ORDER BY album_key, album_artist_key
        """,
    )
    abstract fun observeAlbums(): Flow<List<AlbumRow>>

    @Query(
        """
        SELECT album_artist_key AS albumArtistKey, album_key AS albumKey,
               MIN(COALESCE(album_artist, artist)) AS albumArtist, MIN(album) AS album,
               MAX(year) AS year, COUNT(*) AS trackCount, MIN(artwork_id) AS artworkId,
               COALESCE(MIN(CASE WHEN source = 'MEDIASTORE' THEN local_uri END), 'artwork:' || MIN(artwork_id), MIN(local_uri)) AS coverUri
        FROM track
        WHERE available AND album_key IS NOT NULL AND album_artist_key = :artistKey
        GROUP BY album_artist_key, album_key
        ORDER BY MAX(year) DESC, album_key
        """,
    )
    abstract fun observeArtistAlbums(artistKey: String): Flow<List<AlbumRow>>

    /** Tracks of an album from [observeAlbums], identified by its keys. */
    @Query(
        """
        SELECT * FROM track
        WHERE available AND album_key = :albumKey AND album_artist_key IS :albumArtistKey
        ORDER BY COALESCE(disc_number, 1), COALESCE(track_number, 2147483647), title_key
        """,
    )
    abstract fun observeAlbumTracks(albumArtistKey: String?, albumKey: String): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT album_artist_key AS `key`, MIN(COALESCE(album_artist, artist)) AS name,
               COUNT(DISTINCT album_key) AS albumCount, COUNT(*) AS trackCount
        FROM track
        WHERE available AND album_artist_key IS NOT NULL
        GROUP BY album_artist_key
        ORDER BY album_artist_key
        """,
    )
    abstract fun observeArtists(): Flow<List<ArtistRow>>

    /** Searches title, artist, album artist and album; every word of [input] is a prefix. */
    fun search(input: String, limit: Int = 200): Flow<List<TrackEntity>> =
        FtsQuery.build(input)?.let { searchMatch(it, limit) } ?: flowOf(emptyList())

    @Upsert
    protected abstract suspend fun upsertRaw(tracks: List<TrackEntity>)

    @Query(
        """
        SELECT track.* FROM track
        JOIN track_fts ON track.rowid = track_fts.rowid
        WHERE track_fts MATCH :match AND track.available
        ORDER BY track.title_key, track.id
        LIMIT :limit
        """,
    )
    protected abstract fun searchMatch(match: String, limit: Int): Flow<List<TrackEntity>>
}

data class StoreCount(val store: String, val tracks: Int)
