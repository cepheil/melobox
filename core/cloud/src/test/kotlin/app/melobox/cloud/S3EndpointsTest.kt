package app.melobox.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** testdata/s3-endpoints.json is shared with the desktop app (desktop/internal/s3). */
class S3EndpointsTest {
    private val json = java.io.File("../../testdata/s3-endpoints.json").readText()

    private fun field(block: String, name: String): String? =
        Regex(""""$name"\s*:\s*(null|"((?:[^"\\]|\\.)*)")""").find(block)?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }

    private val vectors = Regex("""\{[^{}]*"region"[^{}]*}""").findAll(json).map { it.value }.toList()

    @Test
    fun answersLikeTheSharedVectors() {
        assertTrue("vectors found", vectors.size >= 10)
        for (v in vectors) {
            val endpoint = field(v, "endpoint")!!
            assertEquals(endpoint, field(v, "provider"), S3Endpoints.provider(endpoint))
            assertEquals(endpoint, field(v, "region"), S3Endpoints.region(endpoint))
        }
    }

    @Test
    fun configSignsForTheEndpointsRegion() {
        assertEquals("auto", R2Config("https://0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com", "b", "k", "s").region)
        assertEquals("us-west-004", R2Config("https://s3.us-west-004.backblazeb2.com", "b", "k", "s").region)
    }
}
