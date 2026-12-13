package app.melobox.data.radio

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.melobox.data.db.inMemoryDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Robolectric: org.json comes from the Android framework. */
@RunWith(AndroidJUnit4::class)
class RadioTest {

    @Test
    fun parsesCatalogueAnswerAndDropsUnplayableStations() {
        val json = """[
          {"stationuuid":"a","name":" Neural FM ","url":"http://x/pls","url_resolved":"https://neural.example/stream",
           "codec":"MP3","bitrate":192,"country":"The United Kingdom","countrycode":"GB","state":"London",
           "tags":"ai music,electronic","favicon":"https://neural.example/logo.png","hls":0},
          {"stationuuid":"b","name":"No stream","url":"","url_resolved":""},
          {"stationuuid":"c","name":"Weird scheme","url_resolved":"rtsp://c/stream"},
          {"stationuuid":"a","name":"Neural FM (twice)","url_resolved":"https://neural.example/stream"},
          {"stationuuid":"d","name":"HLS","url_resolved":"https://d/live.m3u8","hls":1,"bitrate":0,"favicon":"none"}
        ]"""
        val list = RadioBrowser.parse(json)
        assertEquals(listOf("a", "d"), list.map { it.uuid })
        val a = list[0]
        assertEquals("Neural FM", a.name)
        assertEquals("https://neural.example/stream", a.url)
        assertEquals(listOf("ai music", "electronic"), a.tagList)
        assertEquals(192, a.bitrate)
        assertTrue(list[1].hls)
        assertEquals(null, list[1].bitrate)
        assertEquals(null, list[1].favicon)
    }

    @Test
    fun brokenAnswerIsAnEmptyList() {
        assertEquals(emptyList<RadioStationEntity>(), RadioBrowser.parse("<html>busy</html>"))
    }

    @Test
    fun searchAsksForExactTagsAndVotesOrder() = runTest {
        var asked = ""
        RadioBrowser { url -> asked = url; "[]" }.search(name = "jazz corner", tag = "ai music")
        assertTrue(asked.startsWith(RadioBrowser.BASE + "/json/stations/search?"))
        assertTrue("name=jazz+corner" in asked)
        assertTrue("tag=ai+music&tagExact=true" in asked)
        assertTrue("order=votes&reverse=true&hidebroken=true" in asked)
    }

    @Test
    fun starredAndRecentKeepTheirOwnState() = runTest {
        val db = inMemoryDatabase()
        val dao = db.radioDao()
        val jazz = RadioStationEntity("j", "Jazz Corner", "https://j/stream")
        val lofi = RadioStationEntity("l", "Lo-fi Harbor", "https://l/stream")
        dao.markPlayed(jazz, now = 1)
        dao.markPlayed(lofi, now = 2)
        dao.setStarred(lofi, true, now = 3)
        // A starred station leaves Recent; playing it again keeps the star.
        assertEquals(listOf("Jazz Corner"), dao.observeRecent().first().map { it.name })
        dao.markPlayed(lofi.copy(name = "Lo-fi Harbor HD"), now = 4)
        val l = dao.get("l")!!
        assertTrue(l.starred)
        assertEquals("Lo-fi Harbor HD", l.name)
        dao.setStarred(l, false, now = 5)
        assertFalse(dao.get("l")!!.starred)
        assertEquals(listOf("Lo-fi Harbor HD", "Jazz Corner"), dao.observeRecent().first().map { it.name })
        db.close()
    }
}
