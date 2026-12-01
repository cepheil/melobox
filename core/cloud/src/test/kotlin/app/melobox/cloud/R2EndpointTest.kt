package app.melobox.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class R2EndpointTest {

    @Test
    fun bareAccountIdBecomesEndpoint() {
        assertEquals(
            ParsedEndpoint("https://0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com", null),
            R2Endpoint.parse(" 0123456789ABCDEF0123456789ABCDEF "),
        )
    }

    @Test
    fun bucketUrlAsCloudflareShowsItIsSplit() {
        assertEquals(
            ParsedEndpoint("https://abc.r2.cloudflarestorage.com", "melobox-music"),
            R2Endpoint.parse("https://abc.r2.cloudflarestorage.com/melobox-music"),
        )
        assertEquals(
            ParsedEndpoint("https://abc.eu.r2.cloudflarestorage.com", "music"),
            R2Endpoint.parse("abc.eu.r2.cloudflarestorage.com/music/"),
        )
    }

    @Test
    fun plainHttpAndGarbageAreRejected() {
        assertNull(R2Endpoint.parse("http://abc.r2.cloudflarestorage.com"))
        assertNull(R2Endpoint.parse(""))
        assertNull(R2Endpoint.parse("https://"))
    }
}
