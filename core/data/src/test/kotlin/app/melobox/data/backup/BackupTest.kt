package app.melobox.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.melobox.data.db.inMemoryDatabase
import app.melobox.data.db.track
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** Robolectric: org.json comes from the Android framework. */
@RunWith(AndroidJUnit4::class)
class BackupTest {

    @Test
    fun codecRoundTripKeepsEverything() {
        val b = Backup(
            favorites = listOf(FavoriteRef(TrackRef("Группа крови", "Кино", "Группа крови", 285_000, folder = "Music/Кино/"), 1234)),
            playlists = listOf(PlaylistBackup("В дорогу", 99, listOf(TrackRef("A", null, null, 1_000), TrackRef("A", null, null, 1_000)))),
            eqPresets = listOf(PresetBackup("Наушники", -2f, listOf(3f, 2f, 1f, 0f, -1f, 0f, 1f, 2f, 2f, 1f))),
            exportedAt = 5,
            appVersion = "0.1.0",
            dislikes = listOf(FavoriteRef(TrackRef("Кукушка", "Кино", null, 400_000), 77)),
        )
        assertEquals(b, BackupCodec.decode(BackupCodec.encode(b)))
    }

    @Test
    fun backupsFromBeforeDontLikeStillRead() {
        val old = """{"format":"melobox-backup","version":1,"favorites":[],"playlists":[],"eqPresets":[]}"""
        assertEquals(emptyList<FavoriteRef>(), BackupCodec.decode(old).dislikes)
    }

    @Test
    fun dontLikeIsRestoredButNeverOverridesALike() = runTest {
        val a = inMemoryDatabase()
        a.trackDao().upsert(listOf("One", "Two").map { track(it, artist = "Band", album = "LP") })
        val ida = a.trackDao().observeAll().first().associate { it.title to it.id }
        a.userDataDao().setDisliked(ida.getValue("One"), true, now = 10)
        a.userDataDao().setDisliked(ida.getValue("Two"), true, now = 20)
        val file = BackupCodec.encode(LibraryBackup(a).export(emptyList(), "test", now = 100))
        a.close()

        val b = inMemoryDatabase()
        b.trackDao().upsert(listOf("One", "Two").map { track(it, artist = "Band", album = "LP") })
        val idb = b.trackDao().observeAll().first().associate { it.title to it.id }
        b.userDataDao().setFavorite(idb.getValue("Two"), true, now = 5)
        LibraryBackup(b).import(BackupCodec.decode(file), now = 200)

        assertEquals(listOf("One"), b.userDataDao().observeDislikes().first().map { it.title })
        assertEquals(listOf("Two"), b.userDataDao().observeFavorites().first().map { it.title })
        b.close()
    }

    @Test
    fun foreignFilesAreRejectedClearly() {
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode("not json") }
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode("""{"format":"other"}""") }
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode("""{"format":"melobox-backup","version":99}""") }
    }

    @Test
    fun matcherIgnoresCaseAndYoAndToleratesSmallDurationDifferences() {
        val lib = listOf(
            track("Ёлка", artist = "Квартал 9", album = "Двор").copy(id = 1, durationMs = 200_000),
            track("Другая", artist = "Квартал 9", album = "Двор").copy(id = 2, durationMs = 200_000),
        )
        val m = TrackMatcher(lib)
        assertEquals(1L, m.find(TrackRef("ЕЛКА", "квартал 9", "двор", 201_500))?.id)
        assertNull("too far in duration", m.find(TrackRef("Ёлка", "Квартал 9", "Двор", 230_000)))
        assertNull("other artist", m.find(TrackRef("Ёлка", "Кино", "Двор", 200_000)))
    }

    @Test
    fun matcherPrefersSameAlbumForSongsOnSeveralAlbums() {
        val lib = listOf(
            track("Hit", artist = "X", album = "Single").copy(id = 1, durationMs = 180_000),
            track("Hit", artist = "X", album = "Best Of").copy(id = 2, durationMs = 180_000),
        )
        assertEquals(2L, TrackMatcher(lib).find(TrackRef("Hit", "X", "best of", 180_000))?.id)
    }

    @Test
    fun exportThenImportIntoAnotherLibraryRestoresFavoritesAndPlaylists() = runTest {
        // Device A.
        val a = inMemoryDatabase()
        a.trackDao().upsert(listOf("One", "Two", "Three").map { track(it, artist = "Band", album = "LP") })
        val ida = a.trackDao().observeAll().first().associate { it.title to it.id }
        a.userDataDao().setFavorite(ida.getValue("Two"), true, now = 10)
        a.userDataDao().setFavorite(ida.getValue("One"), true, now = 20)
        val p = a.playlistDao().create("Mix", now = 1)
        a.playlistDao().addTracks(p, listOf(ida.getValue("Three"), ida.getValue("One"), ida.getValue("Three")), now = 1)
        val file = BackupCodec.encode(LibraryBackup(a).export(emptyList(), "test", now = 100))
        a.close()

        // Device B: same songs, different ids, one song missing, a playlist with the same name.
        val b = inMemoryDatabase()
        b.trackDao().upsert(listOf("Three", "One").map { track(it, artist = "Band", album = "LP") })
        b.playlistDao().create("Mix", now = 1)
        val report = LibraryBackup(b).import(BackupCodec.decode(file), now = 200)

        assertEquals(1, report.favoritesFound)
        assertEquals(2, report.favoritesTotal)
        assertEquals(1, report.tracksMissing)
        assertEquals(listOf("One"), b.userDataDao().observeFavorites().first().map { it.title })

        val imported = b.playlistDao().observePlaylists().first().single { it.name == "Mix (2)" }
        assertEquals(listOf("Three", "One", "Three"), b.playlistDao().observeTracks(imported.id).first().map { it.track.title })
        b.close()
    }

    @Test
    fun restoringOnTheSamePhoneCreatesNoDuplicates() = runTest {
        val db = inMemoryDatabase()
        db.trackDao().upsert(listOf("One", "Two").map { track(it, artist = "Band", album = "LP") })
        val ids = db.trackDao().observeAll().first().associate { it.title to it.id }
        val p = db.playlistDao().create("test", now = 1)
        db.playlistDao().addTracks(p, listOf(ids.getValue("Two"), ids.getValue("One")), now = 1)
        val backup = LibraryBackup(db).export(emptyList(), "test", now = 5)

        val first = LibraryBackup(db).import(backup, now = 10)
        assertEquals(0, first.playlistsCreated)
        assertEquals(1, first.playlistsAlreadyThere)
        assertEquals(listOf("test"), db.playlistDao().observePlaylists().first().map { it.name })

        // Same name, different contents: that one is new and gets a suffix.
        db.playlistDao().addTracks(p, listOf(ids.getValue("One")), now = 20)
        val second = LibraryBackup(db).import(backup, now = 30)
        assertEquals(1, second.playlistsCreated)
        assertEquals(setOf("test", "test (2)"), db.playlistDao().observePlaylists().first().map { it.name }.toSet())
        db.close()
    }
}
