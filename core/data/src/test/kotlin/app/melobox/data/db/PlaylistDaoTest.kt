package app.melobox.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistDaoTest {

    private val db = inMemoryDatabase()
    private val tracks = db.trackDao()
    private val dao = db.playlistDao()
    private lateinit var ids: Map<String, Long>

    @Before
    fun seed() = runTest {
        tracks.upsert(listOf("A", "B", "C", "D").map { track(it) })
        ids = tracks.observeAll().first().associate { it.title to it.id }
    }

    @After
    fun close() = db.close()

    private suspend fun titles(playlistId: Long) = dao.observeTracks(playlistId).first().map { it.track.title }

    @Test
    fun addAppendsInOrderAndAllowsDuplicates() = runTest {
        val p = dao.create("Mix", now = 1)
        dao.addTracks(p, listOf(ids.getValue("A"), ids.getValue("B")), now = 2)
        dao.addTracks(p, listOf(ids.getValue("A")), now = 3)
        assertEquals(listOf("A", "B", "A"), titles(p))
        assertEquals(3, dao.observePlaylists().first().single().trackCount)
    }

    @Test
    fun moveReordersInBothDirections() = runTest {
        val p = dao.create("Mix", now = 1)
        dao.addTracks(p, listOf("A", "B", "C", "D").map(ids::getValue), now = 1)

        dao.move(p, from = 0, to = 2, now = 2)
        assertEquals(listOf("B", "C", "A", "D"), titles(p))

        dao.move(p, from = 3, to = 0, now = 3)
        assertEquals(listOf("D", "B", "C", "A"), titles(p))

        dao.move(p, from = 0, to = 10, now = 4) // out of range: ignored
        assertEquals(listOf("D", "B", "C", "A"), titles(p))
    }

    @Test
    fun deletingTrackRemovesItsEntriesAndMoveStillWorksAcrossTheGap() = runTest {
        val p = dao.create("Mix", now = 1)
        dao.addTracks(p, listOf("A", "B", "C", "D").map(ids::getValue), now = 1)

        tracks.delete(listOf(ids.getValue("B")))
        assertEquals(listOf("A", "C", "D"), titles(p))

        dao.move(p, from = 2, to = 0, now = 2)
        assertEquals(listOf("D", "A", "C"), titles(p))
    }

    @Test
    fun removeEntryDeletesOnlyThatOccurrence() = runTest {
        val p = dao.create("Mix", now = 1)
        dao.addTracks(p, listOf("A", "B", "A").map(ids::getValue), now = 1)
        val secondA = dao.observeTracks(p).first()[2].entryId

        dao.removeEntry(p, secondA, now = 2)
        assertEquals(listOf("A", "B"), titles(p))
    }

    @Test
    fun deletingPlaylistKeepsTracks() = runTest {
        val p = dao.create("Mix", now = 1)
        dao.addTracks(p, listOf(ids.getValue("A")), now = 1)
        dao.delete(p)
        assertEquals(0, dao.observePlaylists().first().size)
        assertEquals(4, tracks.observeAll().first().size)
    }
}
