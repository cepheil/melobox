package app.melobox.data

import app.melobox.data.db.TrackEntity
import app.melobox.data.db.TextKey
import app.melobox.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicatesTest {

    private var nextId = 1L

    private fun t(title: String, source: TrackSource, durationMs: Long = 200_000, artist: String = "Кино", album: String = "Группа крови", available: Boolean = true) =
        TrackEntity(
            id = nextId++, source = source, title = title, artist = artist, album = album, durationMs = durationMs,
            dateAdded = 0, dateModified = 0, available = available,
            titleKey = TextKey.of(title)!!, artistKey = TextKey.of(artist), albumArtistKey = TextKey.of(artist), albumKey = TextKey.of(album),
        )

    @Test
    fun phoneCopyWinsByDefaultAndKnowsAboutTheCloudOne() {
        val phone = t("Группа крови", TrackSource.MEDIASTORE, 285_000)
        val cloud = t("ГРУППА КРОВИ", TrackSource.CLOUD, 286_500)
        val d = Duplicates.find(listOf(phone, cloud), DuplicatePreference.PHONE)
        assertEquals(setOf(cloud.id), d.hidden)
        assertEquals(TrackSource.CLOUD, d.otherCopy[phone.id])
    }

    @Test
    fun cloudPreferenceKeepsTheCloudOrDownloadedCopy() {
        val phone = t("Звезда", TrackSource.MEDIASTORE)
        val downloaded = t("Звезда", TrackSource.DOWNLOADED)
        assertEquals(setOf(phone.id), Duplicates.find(listOf(phone, downloaded), DuplicatePreference.CLOUD).hidden)
    }

    @Test
    fun differentLengthAlbumOrArtistAreDifferentTracks() {
        val phone = t("Кукушка", TrackSource.MEDIASTORE, 400_000)
        val tracks = listOf(
            phone,
            t("Кукушка", TrackSource.CLOUD, 404_000), // a live version: 4 s longer
            t("Кукушка", TrackSource.CLOUD, 400_000, album = "Чёрный альбом"),
            t("Кукушка", TrackSource.CLOUD, 400_000, artist = "Полина Гагарина"),
        )
        assertTrue(Duplicates.find(tracks, DuplicatePreference.PHONE).isEmpty)
    }

    @Test
    fun aMissingPhoneFileLetsTheCloudCopyShow() {
        val gone = t("Спокойная ночь", TrackSource.MEDIASTORE, available = false)
        val cloud = t("Спокойная ночь", TrackSource.CLOUD)
        assertTrue(Duplicates.find(listOf(gone, cloud), DuplicatePreference.PHONE).isEmpty)
    }

    @Test
    fun eachCopyPairsOnceAndAlbumCountsAreCorrected() {
        val p1 = t("Пачка сигарет", TrackSource.MEDIASTORE)
        val p2 = t("Пачка сигарет", TrackSource.MEDIASTORE) // the same file twice on the phone
        val c = t("Пачка сигарет", TrackSource.CLOUD)
        val d = Duplicates.find(listOf(p1, p2, c), DuplicatePreference.PHONE)
        assertEquals(setOf(c.id), d.hidden)
        assertEquals(mapOf((TextKey.of("Кино") to TextKey.of("Группа крови")) to 1), d.hiddenPerAlbum(listOf(p1, p2, c)))
    }
}
