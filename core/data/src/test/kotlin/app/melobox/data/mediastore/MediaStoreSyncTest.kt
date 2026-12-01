package app.melobox.data.mediastore

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.melobox.data.db.inMemoryDatabase
import app.melobox.model.TrackSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaStoreSyncTest {

    private val db = inMemoryDatabase()
    private var rows = listOf<MediaStoreRow>()
    private var rules = ScanRules()
    private val sync = MediaStoreSync(db, { rows }, { rules })

    @After
    fun close() = db.close()

    private suspend fun titles() = db.trackDao().observeAll().first().map { it.title }.sorted()

    @Test
    fun firstScanAddsEverythingAndRescanWritesNothing() = runTest {
        rows = listOf(row(1), row(2), row(3))
        with(sync.sync()) { assertEquals(3 to 3, scanned to written); assertEquals(0, markedUnavailable) }
        with(sync.sync()) { assertEquals(3 to 0, scanned to written); assertEquals(0, markedUnavailable) }
        assertEquals(listOf("Song 1", "Song 2", "Song 3"), titles())
    }

    @Test
    fun changedTagsUpdateTheSameRow() = runTest {
        rows = listOf(row(1))
        sync.sync()
        val id = db.trackDao().observeAll().first().single().id

        rows = listOf(row(1, title = "Renamed", modifiedSec = 200))
        assertEquals(1, sync.sync().written)

        val t = db.trackDao().get(id)!!
        assertEquals("Renamed", t.title)
        assertEquals("renamed", t.titleKey)
    }

    @Test
    fun missingTracksBecomeUnavailableAndKeepFavoritesUntilTheyReturn() = runTest {
        rows = listOf(row(1), row(2))
        sync.sync()
        val id2 = db.trackDao().observeAll().first().single { it.title == "Song 2" }.id
        db.userDataDao().setFavorite(id2, true, now = 1)

        // SD card unmounted: row 2 disappears from MediaStore.
        rows = listOf(row(1))
        assertEquals(1, sync.sync().markedUnavailable)
        assertEquals(listOf("Song 1"), titles())
        assertEquals("not marked twice", 0, sync.sync().markedUnavailable)

        // Card is back.
        rows = listOf(row(1), row(2))
        sync.sync()
        assertEquals(listOf("Song 1", "Song 2"), titles())
        assertTrue(db.userDataDao().get(id2)!!.favorite)
    }

    @Test
    fun ownFieldsSurviveRescan() = runTest {
        rows = listOf(row(1))
        sync.sync()
        val t = db.trackDao().observeAll().first().single()
        db.trackDao().upsert(listOf(t.copy(trackGainDb = -6.5f, trackPeak = 0.98f)))

        rows = listOf(row(1, title = "New title", modifiedSec = 300))
        sync.sync()

        val after = db.trackDao().get(t.id)!!
        assertEquals(-6.5f, after.trackGainDb)
        assertEquals(0.98f, after.trackPeak)
    }

    @Test
    fun otherSourcesAreLeftAlone() = runTest {
        db.trackDao().upsert(listOf(app.melobox.data.db.track("Cloud song").copy(source = TrackSource.CLOUD, mediaStoreId = null, cloudKey = "a/b.flac")))
        rows = emptyList()
        assertEquals(0, sync.sync().markedUnavailable)
        assertEquals(listOf("Cloud song"), titles())
    }

    @Test
    fun rulesFilterRowsAndExcludedFolderComesBackWithItsFavorites() = runTest {
        rows = listOf(
            row(1, folder = "Music/Kino/"),
            row(2, folder = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/202611/"),
            row(3, folder = "Download/Telegram/"),
            row(4, folder = "Music/Intro/", durationMs = 5_000),
            row(5, folder = "Music/", isRecording = true),
        )
        val r = sync.sync()
        assertEquals(listOf("Song 1", "Song 3"), titles())
        assertEquals(3, r.skipped.values.sum())
        assertEquals(FolderStat(total = 3, accepted = 1, volumes = setOf("external")), r.folders["Music/"])
        assertEquals(0, r.folders.getValue("Android/media/com.whatsapp/").accepted)

        val id3 = db.trackDao().observeAll().first().single { it.title == "Song 3" }.id
        db.userDataDao().setFavorite(id3, true, now = 1)
        rules = rules.copy(excluded = rules.excluded + "Download/")
        assertEquals(1, sync.sync().markedUnavailable)
        assertEquals(listOf("Song 1"), titles())

        rules = ScanRules()
        sync.sync()
        assertEquals(listOf("Song 1", "Song 3"), titles())
        assertTrue(db.userDataDao().get(id3)!!.favorite)
    }

    @Test
    fun largeLibraryStaysUnderSqlParameterLimit() = runTest {
        rows = (1L..2500L).map { row(it) }
        sync.sync()
        rows = emptyList()
        assertEquals(2500, sync.sync().markedUnavailable)
        assertEquals(0, db.trackDao().observeAll().first().size)
    }
}
