package app.melobox.data.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real databases of every released version, with user data, must come through every migration intact. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), MeloboxDatabase::class.java)

    // An absolute path: with a bare name the helper's driver and the framework disagree on
    // where the file is ("configured to open a database named ... but ... was requested").
    private val name = ApplicationProvider.getApplicationContext<android.content.Context>()
        .getDatabasePath("migration-test.db").absolutePath

    @Test
    fun v1ToV2KeepsTracksFavoritesAndPlaylists() = runTest {
        helper.createDatabase(name, 1).apply {
            execSQL(
                "INSERT INTO track (id, source, media_store_id, title, duration_ms, date_added, date_modified, available, title_key) " +
                    "VALUES (7, 'MEDIASTORE', 100, 'Кукушка', 400000, 0, 0, 1, 'кукушка')",
            )
            execSQL("INSERT INTO track_user_data (track_id, favorite, favorite_changed_at) VALUES (7, 1, 123)")
            execSQL("INSERT INTO playlist (id, name, created_at, updated_at) VALUES (1, 'Road', 0, 0)")
            execSQL("INSERT INTO playlist_entry (playlist_id, track_id, position) VALUES (1, 7, 0)")
            close()
        }

        // Validates the migrated schema against the exported 2.json.
        helper.runMigrationsAndValidate(name, 2, true, Migrations.MIGRATION_1_2).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), MeloboxDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals("Кукушка", db.trackDao().get(7)!!.title)
            assertTrue(db.userDataDao().get(7)!!.favorite)
            assertEquals(listOf(7L), db.playlistDao().getTrackIds(1))
            db.cloudObjectDao().upsert(listOf(CloudObjectEntity("Кино/01.mp3", "e1", 10, 0, 7)))
            assertEquals(1, db.cloudObjectDao().getAll().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun v2ToV3AddsTheDownloadQueueAndKeepsUserData() = runTest {
        helper.createDatabase(name, 2).apply {
            execSQL(
                "INSERT INTO track (id, source, cloud_key, title, duration_ms, date_added, date_modified, available, title_key) " +
                    "VALUES (9, 'CLOUD', 'Кино/01.flac', 'Группа крови', 280000, 0, 0, 1, 'группа крови')",
            )
            execSQL("INSERT INTO cloud_object (`key`, etag, size, last_modified, track_id) VALUES ('Кино/01.flac', 'e', 10, 0, 9)")
            execSQL("INSERT INTO track_user_data (track_id, favorite, favorite_changed_at) VALUES (9, 1, 5)")
            execSQL("INSERT INTO playlist (id, name, created_at, updated_at) VALUES (1, 'Road', 0, 0)")
            execSQL("INSERT INTO playlist_entry (playlist_id, track_id, position) VALUES (1, 9, 0)")
            close()
        }

        helper.runMigrationsAndValidate(name, 3, true, Migrations.MIGRATION_2_3).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), MeloboxDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            db.downloadDao().insert(listOf(DownloadTaskEntity(9, DownloadState.QUEUED, addedAt = 1)))
            assertEquals(9L, db.downloadDao().nextQueued()!!.trackId)

            // Download done: same row, likes and playlist entry untouched.
            db.trackDao().markDownloaded(9, "file:///music/9.flac")
            db.downloadDao().delete(listOf(9))
            val t = db.trackDao().get(9)!!
            assertEquals(app.melobox.model.TrackSource.DOWNLOADED, t.source)
            assertEquals("file:///music/9.flac", t.localUri)
            assertTrue(db.userDataDao().get(9)!!.favorite)
            assertEquals(listOf(9L), db.playlistDao().getTrackIds(1))

            // Removed from the phone while the object is still in the bucket: streams again.
            db.trackDao().markNotDownloaded(listOf(9))
            assertEquals(app.melobox.model.TrackSource.CLOUD, db.trackDao().get(9)!!.source)
            assertTrue(db.trackDao().get(9)!!.available)

            // Gone from the bucket too: removing the download makes it unavailable, not deleted.
            db.trackDao().markDownloaded(9, "file:///music/9.flac")
            db.cloudObjectDao().delete(listOf("legacy00/Кино/01.flac")) // opened at the latest version: keys carry the storage
            db.trackDao().markNotDownloaded(listOf(9))
            assertEquals(false, db.trackDao().get(9)!!.available)
            assertTrue(db.userDataDao().get(9)!!.favorite)
        } finally {
            db.close()
        }
    }

    @Test
    fun v3ToV4KeepsTheQueueAndAddsHistory() = runTest {
        helper.createDatabase(name, 3).apply {
            execSQL(
                "INSERT INTO track (id, source, cloud_key, title, duration_ms, date_added, date_modified, available, title_key) " +
                    "VALUES (9, 'CLOUD', 'a.flac', 'A', 1000, 0, 0, 1, 'a'), (10, 'CLOUD', 'b.flac', 'B', 1000, 0, 0, 1, 'b')",
            )
            execSQL("INSERT INTO download_task (track_id, state, bytes_done, bytes_total, added_at) VALUES (9, 'QUEUED', 0, 10, 1), (10, 'FAILED', 0, 10, 2)")
            close()
        }

        helper.runMigrationsAndValidate(name, 4, true, Migrations.MIGRATION_3_4).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), MeloboxDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.downloadDao()
            // Rows queued before the upgrade keep the original file (quality 0).
            assertEquals(0, dao.get(9)!!.quality)
            dao.markDone(9, at = 5, bytes = 3, format = "Opus 160")
            assertEquals(listOf(10L), dao.observeIds().first())
            assertEquals(listOf(9L), dao.observeHistory().first().map { it.task.trackId })
            assertEquals(0, dao.pendingCount())
            // Cancel spares history; queuing again replaces the history row.
            dao.cancel(listOf(9, 10))
            assertEquals(listOf(9L), dao.observeHistory().first().map { it.task.trackId })
            dao.deleteDone(listOf(9))
            dao.insert(listOf(DownloadTaskEntity(9, DownloadState.QUEUED, addedAt = 7, quality = 160)))
            assertEquals(160, dao.nextQueued()!!.quality)
        } finally {
            db.close()
        }
    }

    @Test
    fun v4ToV5AddsDontLikeAndKeepsFavoritesAndPlaylists() = runTest {
        helper.createDatabase(name, 4).apply {
            execSQL(
                "INSERT INTO track (id, source, media_store_id, title, duration_ms, date_added, date_modified, available, title_key) " +
                    "VALUES (7, 'MEDIASTORE', 100, 'Кукушка', 400000, 0, 0, 1, 'кукушка'), " +
                    "(8, 'MEDIASTORE', 101, 'Звезда', 300000, 0, 0, 1, 'звезда')",
            )
            execSQL("INSERT INTO track_user_data (track_id, favorite, favorite_changed_at) VALUES (7, 1, 123)")
            execSQL("INSERT INTO playlist (id, name, created_at, updated_at) VALUES (1, 'Road', 0, 0)")
            execSQL("INSERT INTO playlist_entry (playlist_id, track_id, position) VALUES (1, 7, 0)")
            close()
        }

        // Validates the migrated schema against the exported 5.json.
        helper.runMigrationsAndValidate(name, 5, true, Migrations.MIGRATION_4_5).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), MeloboxDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.userDataDao()
            val kukushka = dao.get(7)!!
            assertTrue(kukushka.favorite)
            assertEquals(123, kukushka.favoriteChangedAt)
            assertFalse(kukushka.disliked)
            assertEquals(listOf(7L), db.playlistDao().getTrackIds(1))
            dao.setDisliked(8, true, now = 5)
            assertEquals(listOf("Звезда"), dao.observeDislikes().first().map { it.title })
        } finally {
            db.close()
        }
    }

    @Test
    fun v5ToV6AddsRadioAndKeepsUserData() = runTest {
        helper.createDatabase(name, 5).apply {
            execSQL(
                "INSERT INTO track (id, source, media_store_id, title, duration_ms, date_added, date_modified, available, title_key) " +
                    "VALUES (7, 'MEDIASTORE', 100, 'Кукушка', 400000, 0, 0, 1, 'кукушка')",
            )
            execSQL("INSERT INTO track_user_data (track_id, favorite, favorite_changed_at, disliked, disliked_changed_at) VALUES (7, 1, 123, 0, 0)")
            close()
        }

        // Validates the migrated schema against the exported 6.json.
        helper.runMigrationsAndValidate(name, 6, true, Migrations.MIGRATION_5_6).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), MeloboxDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            assertTrue(db.userDataDao().get(7)!!.favorite)
            val station = app.melobox.data.radio.RadioStationEntity("u1", "Jazz Corner", "https://example.org/jazz")
            db.radioDao().setStarred(station, true, now = 5)
            assertEquals(listOf("Jazz Corner"), db.radioDao().observeStarred().first().map { it.name })
        } finally {
            db.close()
        }
    }

    @Test
    fun v6ToV7AddsCatalogTracksAndKeepsUserData() = runTest {
        helper.createDatabase(name, 6).apply {
            execSQL(
                "INSERT INTO track (id, source, media_store_id, title, duration_ms, date_added, date_modified, available, title_key) " +
                    "VALUES (7, 'MEDIASTORE', 100, 'Кукушка', 400000, 0, 0, 1, 'кукушка')",
            )
            execSQL("INSERT INTO track_user_data (track_id, favorite, favorite_changed_at, disliked, disliked_changed_at) VALUES (7, 1, 123, 0, 0)")
            execSQL("INSERT INTO radio_station (uuid, name, url, hls, starred, starred_at, played_at) VALUES ('u1', 'Jazz', 'https://j', 0, 1, 5, 0)")
            close()
        }

        // Validates the migrated schema against the exported 7.json.
        helper.runMigrationsAndValidate(name, 7, true, Migrations.MIGRATION_6_7).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), MeloboxDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            assertTrue(db.userDataDao().get(7)!!.favorite)
            assertEquals(listOf("Jazz"), db.radioDao().observeStarred().first().map { it.name })
            val c = app.melobox.data.catalog.CatalogTrack(
                id = "jamendo:1", title = "Cosmic", artist = "Z", album = "Future", albumId = "jamendo:9", trackNumber = 1,
                durationMs = 130_000, year = 2023, genres = emptyList(),
                license = app.melobox.data.catalog.License.parse("http://creativecommons.org/licenses/by-nc-sa/3.0/"),
                pageUrl = null, streamUrl = "https://s", downloadUrl = "https://d", format = "MP3", sizeBytes = 1, artworkUrl = null,
            )
            val id = db.catalogDao().addToLibrary(db.trackDao(), listOf(c), now = 1).single()
            assertEquals(app.melobox.model.TrackSource.CATALOG, db.trackDao().get(id)!!.source)
        } finally {
            db.close()
        }
    }

    @Test
    fun v7ToV8AddsCloudPlaylistsAndKeepsUserData() = runTest {
        helper.createDatabase(name, 7).apply {
            execSQL(
                "INSERT INTO track (id, source, cloud_key, title, duration_ms, date_added, date_modified, available, title_key) " +
                    "VALUES (7, 'CLOUD', 'Кино/01.mp3', 'Кукушка', 400000, 0, 0, 1, 'кукушка')",
            )
            execSQL("INSERT INTO track_user_data (track_id, favorite, favorite_changed_at, disliked, disliked_changed_at) VALUES (7, 1, 123, 0, 0)")
            execSQL("INSERT INTO playlist (id, name, created_at, updated_at) VALUES (1, 'Вечер', 0, 0)")
            execSQL("INSERT INTO playlist_entry (id, playlist_id, track_id, position) VALUES (1, 1, 7, 0)")
            close()
        }

        // Validates the migrated schema against the exported 8.json.
        helper.runMigrationsAndValidate(name, 8, true, Migrations.MIGRATION_7_8).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), MeloboxDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            assertTrue(db.userDataDao().get(7)!!.favorite)
            assertEquals(listOf(7L), db.playlistDao().getTrackIds(1))
            db.cloudPlaylistDao().replaceAll(
                "c",
                listOf(
                    CloudPlaylistEntity(cloudId = "spotify::Лето", name = "Лето", source = "spotify", position = 0) to
                        listOf(CloudPlaylistItemEntity(playlistId = 0, position = 0, title = "Кукушка", cloudKey = "legacy00/Кино/01.mp3")),
                ),
            )
            val p = db.cloudPlaylistDao().observePlaylists().first().single()
            assertEquals(0, p.missing)
            assertEquals(7L, db.cloudPlaylistDao().observeItems(p.id).first().single().track?.id)
        } finally {
            db.close()
        }
    }

    @Test
    fun v8ToV9PutsTheOldStorageInFrontOfCloudKeysAndKeepsUserData() = runTest {
        helper.createDatabase(name, 8).apply {
            execSQL(
                "INSERT INTO track (id, source, cloud_key, title, duration_ms, date_added, date_modified, available, title_key) " +
                    "VALUES (7, 'CLOUD', 'Кино/01.mp3', 'Кукушка', 400000, 0, 0, 1, 'кукушка')",
            )
            execSQL(
                "INSERT INTO track (id, source, media_store_id, local_uri, title, duration_ms, date_added, date_modified, available, title_key) " +
                    "VALUES (8, 'MEDIASTORE', 5, 'content://x', 'Local', 1000, 0, 0, 1, 'local')",
            )
            execSQL("INSERT INTO cloud_object (`key`, etag, size, last_modified, track_id) VALUES ('Кино/01.mp3', 'e', 1, 0, 7)")
            execSQL("INSERT INTO track_user_data (track_id, favorite, favorite_changed_at, disliked, disliked_changed_at) VALUES (7, 1, 123, 0, 0)")
            execSQL("INSERT INTO playlist (id, name, created_at, updated_at) VALUES (1, 'Вечер', 0, 0)")
            execSQL("INSERT INTO playlist_entry (id, playlist_id, track_id, position) VALUES (1, 1, 7, 0)")
            execSQL("INSERT INTO cloud_playlist (id, cloud_id, name, source, kind, position) VALUES (3, 'spotify::Лето', 'Лето', 'spotify', NULL, 0)")
            execSQL("INSERT INTO cloud_playlist_item (id, playlist_id, position, title, cloud_key) VALUES (1, 3, 0, 'Кукушка', 'Кино/01.mp3')")
            close()
        }

        helper.runMigrationsAndValidate(name, 9, true, Migrations.MIGRATION_8_9).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), MeloboxDatabase::class.java, name)
            .addMigrations(*Migrations.ALL)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals("legacy00/Кино/01.mp3", db.trackDao().get(7)!!.cloudKey)
            assertNull(db.trackDao().get(8)!!.cloudKey)
            assertEquals(listOf("legacy00/Кино/01.mp3"), db.cloudObjectDao().getAll().map { it.key })
            assertTrue(db.userDataDao().get(7)!!.favorite)
            assertEquals(listOf(7L), db.playlistDao().getTrackIds(1))
            val p = db.cloudPlaylistDao().observePlaylists().first().single()
            assertEquals("legacy00", p.collection)
            assertEquals(3L, p.id)
            assertEquals(7L, db.cloudPlaylistDao().observeItems(3).first().single().track?.id)
        } finally {
            db.close()
        }
    }
}
