package app.melobox.cloud

import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class S3ClientTest {

    private val config = R2Config("https://acc123.r2.cloudflarestorage.com", "music", "AK", "SECRET")
    private val fixedNow = { Instant.parse("2026-11-29T10:00:00Z") }

    private class Fake(private val responses: MutableList<() -> HttpResponse>) : HttpTransport {
        val requests = ArrayList<HttpRequest>()
        override fun execute(request: HttpRequest): HttpResponse {
            requests += request
            return responses.removeAt(0)()
        }
    }

    private fun ok(body: String = "", headers: Map<String, String> = emptyMap()) = { HttpResponse(200, headers, body.toByteArray()) }
    private fun status(code: Int, body: String = "") = { HttpResponse(code, emptyMap(), body.toByteArray()) }

    private fun listXml(keys: List<String>, next: String?) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/">
          <Name>music</Name>
          <IsTruncated>${next != null}</IsTruncated>
          ${keys.joinToString("") { "<Contents><Key>$it</Key><LastModified>2026-11-28T10:00:00.000Z</LastModified><ETag>&quot;e-$it&quot;</ETag><Size>100</Size></Contents>" }}
          ${next?.let { "<NextContinuationToken>$it</NextContinuationToken>" } ?: ""}
        </ListBucketResult>
    """.trimIndent()

    @Test
    fun listAllFollowsContinuationTokens() = runTest {
        val fake = Fake(mutableListOf(ok(listXml(listOf("a.mp3", "b.mp3"), "tok/1")), ok(listXml(listOf("c.flac"), null))))
        val all = S3Client(config, fake, fixedNow).listAll()

        assertEquals(listOf("a.mp3", "b.mp3", "c.flac"), all.map { it.key })
        assertEquals("e-a.mp3", all[0].etag)
        assertEquals(Instant.parse("2026-11-28T10:00:00Z").toEpochMilli(), all[0].lastModifiedMs)
        assertTrue(fake.requests[0].url.startsWith("https://acc123.r2.cloudflarestorage.com/music?"))
        assertTrue("token is encoded", fake.requests[1].url.contains("continuation-token=tok%2F1"))
    }

    @Test
    fun objectRequestsArePathStyleEncodedAndSigned() = runTest {
        val fake = Fake(mutableListOf(ok("ID3")))
        val bytes = S3Client(config, fake, fixedNow).getRange("Кино/01 Группа крови.mp3", 0, 262_143)

        assertArrayEquals("ID3".toByteArray(), bytes)
        val r = fake.requests.single()
        assertEquals(
            "https://acc123.r2.cloudflarestorage.com/music/%D0%9A%D0%B8%D0%BD%D0%BE/01%20%D0%93%D1%80%D1%83%D0%BF%D0%BF%D0%B0%20%D0%BA%D1%80%D0%BE%D0%B2%D0%B8.mp3",
            r.url,
        )
        assertEquals("bytes=0-262143", r.headers["range"])
        assertEquals("identity", r.headers["accept-encoding"])
        assertTrue(r.headers.getValue("Authorization").startsWith("AWS4-HMAC-SHA256 Credential=AK/20261129/auto/s3/aws4_request"))
        assertTrue(r.headers.getValue("Authorization").contains("SignedHeaders=host;range;x-amz-content-sha256;x-amz-date"))
    }

    @Test
    fun wrongKeyBecomesAuthErrorWithoutRetries() = runTest {
        val fake = Fake(mutableListOf(status(403, "<Error><Code>InvalidAccessKeyId</Code><Message>bad key</Message></Error>")))
        val e = runCatching { S3Client(config, fake, fixedNow).list() }.exceptionOrNull() as S3Exception
        assertTrue(e.isAuth)
        assertEquals(1, fake.requests.size)
    }

    @Test
    fun missingBucketIsRecognized() = runTest {
        val fake = Fake(mutableListOf(status(404, "<Error><Code>NoSuchBucket</Code><Message>no</Message></Error>")))
        val e = runCatching { S3Client(config, fake, fixedNow).list() }.exceptionOrNull() as S3Exception
        assertTrue(e.isNoSuchBucket)
    }

    @Test
    fun serverErrorsAndNetworkFailuresAreRetried() = runTest {
        val fake = Fake(mutableListOf(status(503), { throw IOException("reset") }, ok(listXml(listOf("x.mp3"), null))))
        val page = S3Client(config, fake, fixedNow).list()
        assertEquals(listOf("x.mp3"), page.objects.map { it.key })
        assertEquals(3, fake.requests.size)
    }

    @Test
    fun retriesGiveUpEventually() = runTest {
        val fake = Fake(MutableList(3) { status(500) })
        assertThrows(S3Exception::class.java) { kotlinx.coroutines.runBlocking { S3Client(config, fake, fixedNow).list() } }
    }

    @Test
    fun headReturnsNullForMissingObject() = runTest {
        val fake = Fake(mutableListOf(status(404), ok(headers = mapOf("Content-Length" to "42", "ETag" to "\"abc\""))))
        val client = S3Client(config, fake, fixedNow)
        assertNull(client.head("nope.mp3"))
        val o = client.head("yes.mp3")!!
        assertEquals(42, o.size)
        assertEquals("abc", o.etag)
    }

    @Test
    fun presignedUrlPointsAtTheObjectAndCarriesNoSecret() {
        val url = S3Client(config, Fake(mutableListOf()), fixedNow).presignedUrl("a b.mp3", expiresSeconds = 3600)
        assertTrue(url.startsWith("https://acc123.r2.cloudflarestorage.com/music/a%20b.mp3?X-Amz-Algorithm=AWS4-HMAC-SHA256"))
        assertTrue(url.contains("X-Amz-Expires=3600"))
        assertTrue(!url.contains("SECRET"))
    }

    @Test
    fun configNeverPrintsTheSecret() {
        assertTrue(!config.toString().contains("SECRET"))
    }
}
