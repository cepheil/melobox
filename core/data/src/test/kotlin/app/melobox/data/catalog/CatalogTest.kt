package app.melobox.data.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.melobox.data.db.inMemoryDatabase
import app.melobox.model.TrackSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Robolectric: org.json comes from the Android framework. Samples follow the real answers (2026-12-14). */
@RunWith(AndroidJUnit4::class)
class CatalogTest {

    @Test
    fun licencesInPlainTerms() {
        val l = License.parse("http://creativecommons.org/licenses/by-nc-sa/3.0/")
        assertEquals("CC BY-NC-SA 3.0", l.name)
        assertTrue(l.nonCommercial && l.shareAlike && !l.noDerivatives)
        val nd = License.parse("https://creativecommons.org/licenses/by-nd/3.0/de/")
        assertEquals("by-nd", nd.code)
        assertTrue(nd.noDerivatives && !nd.nonCommercial)
        assertEquals("CC0", License.parse("https://creativecommons.org/publicdomain/zero/1.0/").name)
        assertTrue(License.parse("http://creativecommons.org/publicdomain/mark/1.0/").publicDomain)
        assertFalse(License.parse("https://example.org/all-rights-reserved").known)
        assertFalse(License.parse(null).known)
    }

    @Test
    fun jamendoTracks() {
        val json = """{"headers":{"status":"success"},"results":[
          {"id":"2069449","name":"Cosmic Inspiration","duration":130,"artist_name":"ZaharVips","album_name":"Future Bass","album_id":"593412",
           "position":"3","releasedate":"2023-05-01","album_image":"https://img/a.jpg","audio":"https://prod-1.storage.jamendo.com/?trackid=2069449&format=mp32",
           "audiodownload":"https://prod-1.storage.jamendo.com/download/track/2069449/mp32/","audiodownload_allowed":true,
           "license_ccurl":"http://creativecommons.org/licenses/by-nc-sa/3.0/","shareurl":"https://www.jamendo.com/track/2069449",
           "musicinfo":{"tags":{"genres":["futurebass","electronic"]}},"stats":{"listened_all":5000}},
          {"id":"2","name":"Stream only","duration":60,"audio":"https://s/2","audiodownload":"https://d/2","audiodownload_allowed":false,
           "license_ccurl":"http://creativecommons.org/licenses/by/3.0/"},
          {"id":"3","name":"No audio","audio":""}
        ]}"""
        val list = Jamendo.parseTracks(json)
        assertEquals(listOf("jamendo:2069449", "jamendo:2"), list.map { it.id })
        val t = list[0]
        assertEquals("Cosmic Inspiration", t.title)
        assertEquals("jamendo:593412", t.albumId)
        assertEquals(3, t.trackNumber)
        assertEquals(130_000L, t.durationMs)
        assertEquals(2023, t.year)
        assertEquals(listOf("futurebass", "electronic"), t.genres)
        assertEquals("MP3", t.format)
        assertEquals(130L * 24_000, t.sizeBytes)
        assertEquals(Catalog.JAMENDO, t.catalog)
        assertNull(list[1].downloadUrl)
    }

    @Test
    fun jamendoAsksForTheChosenFormatAndKeepsTheKeyOut() = runTest {
        var asked = ""
        Jamendo("abc") { asked = it; """{"results":[]}""" }.searchTracks("lofi rain", tag = "lofi", format = CatalogFormat.FLAC)
        assertTrue(asked.startsWith(Jamendo.BASE + "/tracks/?client_id=abc&format=json"))
        assertTrue("search=lofi+rain" in asked)
        assertTrue("tags=lofi" in asked)
        assertTrue("audiodlformat=flac" in asked)
    }

    @Test
    fun archiveSearchKeepsOnlyLicensedItems() {
        val json = """{"response":{"numFound":3,"docs":[
          {"identifier":"ca015_va_cs","title":"Clinical Sounds","creator":"Various","licenseurl":"http://creativecommons.org/licenses/by-nc-nd/3.0/","year":"2008"},
          {"identifier":"x","title":"No licence"},
          {"identifier":"y","title":["Array title"],"creator":["A","B"],"licenseurl":"https://creativecommons.org/licenses/by/4.0/","date":"2011-02-03"}
        ]}}"""
        val a = InternetArchive.parseSearch(json)
        assertEquals(listOf("archive:ca015_va_cs", "archive:y"), a.map { it.id })
        assertEquals("CC BY-NC-ND 3.0", a[0].license!!.name)
        assertEquals("Array title", a[1].title)
        assertEquals("A", a[1].artist)
        assertEquals(2011, a[1].year)
        assertEquals("https://archive.org/services/img/ca015_va_cs", a[0].artworkUrl)
    }

    @Test
    fun archivePagesKnowWhenTheyEnd() = runTest {
        val urls = ArrayList<String>()
        val doc = """{"identifier":"i","title":"T","licenseurl":"https://creativecommons.org/licenses/by/4.0/"}"""
        val archive = InternetArchive { url -> urls += url; """{"response":{"numFound":30,"docs":[$doc]}}""" }
        assertTrue(archive.albumPage("rain", null, 12, 2).second) // 24 of 30
        assertFalse(archive.albumPage("rain", null, 12, 3).second) // 36 ≥ 30
        assertTrue(urls[0].contains("&rows=12&page=2&"))
    }

    @Test
    fun jamendoPagesAlbumsAndGenreAlbumsComeFromTracks() = runTest {
        val urls = ArrayList<String>()
        fun track(id: Int) = """{"id":"$id","name":"A$id","artist_name":"X","album_name":"Al","album_id":"77","duration":100,"audio":"https://s/$id.mp3","license_ccurl":"http://creativecommons.org/licenses/by/3.0/"}"""
        val jamendo = Jamendo("id") { url -> urls += url; """{"results":[${track(1)},${track(2)}]}""" }
        val (albums, more) = jamendo.genreAlbums("ambient", limit = 2, offset = 4)
        assertEquals(listOf("jamendo:77"), albums.map { it.id })
        assertTrue(more) // a full page of tracks: there may be more
        assertTrue(urls[0].contains("tags=ambient") && urls[0].contains("offset=4"))
        jamendo.popularAlbums(12, 0)
        assertFalse(urls[1].contains("offset="))
        jamendo.searchAlbums("rain", 12, 24)
        assertTrue(urls[2].contains("namesearch=rain") && urls[2].contains("offset=24"))
    }

    @Test
    fun archiveItemOffersOriginalsAndStreamsMp3() {
        val json = """{"metadata":{"identifier":"live1","title":"Live at Riverside","creator":"Moonhouse","licenseurl":"http://creativecommons.org/licenses/by-nc-sa/3.0/","date":"2009-06-01"},
          "files":[
            {"name":"d1t01.flac","source":"original","format":"Flac","size":"30000000","length":"262.28","title":"Intro","track":"1"},
            {"name":"d1t01.mp3","source":"derivative","format":"VBR MP3","original":"d1t01.flac","size":"6000000","length":"04:22"},
            {"name":"d1t01.ogg","source":"derivative","format":"Ogg Vorbis","original":"d1t01.flac"},
            {"name":"02 Blue Harbor.mp3","source":"original","format":"VBR MP3","size":"5000000","length":"200","title":"Blue Harbor","track":"2/4"},
            {"name":"cover.jpg","source":"original","format":"JPEG"}
          ]}"""
        val mp3 = InternetArchive.parseItem(json, CatalogFormat.MP3)
        assertEquals(listOf("Intro", "Blue Harbor"), mp3.map { it.title })
        val intro = mp3[0]
        assertEquals("archive:live1/d1t01.flac", intro.id)
        assertEquals("https://archive.org/download/live1/d1t01.mp3", intro.streamUrl)
        assertEquals("https://archive.org/download/live1/d1t01.mp3", intro.downloadUrl) // MP3 asked: the MP3 copy
        assertEquals(6_000_000L, intro.sizeBytes)
        assertEquals(262_280L, intro.durationMs)
        assertEquals(2, mp3[1].trackNumber)
        assertEquals("https://archive.org/download/live1/02%20Blue%20Harbor.mp3", mp3[1].downloadUrl)
        val flac = InternetArchive.parseItem(json, CatalogFormat.FLAC)
        assertEquals("FLAC", flac[0].format)
        assertEquals("https://archive.org/download/live1/d1t01.flac", flac[0].downloadUrl)
        assertEquals("MP3", flac[1].format) // uploaded as MP3: stays MP3
    }

    @Test
    fun lengths() {
        assertEquals(262_280L, InternetArchive.lengthMs("262.28"))
        assertEquals(262_000L, InternetArchive.lengthMs("04:22"))
        assertEquals(3_723_000L, InternetArchive.lengthMs("1:02:03"))
        assertEquals(0L, InternetArchive.lengthMs(null))
    }

    @Test
    fun addedOnceStreamsThenDownloadedThenBackToStreaming() = runTest {
        val db = inMemoryDatabase()
        val c = Jamendo.parseTracks("""{"results":[{"id":"7","name":"Rain","duration":100,"artist_name":"Lumen","audio":"https://s/7",
            "audiodownload":"https://d/7","license_ccurl":"http://creativecommons.org/licenses/by-nc-nd/3.0/","shareurl":"https://j/7"}]}""")
        val id = db.catalogDao().addToLibrary(db.trackDao(), c, now = 1).single()
        assertEquals(listOf(id), db.catalogDao().addToLibrary(db.trackDao(), c, now = 2)) // no duplicate row
        val t = db.trackDao().get(id)!!
        assertEquals(TrackSource.CATALOG, t.source)
        assertEquals("Lumen", t.artist)
        assertEquals("by-nc-nd", db.catalogDao().get(id)!!.license.code)
        assertEquals(mapOf("jamendo:7" to id), db.catalogDao().observeInLibrary().first().associate { it.catalogId to it.trackId })

        db.trackDao().markDownloaded(id, "file:///x/7.mp3")
        assertEquals(TrackSource.DOWNLOADED, db.trackDao().get(id)!!.source)
        db.trackDao().markNotDownloaded(listOf(id))
        val back = db.trackDao().get(id)!!
        assertEquals(TrackSource.CATALOG, back.source)
        assertTrue(back.available)
        assertNull(back.localUri)

        db.trackDao().delete(listOf(id))
        assertNull(db.catalogDao().get(id)) // cascades
        db.close()
    }
}
