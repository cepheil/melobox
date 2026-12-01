package app.melobox.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Worked examples from the AWS S3 documentation ("Signature Calculations for the Authorization
 * Header" and "Authenticating Requests: Using Query Parameters"), with the documentation's
 * example credentials. If our canonical request differs by a single byte, these fail.
 */
class SigV4Test {

    private val signer = SigV4(
        accessKey = "AKIAIOSFODNN7EXAMPLE",
        secretKey = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
        region = "us-east-1",
    )
    private val date = "20130524T000000Z"

    private fun signatureOf(authorization: String) = authorization.substringAfter("Signature=")

    @Test
    fun getObjectWithRangeMatchesAwsExample() {
        val h = signer.sign(
            method = "GET",
            path = "/test.txt",
            query = emptyMap(),
            headers = mapOf("host" to "examplebucket.s3.amazonaws.com", "range" to "bytes=0-9"),
            amzDate = date,
        )
        assertEquals("f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41", signatureOf(h.getValue("Authorization")))
        assertTrue(h.getValue("Authorization").contains("SignedHeaders=host;range;x-amz-content-sha256;x-amz-date"))
    }

    @Test
    fun listObjectsMatchesAwsExample() {
        val h = signer.sign(
            method = "GET",
            path = "/",
            query = mapOf("max-keys" to "2", "prefix" to "J"),
            headers = mapOf("host" to "examplebucket.s3.amazonaws.com"),
            amzDate = date,
        )
        assertEquals("34b48302e7b5fa45bde8084f4b7868a86f0a534bc59db6670ed5711ef69dc6f7", signatureOf(h.getValue("Authorization")))
    }

    @Test
    fun presignedUrlMatchesAwsExample() {
        val q = signer.presign("GET", "examplebucket.s3.amazonaws.com", "/test.txt", date, expiresSeconds = 86_400)
        assertEquals("aeeed9bbccd4d02ee5c0109b86d86835f995330da4c265957d157751f604d404", q.substringAfter("X-Amz-Signature="))
        assertTrue(q.contains("X-Amz-Credential=AKIAIOSFODNN7EXAMPLE%2F20130524%2Fus-east-1%2Fs3%2Faws4_request"))
    }

    @Test
    fun pathEncodingKeepsSlashesAndEncodesEverythingElse() {
        assertEquals("/music/%D0%9A%D0%B8%D0%BD%D0%BE/01%20Track%20%281%29.mp3", SigV4.encodePath("/music/Кино/01 Track (1).mp3"))
        assertEquals("a%2Fb", SigV4.encode("a/b"))
        assertEquals("-_.~", SigV4.encode("-_.~"))
    }
}
