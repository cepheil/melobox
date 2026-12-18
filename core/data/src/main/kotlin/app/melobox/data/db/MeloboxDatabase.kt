package app.melobox.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import app.melobox.data.catalog.CatalogDao
import app.melobox.data.catalog.CatalogTrackEntity
import app.melobox.data.radio.RadioDao
import app.melobox.data.radio.RadioStationEntity

/**
 * Bump [version] on every schema change and add a migration: users must never lose playlists.
 * Exported schemas in core/data/schemas are committed to git.
 */
@Database(
    entities = [
        TrackEntity::class,
        TrackFts::class,
        ArtworkEntity::class,
        PlaylistEntity::class,
        PlaylistEntryEntity::class,
        TrackUserDataEntity::class,
        CloudObjectEntity::class,
        DownloadTaskEntity::class,
        RadioStationEntity::class,
        CatalogTrackEntity::class,
        CloudPlaylistEntity::class,
        CloudPlaylistItemEntity::class,
    ],
    version = 9,
    exportSchema = true,
)
abstract class MeloboxDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun userDataDao(): UserDataDao
    abstract fun cloudObjectDao(): CloudObjectDao
    abstract fun artworkDao(): ArtworkDao
    abstract fun downloadDao(): DownloadDao
    abstract fun radioDao(): RadioDao
    abstract fun catalogDao(): CatalogDao
    abstract fun cloudPlaylistDao(): CloudPlaylistDao

    companion object {
        const val FILE_NAME = "melobox.db"

        fun create(context: Context): MeloboxDatabase =
            Room.databaseBuilder(context, MeloboxDatabase::class.java, FILE_NAME)
                .addMigrations(*Migrations.ALL)
                .build()
    }
}
