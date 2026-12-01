package app.melobox.data.db

import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.melobox.model.TrackSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The same search and grouping checks as the Robolectric tests, but on the device's own
 * SQLite build: FTS4 with unicode61 must exist and fold Cyrillic case there too.
 */
@RunWith(AndroidJUnit4::class)
class DeviceSqliteTest {

    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        MeloboxDatabase::class.java,
    ).build()
    private val dao = db.trackDao()

    @After
    fun close() = db.close()

    private fun t(id: Long, title: String, artist: String, album: String) = TrackEntity(
        source = TrackSource.MEDIASTORE, mediaStoreId = id, title = title, artist = artist, album = album,
        durationMs = 1, dateAdded = 0, dateModified = 0,
    )

    @Test
    fun cyrillicSearchAndGroupingWorkOnDeviceSqlite() = runTest {
        val version = db.openHelper.readableDatabase.query("SELECT sqlite_version()").use { it.moveToFirst(); it.getString(0) }
        Log.i("DeviceSqliteTest", "SQLite $version")

        dao.upsert(
            listOf(
                t(1, "Группа крови", "Кино", "Группа крови"),
                t(2, "Ёжик в тумане", "Сказки", "Мультфильмы"),
                t(3, "Красота и уродство", "OXXXYMIRON", "Красота И Уродство"),
                t(4, "Где нас нет", "Oxxxymiron", "красота и уродство"),
            ),
        )

        assertEquals(listOf("Группа крови"), dao.search("кин").first().map { it.title })
        assertEquals(listOf("Группа крови"), dao.search("ГРУП кро").first().map { it.title })
        assertEquals(listOf("Ёжик в тумане"), dao.search("ежик").first().map { it.title })
        assertEquals(2, dao.search("красота").first().size)

        val albums = dao.observeAlbums().first()
        assertEquals("one album despite different case", 2, albums.single { it.albumKey == "красота и уродство" }.trackCount)
    }
}
