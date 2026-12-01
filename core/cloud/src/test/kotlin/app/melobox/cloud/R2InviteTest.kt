package app.melobox.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class R2InviteTest {

    private val account = "0123456789abcdef0123456789abcdef"
    private val key = "fedcba9876543210fedcba9876543210"
    private val secret = "a".repeat(32) + "b".repeat(32)
    private val endpoint = "https://$account.r2.cloudflarestorage.com"

    @Test
    fun roundTripKeepsEverythingIncludingNonAsciiName() {
        val invite = R2Invite(R2Config(endpoint, "melobox-music", key, secret), "Музыка Сергея & Co")
        assertEquals(invite, R2Invite.decode(invite.encode()))
    }

    /** The exact string the connect page builds with encodeURIComponent: the two sides must agree. */
    @Test
    fun decodesWhatTheHelperPageProduces() {
        val fromPage = "melobox:r2?v=1&e=$account&b=melobox-music&k=$key&s=$secret&n=%D0%96%D0%B5%D0%BD%D0%B0%20%2B%201"
        val invite = R2Invite.decode(fromPage)!!
        assertEquals(R2Config(endpoint, "melobox-music", key, secret), invite.config)
        assertEquals("Жена + 1", invite.name)
    }

    @Test
    fun bucketMayComeWithTheEndpointUrl() {
        val invite = R2Invite.decode("melobox:r2?v=1&e=${"$endpoint/music"}&k=$key&s=$secret")!!
        assertEquals("music", invite.config.bucket)
        assertNull(invite.name)
    }

    @Test
    fun rejectsOtherVersionsAndMissingFields() {
        assertNull(R2Invite.decode("melobox:r2?v=2&e=$account&b=m&k=$key&s=$secret"))
        assertNull(R2Invite.decode("melobox:r2?v=1&e=$account&b=music&k=$key"))
        assertNull(R2Invite.decode("melobox:r2?v=1&e=http%3A%2F%2Fevil&b=music&k=$key&s=$secret"))
        assertNull(R2Invite.decode("https://example.com"))
    }

    @Test
    fun secretNeverShowsInToString() {
        val s = R2Invite(R2Config(endpoint, "m", key, secret)).toString()
        assertTrue(s, secret !in s)
    }

    @Test
    fun pastedValuesAreRecognisedByShape() {
        assertEquals(PastedValue.Secret(secret), PastedValue.classify(" $secret\n"))
        assertEquals(PastedValue.Hex32(key), PastedValue.classify(key))
        assertEquals(PastedValue.Address(ParsedEndpoint(endpoint, "melobox-music")), PastedValue.classify("$endpoint/melobox-music"))
        assertEquals(PastedValue.Bucket("melobox-music"), PastedValue.classify("melobox-music"))
        assertEquals(PastedValue.ApiToken, PastedValue.classify("Ab3_dE5-gH7iJ9kL1mN3oP5qR7sT9uV1wX3yZ5aB"))
        assertEquals(PastedValue.Unknown, PastedValue.classify("hello world"))
        assertTrue(PastedValue.classify(R2Invite(R2Config(endpoint, "m-1", key, secret)).encode()) is PastedValue.Invite)
    }
}

/**
 * testdata/invite-vectors.json is shared with the desktop app (desktop/internal/invite): both sides
 * must produce exactly these strings, so a QR made on the PC always works on the phone.
 */
class R2InviteVectorsTest {
    private val json = java.io.File("../../testdata/invite-vectors.json").readText()

    private fun field(block: String, name: String): String? =
        Regex(""""$name"\s*:\s*(null|"((?:[^"\\]|\\.)*)")""").find(block)?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }

    private val vectors = Regex("""\{[^{}]*"encoded"[^{}]*}""").findAll(json).map { it.value }.toList()

    @Test
    fun encodesExactlyLikeTheSharedVectors() {
        assertTrue("vectors found", vectors.size >= 3)
        for (v in vectors) {
            val cfg = R2Config(field(v, "endpoint")!!, field(v, "bucket")!!, field(v, "accessKey")!!, field(v, "secretKey")!!)
            val invite = R2Invite(cfg, field(v, "name"))
            assertEquals(field(v, "encoded"), invite.encode())
            assertEquals(invite, R2Invite.decode(field(v, "encoded")!!))
        }
    }
}
