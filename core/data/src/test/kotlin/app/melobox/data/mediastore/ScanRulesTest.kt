package app.melobox.data.mediastore

import app.melobox.data.mediastore.ScanRules.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class ScanRulesTest {

    private val defaults = ScanRules()

    @Test
    fun defaultsDropVoiceNotesRecordingsAndShortClipsButKeepMessengerDownloads() {
        assertEquals(Verdict.ACCEPT, defaults.check(row(1, folder = "Music/Кино/")))
        assertEquals(Verdict.ACCEPT, defaults.check(row(1, folder = "Download/Telegram/")))
        assertEquals(Verdict.EXCLUDED_FOLDER, defaults.check(row(1, folder = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/202611/")))
        assertEquals(Verdict.EXCLUDED_FOLDER, defaults.check(row(1, folder = "Recordings/Voice Recorder/")))
        assertEquals(Verdict.EXCLUDED_FOLDER, defaults.check(row(1, folder = "Ringtones/")))
        assertEquals(Verdict.RECORDING, defaults.check(row(1, folder = "Music/", isRecording = true)))
        assertEquals(Verdict.TOO_SHORT, defaults.check(row(1, durationMs = 19_999)))
        assertEquals(Verdict.ACCEPT, defaults.check(row(1, durationMs = 20_000)))
    }

    @Test
    fun unknownDurationIsNotTooShort() {
        assertEquals(Verdict.ACCEPT, defaults.check(row(1, durationMs = 0)))
    }

    @Test
    fun foldersMatchWholeSegmentsIgnoringCase() {
        val r = ScanRules(excluded = setOf("music"))
        assertEquals(Verdict.EXCLUDED_FOLDER, r.check(row(1, folder = "Music/Kino/")))
        assertEquals(Verdict.ACCEPT, r.check(row(1, folder = "MusicVideos/")))
    }

    @Test
    fun onlyIncludedModeStillAppliesExclusions() {
        val r = ScanRules(mode = ScanRules.Mode.ONLY_INCLUDED, included = setOf("Music/"), excluded = setOf("Music/Demo/"))
        assertEquals(Verdict.ACCEPT, r.check(row(1, folder = "Music/Kino/")))
        assertEquals(Verdict.NOT_INCLUDED, r.check(row(1, folder = "Download/")))
        assertEquals(Verdict.EXCLUDED_FOLDER, r.check(row(1, folder = "Music/Demo/x/")))
    }

    @Test
    fun blankExclusionDoesNotHideEverything() {
        assertEquals(Verdict.ACCEPT, ScanRules(excluded = setOf("", "/")).check(row(1, folder = "Music/")))
    }

    @Test
    fun topFolderGroupsSharedAppMediaByApp() {
        assertEquals("Music/", MediaStoreSync.topFolder("Music/Кино/1988/"))
        assertEquals("Android/media/com.whatsapp/", MediaStoreSync.topFolder("Android/media/com.whatsapp/WhatsApp/Media/x/"))
        assertEquals("", MediaStoreSync.topFolder(""))
        assertEquals("", MediaStoreSync.topFolder(null))
    }

    @Test
    fun volumeIsReadFromRowUri() {
        assertEquals("6ef7-b802", MediaStoreSync.volumeOf("content://media/6ef7-b802/audio/media/5"))
        assertEquals("external_primary", MediaStoreSync.volumeOf("content://media/external_primary/audio/media/1"))
        assertEquals(null, MediaStoreSync.volumeOf("file:///x.mp3"))
    }
}
