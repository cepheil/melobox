package app.melobox.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UserDataDaoTest {

    private val db = inMemoryDatabase()
    private val tracks = db.trackDao()
    private val dao = db.userDataDao()
    private lateinit var ids: Map<String, Long>

    @Before
    fun seed() = runTest {
        tracks.upsert(listOf("A", "B", "C").map { track(it, artist = "X") })
        ids = tracks.observeAll().first().associate { it.title to it.id }
    }

    @After
    fun close() = db.close()

    @Test
    fun favoriteToggles() = runTest {
        val a = ids.getValue("A")
        assertFalse(dao.observeIsFavorite(a).first())
        dao.setFavorite(a, true, now = 1)
        assertTrue(dao.observeIsFavorite(a).first())
        dao.setFavorite(a, false, now = 2)
        assertFalse(dao.observeIsFavorite(a).first())
    }

    @Test
    fun favoritesAreNewestFirstAndKeepUnavailable() = runTest {
        dao.setFavorite(ids.getValue("A"), true, now = 1)
        dao.setFavorite(ids.getValue("B"), true, now = 2)
        dao.setFavorite(ids.getValue("C"), true, now = 3)
        tracks.upsert(listOf(tracks.get(ids.getValue("C"))!!.copy(available = false)))

        // A gone track stays in Favorites (the UI greys it out) and is still counted.
        val favorites = dao.observeFavorites().first()
        assertEquals(listOf("C", "B", "A"), favorites.map { it.title })
        assertEquals(listOf(false, true, true), favorites.map { it.available })
        assertEquals(3, dao.observeFavoriteCount().first())
    }

    @Test
    fun librarySyncDoesNotWipeFavorites() = runTest {
        val a = ids.getValue("A")
        dao.setFavorite(a, true, now = 1)

        // A rescan rewrites the whole track row.
        tracks.upsert(listOf(tracks.get(a)!!.copy(title = "A (remastered)")))

        assertTrue(dao.get(a)!!.favorite)
    }

    @Test
    fun deletingTrackDeletesItsUserData() = runTest {
        val a = ids.getValue("A")
        dao.setFavorite(a, true, now = 1)
        tracks.delete(listOf(a))
        assertNull(dao.get(a))
    }

    @Test
    fun dislikeAndFavoriteExcludeEachOther() = runTest {
        val a = ids.getValue("A")
        dao.setFavorite(a, true, now = 1)
        dao.setDisliked(a, true, now = 2)
        assertFalse(dao.observeIsFavorite(a).first())
        assertTrue(dao.observeIsDisliked(a).first())
        assertEquals(0, dao.observeFavoriteCount().first())

        dao.setFavorite(a, true, now = 3)
        assertTrue(dao.observeIsFavorite(a).first())
        assertFalse(dao.observeIsDisliked(a).first())

        // Taking a mark back leaves the other one alone.
        dao.setDisliked(a, false, now = 4)
        assertTrue(dao.observeIsFavorite(a).first())
    }

    @Test
    fun dislikesAreNewestFirstAndCounted() = runTest {
        dao.setDisliked(ids.getValue("B"), true, now = 1)
        dao.setDisliked(ids.getValue("C"), true, now = 2)
        assertEquals(listOf("C", "B"), dao.observeDislikes().first().map { it.title })
        assertEquals(setOf(ids.getValue("B"), ids.getValue("C")), dao.observeDislikedIds().first().toSet())
        assertEquals(2, dao.observeDislikeCount().first())
    }
}
