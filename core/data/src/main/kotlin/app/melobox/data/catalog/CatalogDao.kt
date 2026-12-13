package app.melobox.data.catalog

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import app.melobox.data.db.TrackDao
import app.melobox.data.db.TrackEntity
import app.melobox.model.TrackSource
import kotlinx.coroutines.flow.Flow

/**
 * Where a library track from a catalog came from: attribution (author is the track's artist),
 * licence and the links to stream and download it again. Added in v7.
 */
@Entity(
    tableName = "catalog_track",
    indices = [Index(value = ["catalog_id"], unique = true)],
    foreignKeys = [ForeignKey(entity = TrackEntity::class, parentColumns = ["id"], childColumns = ["track_id"], onDelete = ForeignKey.CASCADE)],
)
data class CatalogTrackEntity(
    @PrimaryKey @ColumnInfo(name = "track_id") val trackId: Long,
    /** "jamendo:2069449", "archive:<item>/<file>". */
    @ColumnInfo(name = "catalog_id") val catalogId: String,
    @ColumnInfo(name = "license_url") val licenseUrl: String?,
    @ColumnInfo(name = "page_url") val pageUrl: String?,
    @ColumnInfo(name = "stream_url") val streamUrl: String,
    @ColumnInfo(name = "download_url") val downloadUrl: String?,
    @ColumnInfo(name = "artwork_url") val artworkUrl: String?,
    /** Format of the file the download brings ("MP3", "FLAC"). */
    val format: String,
) {
    val license: License get() = License.parse(licenseUrl)
}

@Dao
abstract class CatalogDao {

    @Query("SELECT * FROM catalog_track WHERE track_id = :trackId")
    abstract suspend fun get(trackId: Long): CatalogTrackEntity?

    @Query("SELECT * FROM catalog_track WHERE track_id = :trackId")
    abstract fun observe(trackId: Long): Flow<CatalogTrackEntity?>

    @Query("SELECT * FROM catalog_track WHERE track_id IN (:ids)")
    abstract suspend fun getAll(ids: List<Long>): List<CatalogTrackEntity>

    /** Catalog id → library track id: the catalog screens mark what is already in the library. */
    @Query("SELECT catalog_id, track_id FROM catalog_track")
    abstract fun observeInLibrary(): Flow<List<CatalogLink>>

    /** Stream and cover links of every catalog track in the library, for the player. */
    @Query("SELECT track_id, stream_url, artwork_url FROM catalog_track")
    abstract fun observeStreams(): Flow<List<CatalogStream>>

    @Query("SELECT track_id FROM catalog_track WHERE catalog_id = :catalogId")
    abstract suspend fun trackIdOf(catalogId: String): Long?

    @Insert
    protected abstract suspend fun insertInfo(info: CatalogTrackEntity)

    /**
     * Adds catalog tracks to the library (streaming until downloaded); returns their track ids,
     * including those that were there already.
     */
    @Transaction
    open suspend fun addToLibrary(trackDao: TrackDao, tracks: List<CatalogTrack>, now: Long, artworkIds: Map<String, Long> = emptyMap()): List<Long> = tracks.map { c ->
        trackIdOf(c.id) ?: run {
            val id = trackDao.insertNew(
                TrackEntity(
                    source = TrackSource.CATALOG,
                    title = c.title,
                    artist = c.artist,
                    albumArtist = c.albumArtist ?: c.artist,
                    album = c.album,
                    trackNumber = c.trackNumber,
                    year = c.year,
                    genre = c.genres.firstOrNull(),
                    durationMs = c.durationMs,
                    sizeBytes = c.sizeBytes,
                    artworkId = c.artworkUrl?.let(artworkIds::get),
                    dateAdded = now,
                    dateModified = now,
                ),
            )
            insertInfo(CatalogTrackEntity(id, c.id, c.license.url, c.pageUrl, c.streamUrl, c.downloadUrl, c.artworkUrl, c.format))
            id
        }
    }
}

data class CatalogLink(@ColumnInfo(name = "catalog_id") val catalogId: String, @ColumnInfo(name = "track_id") val trackId: Long)

data class CatalogStream(
    @ColumnInfo(name = "track_id") val trackId: Long,
    @ColumnInfo(name = "stream_url") val streamUrl: String,
    @ColumnInfo(name = "artwork_url") val artworkUrl: String?,
)
