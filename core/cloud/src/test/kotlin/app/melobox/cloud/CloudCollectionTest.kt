package app.melobox.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** testdata/collection-v1.json is written by the desktop program's test (desktop/internal/playlists). */
class CloudCollectionTest {

    @Test
    fun readsTheSharedSample() {
        val parsed = CloudCollection.parse(java.io.File("../../testdata/collection-v1.json").readBytes())
        val lists = (parsed as CloudCollection.Parsed.Playlists).playlists
        assertEquals(listOf("Liked Songs", "Лето 2025"), lists.map { it.name })
        assertEquals("liked", lists[0].kind)
        assertEquals("spotify", lists[1].source)
        assertNull(lists[1].kind)

        val songs = lists[1].songs
        assertEquals(3, songs.size)
        assertEquals("Music/Radiohead/OK Computer/02 Paranoid Android.mp3", songs[0].key)
        assertEquals("b2second", songs[0].store)
        assertEquals(CloudSong("Portishead", "Glory Box", "Dummy", null, null), songs[1])
        assertEquals(187_000L, songs[2].durationMs)
        assertEquals("Demo & Song", songs[2].title)
    }

    @Test
    fun theProgramsAnswersAreIgnored() {
        // "choices": the Windows program's answers about uncertain matches; the phone needs only the playlists.
        val parsed = CloudCollection.parse(
            """{"format":1,"playlists":[{"id":"a","name":"A","tracks":[{"artist":"X","title":"Y","key":"k","store":"s"}]}],
               "choices":[{"song":"x\u0000y","artist":"X","title":"Y","file":"k"}]}""".toByteArray(),
        )
        val songs = (parsed as CloudCollection.Parsed.Playlists).playlists.single().songs
        assertEquals("k", songs.single().key)
    }

    @Test
    fun aNewerFormatIsNotMisread() {
        val parsed = CloudCollection.parse("""{"format": 2, "playlists": [{"id": "x", "tracks": []}]}""".toByteArray())
        assertEquals(CloudCollection.Parsed.NewerFormat, parsed)
    }

    @Test
    fun playlistsWithoutIdAreSkippedAndNamesFallBack() {
        val parsed = CloudCollection.parse(
            """{"format":1,"playlists":[{"name":"no id","tracks":[]},{"id":"a","name":" ","tracks":[{"title":"T","key":""}]},{"id":"a","name":"twin"}]}"""
                .toByteArray(),
        )
        val lists = (parsed as CloudCollection.Parsed.Playlists).playlists
        assertEquals(1, lists.size)
        assertEquals("a", lists[0].name)
        assertEquals(CloudSong("", "T", null, null, null), lists[0].songs.single())
    }

    @Test
    fun brokenFilesThrow() {
        assertThrows(RuntimeException::class.java) { CloudCollection.parse("""{"format":1,"playlists":[""".toByteArray()) }
        assertThrows(RuntimeException::class.java) { CloudCollection.parse("""{"playlists":[]}""".toByteArray()) }
    }
}
