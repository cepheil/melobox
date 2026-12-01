package app.melobox.data.mediastore

import app.melobox.data.db.TrackEntity
import app.melobox.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumGroupingTest {

    private var id = 0L
    private fun t(artist: String?, album: String? = "Results May Vary", folder: String = "Music/LB/", albumArtist: String? = null) =
        TrackEntity(
            source = TrackSource.MEDIASTORE, mediaStoreId = ++id, title = "T$id", artist = artist, albumArtist = albumArtist,
            album = album, folder = folder, durationMs = 1, dateAdded = 0, dateModified = 0,
        )

    @Test
    fun featuringTracksJoinTheMainArtistsAlbum() {
        val out = AlbumGrouping.resolve(
            listOf(t("Limp Bizkit"), t("Limp Bizkit"), t("Limp Bizkit Feat. Snoop Dogg"), t("LIMP BIZKIT ft. Method Man")),
        )
        assertEquals(List(4) { "Limp Bizkit" }, out.map { it.albumArtist })
    }

    @Test
    fun ampersandAndRussianAndAlsoCount() {
        val out = AlbumGrouping.resolve(listOf(t("Кино", album = "A"), t("Кино и Друзья", album = "A"), t("Кино & Гость", album = "A")))
        assertEquals(List(3) { "Кино" }, out.map { it.albumArtist })
    }

    @Test
    fun unrelatedArtistsMakeACompilation() {
        val out = AlbumGrouping.resolve(listOf(t("Depeche Mode", album = "Hits 2001"), t("Moby", album = "Hits 2001"), t("Air", album = "Hits 2001")))
        assertEquals(List(3) { AlbumGrouping.VARIOUS_ARTISTS }, out.map { it.albumArtist })
    }

    @Test
    fun artistWhoseNameMerelyStartsTheSameIsNotAGuest() {
        // "Airbag" is not "Air" featuring someone.
        val out = AlbumGrouping.resolve(listOf(t("Air", album = "X"), t("Air", album = "X"), t("Airbag", album = "X")))
        assertEquals(List(3) { AlbumGrouping.VARIOUS_ARTISTS }, out.map { it.albumArtist })
    }

    @Test
    fun sameTitleInDifferentFoldersStaysApart() {
        val out = AlbumGrouping.resolve(listOf(t("Queen", album = "Greatest Hits", folder = "Music/Queen/"), t("ABBA", album = "Greatest Hits", folder = "Music/ABBA/")))
        assertEquals(listOf<String?>(null, null), out.map { it.albumArtist })
    }

    @Test
    fun realAlbumArtistTagIsNeverOverridden() {
        val out = AlbumGrouping.resolve(listOf(t("Guest", albumArtist = "Host"), t("Host"), t("Other")))
        assertEquals("Host", out[0].albumArtist)
        // The two untagged ones are unrelated to each other: compilation.
        assertEquals(AlbumGrouping.VARIOUS_ARTISTS, out[1].albumArtist)
    }

    @Test
    fun singleArtistAlbumIsLeftAsIs() {
        val out = AlbumGrouping.resolve(listOf(t("Oxxxymiron", album = "Горгород"), t("Oxxxymiron", album = "Горгород")))
        assertEquals(listOf<String?>(null, null), out.map { it.albumArtist })
    }
}
