package app.melobox.cloud

import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivesTest {
    /** Answers by URL; records every request. */
    private class Fake(val route: (HttpRequest) -> HttpResponse) : HttpTransport {
        val seen = ArrayList<HttpRequest>()
        override fun execute(request: HttpRequest): HttpResponse { seen += request; return route(request) }
    }

    private fun ok(body: String, code: Int = 200) = HttpResponse(code, emptyMap(), body.toByteArray())

    // ---------- the QR format shared with the desktop program ----------

    @Test
    fun decodesAndEncodesTheSharedVectors() {
        val json = Json.obj(java.io.File("../../testdata/drive-invites.json").readText())
        val vectors = json.list("vectors")
        assertTrue(vectors.size >= 4)
        for (v in vectors) {
            val encoded = v.str("encoded")!!
            val link = DriveLink.decode(encoded)!!
            assertEquals(encoded, link.encode())
            assertEquals(v.str("account"), link.account)
            assertEquals(v.str("name"), link.name)
            when (link) {
                is DriveLink.YandexDisk -> { assertEquals(v.str("token"), link.token); assertEquals(v.long("expires"), link.expiresEpochSec) }
                is DriveLink.GoogleDrive -> { assertEquals(v.str("refresh"), link.refreshToken); assertEquals(v.str("clientSecret"), link.clientSecret) }
                is DriveLink.OneDrive -> { assertEquals(v.str("refresh"), link.refreshToken); assertEquals(v.str("clientId"), link.clientId) }
            }
        }
    }

    @Test
    fun rejectsOtherTextNewerVersionsAndMissingFields() {
        assertNull(DriveLink.decode("melobox:r2?v=1&e=x"))
        assertNull(DriveLink.decode("melobox:yadisk?v=2&t=a&a=b"))
        assertNull(DriveLink.decode("melobox:gdrive?v=1&r=a&c=b&a=c")) // no secret
        assertNull(DriveLink.decode("https://example.org"))
        assertTrue(DriveLink.decode("melobox:onedrive?v=1&r=a&c=b&a=c&future=1") is DriveLink.OneDrive)
    }

    @Test
    fun linksDoNotPrintTheirTokens() {
        val s = DriveLink.GoogleDrive("REFRESH", "ID", "SECRET", "me").toString() + DriveLink.YandexDisk("TOKEN", 1, "me").toString()
        assertTrue(s, "REFRESH" !in s && "SECRET" !in s && "TOKEN" !in s)
    }

    // ---------- Yandex Disk ----------

    @Test
    fun yandexListsPagesAndReusesTheDownloadLink() = runTest {
        val http = Fake { r ->
            assertEquals("OAuth T", r.headers["Authorization"] ?: "OAuth T") // the download host gets no token
            when {
                "/resources/files" in r.url && "offset=0" in r.url -> ok("""{"items":[""" + (1..1000).joinToString(",") {
                    """{"path":"disk:/Music/$it.mp3","size":$it,"md5":"m$it","modified":"2026-12-17T10:00:00+00:00"}"""
                } + "]}")
                "/resources/files" in r.url -> ok("""{"items":[{"path":"disk:/Музыка/Кино/01.flac","size":5,"md5":"x"}]}""")
                "/resources/download" in r.url -> ok("""{"href":"https://downloader.example/f?x=1","method":"GET"}""")
                r.url.startsWith("https://downloader.example") -> ok("2345", 206)
                else -> ok("", 400)
            }
        }
        val disk = YandexDiskReader(DriveLink.YandexDisk("T", 0, "me"), http)
        val all = disk.listAll()
        assertEquals(1001, all.size)
        assertEquals(S3Object("Music/1.mp3", 1, "m1", Instant.parse("2026-12-17T10:00:00Z").toEpochMilli()), all[0])
        assertEquals("Музыка/Кино/01.flac", all.last().key)
        assertEquals("2345", String(disk.getRange("Музыка/Кино/01.flac", 2, 5)))
        disk.getRange("Музыка/Кино/01.flac", 0, 1)
        assertEquals(StreamTarget("https://downloader.example/f?x=1"), disk.streamTarget("Музыка/Кино/01.flac"))
        assertEquals(1, http.seen.count { "/resources/download" in it.url })
        assertTrue(http.seen.first { "/resources/download" in it.url }.url.contains("disk%3A%2F%D0%9C"))
        assertNull(http.seen.first { it.url.startsWith("https://downloader") }.headers["Authorization"])
    }

    @Test
    fun aRevokedYandexTokenIsAnAuthError() = runTest {
        val disk = YandexDiskReader(DriveLink.YandexDisk("T", 0, "me"), Fake { ok("""{"error":"UnauthorizedError","message":"Не авторизован."}""", 401) })
        val e = runCatching { disk.probe() }.exceptionOrNull() as S3Exception
        assertTrue(e.isAuth)
    }

    // ---------- Google Drive ----------

    @Test
    fun googleSeesOnlyTheMeloboxFolderAndSendsTheTokenWithTheStream() = runTest {
        var renewals = 0
        val http = Fake { r ->
            when {
                r.url.endsWith("/token") -> {
                    renewals++
                    val form = String(r.body!!)
                    assertTrue(form, "grant_type=refresh_token" in form && "client_secret=S" in form && "refresh_token=R" in form)
                    ok("""{"access_token":"A","expires_in":3599}""")
                }
                "/files?" in r.url -> {
                    assertEquals("Bearer A", r.headers["Authorization"])
                    ok("""{"files":[
                      {"id":"root","name":"Melobox","mimeType":"application/vnd.google-apps.folder","parents":["my"],"appProperties":{"melobox":"root"}},
                      {"id":"m","name":"Music","mimeType":"application/vnd.google-apps.folder","parents":["root"]},
                      {"id":"f1","name":"01 Song.mp3","mimeType":"audio/mpeg","parents":["m"],"size":"10","md5Checksum":"abc"},
                      {"id":"x","name":"elsewhere.mp3","mimeType":"audio/mpeg","parents":["other"],"size":"3"}]}""")
                }
                "/files/f1?alt=media" in r.url -> ok("lo", 206)
                else -> ok("", 400)
            }
        }
        val drive = GoogleDriveReader(DriveLink.GoogleDrive("R", "ID", "S", "me"), http, base = "https://g/drive/v3", tokenUrl = "https://g/token")
        assertEquals(listOf(S3Object("Music/01 Song.mp3", 10, "abc", 0)), drive.listAll())
        assertEquals("lo", String(drive.getRange("Music/01 Song.mp3", 2, 3)))
        val t = drive.streamTarget("Music/01 Song.mp3")
        assertEquals("https://g/drive/v3/files/f1?alt=media", t.url)
        assertEquals("Bearer A", t.headers["Authorization"])
        assertEquals(1, renewals)
        assertTrue(runCatching { drive.streamTarget("elsewhere.mp3") }.exceptionOrNull() is S3Exception)
    }

    @Test
    fun aRevokedGoogleRefreshTokenIsAnAuthError() = runTest {
        val drive = GoogleDriveReader(DriveLink.GoogleDrive("R", "ID", "S", "me"), Fake { ok("""{"error":"invalid_grant","error_description":"Token has been expired or revoked."}""", 400) })
        assertTrue((runCatching { drive.probe() }.exceptionOrNull() as S3Exception).isAuth)
    }

    // ---------- OneDrive ----------

    @Test
    fun oneDriveBuildsPathsKeepsTheNewRefreshTokenAndStreamsWithoutOurToken() = runTest {
        var kept: String? = null
        val http = Fake { r ->
            when {
                r.url.endsWith("/token") -> {
                    val form = String(r.body!!)
                    assertTrue(form, "scope=Files.Read+offline_access" in form && "client_secret" !in form)
                    ok("""{"access_token":"A","refresh_token":"R2","expires_in":3600}""")
                }
                "/root/delta" in r.url && "token=2" !in r.url -> ok("""{"value":[
                    {"id":"r","name":"root","root":{},"folder":{}},
                    {"id":"m","name":"Music","folder":{},"parentReference":{"id":"r"}}],
                    "@odata.nextLink":"https://ms/v1.0/me/drive/root/delta?token=2"}""")
                "/root/delta" in r.url -> ok("""{"value":[
                    {"id":"f","name":"A & B.flac","size":7,"file":{"hashes":{"quickXorHash":"QX"}},"parentReference":{"id":"m"},"lastModifiedDateTime":"2026-01-02T03:04:05Z"},
                    {"id":"d","name":"gone.mp3","file":{},"deleted":{},"parentReference":{"id":"m"}}],
                    "@odata.deltaLink":"x"}""")
                r.url.startsWith("https://ms/v1.0/me/drive/root:/Music/A%20%26%20B.flac:") ->
                    ok("""{"id":"f","@microsoft.graph.downloadUrl":"https://dl.example/abc"}""")
                r.url == "https://dl.example/abc" -> ok("xy", 206)
                else -> ok("", 400)
            }
        }
        val od = OneDriveReader(DriveLink.OneDrive("R", "ID", "me"), http, onRefresh = { kept = it }, base = "https://ms/v1.0", tokenUrl = "https://ms/token")
        assertEquals(listOf(S3Object("Music/A & B.flac", 7, "QX", Instant.parse("2026-01-02T03:04:05Z").toEpochMilli())), od.listAll())
        assertEquals("R2", kept)
        assertEquals("xy", String(od.getRange("Music/A & B.flac", 0, 1)))
        assertEquals(StreamTarget("https://dl.example/abc"), od.streamTarget("Music/A & B.flac"))
        assertNull(http.seen.first { it.url.startsWith("https://dl.example") }.headers["Authorization"])
    }

    @Test
    fun jsonParsesWhatTheApisSend() {
        val m = Json.obj("""{"a":[1,2.5,-3e2,true,false,null],"s":"é\n\"q\"","o":{}}""")
        assertEquals(listOf(1L, 2.5, -300.0, true, false, null), m["a"])
        assertEquals("é\n\"q\"", m["s"])
        assertEquals(emptyMap<String, Any?>(), m["o"])
    }
}
