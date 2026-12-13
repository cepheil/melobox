package app.melobox.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrackDaoTest {

    private val db = inMemoryDatabase()
    private val dao = db.trackDao()

    @After
    fun close() = db.close()

    @Test
    fun albumsGroupIgnoringCyrillicCaseYoAndSpaces() = runTest {
        dao.upsert(
            listOf(
                track("Звезда по имени Солнце", artist = "Кино", album = "Звезда по имени Солнце"),
                track("Невесёлая песня", artist = "КИНО", album = "звезда  по имени солнце "),
                track("Feat track", artist = "Guest", albumArtist = "кино", album = "Звезда по имени Солнце"),
                track("Ёлка", artist = "Ёлка", album = "Ёлка"),
                track("Елка 2", artist = "елка", album = "елка"),
            ),
        )

        val albums = dao.observeAlbums().first()

        assertEquals(2, albums.size)
        val kino = albums.single { it.albumKey == "звезда по имени солнце" }
        assertEquals("album_artist groups the guest track; artist is the fallback", 3, kino.trackCount)
        assertEquals(2, albums.single { it.albumKey == "елка" }.trackCount)
        assertEquals(3, dao.observeAlbumTracks(kino.albumArtistKey, kino.albumKey).first().size)
    }

    @Test
    fun artistsGroupLikeAlbums() = runTest {
        dao.upsert(
            listOf(
                track("1", artist = "Pink Floyd", album = "Animals"),
                track("2", artist = "PINK FLOYD", album = "Meddle"),
                track("3", artist = "Кино", album = "Группа крови"),
                track("4", artist = "КИНО", album = "Группа крови"),
            ),
        )
        val artists = dao.observeArtists().first().associateBy { it.key }
        assertEquals(setOf("pink floyd", "кино"), artists.keys)
        assertEquals(2, artists.getValue("pink floyd").albumCount)
        assertEquals(1, artists.getValue("кино").albumCount)
        assertEquals(2, artists.getValue("кино").trackCount)
    }

    @Test
    fun albumTracksAreOrderedByDiscThenTrackNumber() = runTest {
        dao.upsert(
            listOf(
                track("B2", artist = "A", album = "X", discNumber = 2, trackNumber = 1),
                track("A2", artist = "A", album = "X", discNumber = 1, trackNumber = 2),
                track("A1", artist = "A", album = "X", discNumber = 1, trackNumber = 1),
                track("NoNumber", artist = "A", album = "X"),
            ),
        )
        val titles = dao.observeAlbumTracks("a", "x").first().map { it.title }
        assertEquals(listOf("A1", "A2", "NoNumber", "B2"), titles)
    }

    @Test
    fun albumWithoutAnyArtistIsReachable() = runTest {
        dao.upsert(listOf(track("Untitled", album = "Demo")))
        val album = dao.observeAlbums().first().single()
        assertEquals(null, album.albumArtistKey)
        assertEquals(1, dao.observeAlbumTracks(album.albumArtistKey, album.albumKey).first().size)
    }

    @Test
    fun unavailableTracksAreHidden() = runTest {
        dao.upsert(listOf(track("On SD card", artist = "A", album = "X", available = false)))
        assertEquals(0, dao.observeAll().first().size)
        assertEquals(0, dao.observeAlbums().first().size)
        assertEquals(0, dao.observeArtists().first().size)
    }

    @Test
    fun keysAreRecomputedOnEveryWrite() = runTest {
        dao.upsert(listOf(track("Old", artist = "A", album = "First")))
        val stored = dao.observeAll().first().single()
        // copy() carries stale keys; upsert must not keep them.
        dao.upsert(listOf(stored.copy(album = "Second")))
        assertEquals("second", dao.get(stored.id)!!.albumKey)
    }

    @Test
    fun searchMatchesPrefixesIgnoringCaseAndYo() = runTest {
        dao.upsert(
            listOf(
                track("Группа крови", artist = "Кино", album = "Группа крови"),
                track("Ёжик в тумане", artist = "Сказки"),
                track("Shine On You Crazy Diamond", artist = "Pink Floyd", album = "Wish You Were Here"),
            ),
        )
        assertEquals(listOf("Группа крови"), dao.search("кин").first().map { it.title })
        assertEquals(listOf("Группа крови"), dao.search("ГРУП кро").first().map { it.title })
        assertEquals(listOf("Ёжик в тумане"), dao.search("ежик").first().map { it.title })
        assertEquals(listOf("Ёжик в тумане"), dao.search("ЁЖ").first().map { it.title })
        assertEquals(listOf("Shine On You Crazy Diamond"), dao.search("floyd wish").first().map { it.title })
        assertEquals(0, dao.search("кино floyd").first().size)
    }

    @Test
    fun searchSeesUpdatesAndIgnoresSyntaxCharacters() = runTest {
        dao.upsert(listOf(track("Old title", artist = "A")))
        val id = dao.observeAll().first().single().id
        dao.upsert(listOf(dao.get(id)!!.copy(title = "New title")))

        assertEquals(0, dao.search("old").first().size)
        assertEquals(1, dao.search("\"new\" -* :title").first().size)
        assertEquals(0, dao.search("  ***  ").first().size)
    }

    @Test
    fun artistTracksPlayAlbumsOldestFirstInTrackOrder() = runTest {
        dao.upsert(
            listOf(
                track("Late 2", artist = "X", album = "Late", trackNumber = 2).copy(year = 2020),
                track("Late 1", artist = "X", album = "Late", trackNumber = 1).copy(year = 2020),
                track("Undated", artist = "X", album = "Bootleg", trackNumber = 1).copy(year = null),
                track("Early 1", artist = "X", album = "Early", trackNumber = 1).copy(year = 2001),
                track("Other", artist = "Y", album = "Early", trackNumber = 1).copy(year = 1990),
            ),
        )
        val key = dao.observeAll().first().first { it.title == "Late 1" }.albumArtistKey!!
        assertEquals(listOf("Early 1", "Late 1", "Late 2", "Undated"), dao.getByAlbumArtist(key).map { it.title })
    }
}
