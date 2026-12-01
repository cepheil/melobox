package app.melobox.data

import app.melobox.data.db.TrackEntity
import app.melobox.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackSortTest {

    private fun t(id: Long, title: String, artist: String?, album: String?, n: Int?, year: Int?, added: Long, dur: Long) = TrackEntity(
        id = id, source = TrackSource.CLOUD, title = title, artist = artist, albumArtist = artist, album = album,
        trackNumber = n, year = year, durationMs = dur, dateAdded = added, dateModified = added,
        titleKey = title.lowercase(), artistKey = artist?.lowercase(), albumArtistKey = artist?.lowercase(), albumKey = album?.lowercase(),
    )

    private val a2 = t(1, "Zeta", "Bob", "First", 2, 2001, added = 10, dur = 300)
    private val a1 = t(2, "Omega", "Bob", "First", 1, 2001, added = 20, dur = 100)
    private val b1 = t(3, "Alpha", "Ann", "Second", 1, 2010, added = 30, dur = 200)
    private val loose = t(4, "Mid", null, null, null, null, added = 5, dur = 250)
    private val all = listOf(loose, a2, b1, a1)

    private fun ids(sort: TrackSort, reverse: Boolean = false) = sort.sort(all, reverse).map { it.id }

    @Test
    fun titleIsAlphabetical() = assertEquals(listOf(3L, 4, 2, 1), ids(TrackSort.TITLE))

    @Test
    fun artistKeepsAlbumTrackOrderAndPutsUnknownLast() = assertEquals(listOf(3L, 2, 1, 4), ids(TrackSort.ARTIST))

    @Test
    fun albumFollowsTrackNumbers() = assertEquals(listOf(2L, 1, 3, 4), ids(TrackSort.ALBUM))

    @Test
    fun dateAddedIsNewestFirst() = assertEquals(listOf(3L, 2, 1, 4), ids(TrackSort.DATE_ADDED))

    @Test
    fun yearIsNewestFirstWithUnknownLast() = assertEquals(listOf(3L, 2, 1, 4), ids(TrackSort.YEAR))

    @Test
    fun durationShortestFirstAndReversible() {
        assertEquals(listOf(2L, 3, 4, 1), ids(TrackSort.DURATION))
        assertEquals(listOf(1L, 4, 3, 2), ids(TrackSort.DURATION, reverse = true))
    }
}
