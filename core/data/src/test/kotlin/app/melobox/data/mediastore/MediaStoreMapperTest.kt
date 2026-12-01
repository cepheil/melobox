package app.melobox.data.mediastore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

fun row(
    id: Long,
    title: String? = "Song $id",
    artist: String? = "Artist",
    album: String? = "Album",
    track: Int? = null,
    disc: Int? = null,
    modifiedSec: Long = 100,
    displayName: String? = "song$id.mp3",
    folder: String? = "Music/Album/",
    durationMs: Long = 200_000,
    isRecording: Boolean = false,
) = MediaStoreRow(
    id = id, uri = "content://media/external/audio/media/$id", title = title, displayName = displayName,
    artist = artist, albumArtist = null, album = album, track = track, discNumber = disc, year = 2020,
    genre = null, durationMs = durationMs, mimeType = "audio/mpeg", sizeBytes = 5_000_000,
    dateAddedSec = 50, dateModifiedSec = modifiedSec, folder = folder, isRecording = isRecording,
)

class MediaStoreMapperTest {

    @Test
    fun packedTrackNumberIsSplitIntoDiscAndTrack() {
        assertEquals(2 to 5, MediaStoreMapper.splitTrack(2005, null))
        assertEquals(null to 7, MediaStoreMapper.splitTrack(7, null))
        assertEquals(3 to 7, MediaStoreMapper.splitTrack(7, 3))
        assertEquals("explicit disc wins", 1 to 5, MediaStoreMapper.splitTrack(2005, 1))
        assertEquals(1 to null, MediaStoreMapper.splitTrack(1000, null))
        assertEquals(null to null, MediaStoreMapper.splitTrack(0, 0))
    }

    @Test
    fun unknownAndBlankTagsBecomeNull() {
        val t = MediaStoreMapper.toTrack(row(1, artist = "<unknown>", album = "  "))
        assertNull(t.artist)
        assertNull(t.album)
    }

    @Test
    fun missingTitleFallsBackToFileName() {
        assertEquals("Track 01", MediaStoreMapper.toTrack(row(1, title = null, displayName = "Track 01.flac")).title)
        assertEquals("", MediaStoreMapper.toTrack(row(1, title = " ", displayName = null)).title)
    }

    @Test
    fun legacyDataPathGivesFolderRelativeToVolume() {
        assertEquals("Music/Кино/", MediaStoreMapper.folderFromDataPath("/storage/emulated/0/Music/Кино/01.mp3"))
        assertEquals("Music/", MediaStoreMapper.folderFromDataPath("/storage/1A2B-3C4D/Music/a.flac"))
        assertEquals("", MediaStoreMapper.folderFromDataPath("/storage/emulated/0/a.mp3"))
        assertNull(MediaStoreMapper.folderFromDataPath("/data/user/0/x.mp3"))
        assertNull(MediaStoreMapper.folderFromDataPath(null))
    }

    @Test
    fun secondsBecomeMillis() {
        val t = MediaStoreMapper.toTrack(row(1, modifiedSec = 1_700_000_000))
        assertEquals(1_700_000_000_000, t.dateModified)
        assertEquals(50_000, t.dateAdded)
    }
}
