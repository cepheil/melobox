package app.melobox.cloud

import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * AWS Signature Version 4 for S3-compatible storage (Cloudflare R2 uses region "auto").
 * Written by hand instead of pulling in the AWS SDK, which is far too heavy for a phone.
 * Verified against the worked examples in the AWS S3 documentation (see SigV4Test).
 */
class SigV4(
    private val accessKey: String,
    private val secretKey: String,
    private val region: String = "auto",
    private val service: String = "s3",
) {
    /**
     * Headers to add to a request so it is authorized: x-amz-date, x-amz-content-sha256 and
     * Authorization. [headers] must include every header that goes on the wire and should be
     * signed (at least "host"); [path] is the raw, unencoded path ("/bucket/a b.mp3").
     */
    fun sign(
        method: String,
        path: String,
        query: Map<String, String>,
        headers: Map<String, String>,
        amzDate: String,
        payloadHash: String = EMPTY_SHA256,
    ): Map<String, String> {
        val all = headers.mapKeys { it.key.lowercase(Locale.ROOT) } +
            mapOf("x-amz-date" to amzDate, "x-amz-content-sha256" to payloadHash)
        val signedHeaders = all.keys.sorted().joinToString(";")
        val canonical = listOf(
            method,
            encodePath(path),
            canonicalQuery(query),
            all.toSortedMap().entries.joinToString("") { "${it.key}:${it.value.trim()}\n" },
            signedHeaders,
            payloadHash,
        ).joinToString("\n")
        val scope = scope(amzDate)
        val signature = hex(hmac(signingKey(amzDate), stringToSign(amzDate, scope, canonical)))
        return mapOf(
            "x-amz-date" to amzDate,
            "x-amz-content-sha256" to payloadHash,
            "Authorization" to "$ALGORITHM Credential=$accessKey/$scope, SignedHeaders=$signedHeaders, Signature=$signature",
        )
    }

    /**
     * Query string of a presigned URL (only "host" signed, payload unsigned): lets a player
     * stream a private object for [expiresSeconds] without sending our keys.
     */
    fun presign(
        method: String,
        host: String,
        path: String,
        amzDate: String,
        expiresSeconds: Long,
        query: Map<String, String> = emptyMap(),
    ): String {
        val scope = scope(amzDate)
        val q = query + mapOf(
            "X-Amz-Algorithm" to ALGORITHM,
            "X-Amz-Credential" to "$accessKey/$scope",
            "X-Amz-Date" to amzDate,
            "X-Amz-Expires" to expiresSeconds.toString(),
            "X-Amz-SignedHeaders" to "host",
        )
        val canonical = listOf(method, encodePath(path), canonicalQuery(q), "host:$host\n", "host", UNSIGNED_PAYLOAD).joinToString("\n")
        val signature = hex(hmac(signingKey(amzDate), stringToSign(amzDate, scope, canonical)))
        // The signature goes last, as in every presigned S3 URL.
        return canonicalQuery(q) + "&X-Amz-Signature=" + signature
    }

    private fun scope(amzDate: String) = "${amzDate.substring(0, 8)}/$region/$service/aws4_request"

    private fun stringToSign(amzDate: String, scope: String, canonical: String) =
        listOf(ALGORITHM, amzDate, scope, hex(sha256(canonical.toByteArray()))).joinToString("\n")

    private fun signingKey(amzDate: String): ByteArray {
        val kDate = hmac(("AWS4$secretKey").toByteArray(), amzDate.substring(0, 8))
        val kRegion = hmac(kDate, region)
        val kService = hmac(kRegion, service)
        return hmac(kService, "aws4_request")
    }

    companion object {
        const val ALGORITHM = "AWS4-HMAC-SHA256"
        const val UNSIGNED_PAYLOAD = "UNSIGNED-PAYLOAD"
        /** SHA-256 of an empty body. */
        const val EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

        /** RFC 3986 percent-encoding as SigV4 wants it: only unreserved characters stay as is. */
        fun encode(s: String, keepSlash: Boolean = false): String {
            val out = StringBuilder()
            for (b in s.toByteArray(Charsets.UTF_8)) {
                val c = (b.toInt() and 0xFF).toChar()
                if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_' || c == '.' || c == '~' || (keepSlash && c == '/')) {
                    out.append(c)
                } else {
                    out.append('%').append(String.format(Locale.ROOT, "%02X", b.toInt() and 0xFF))
                }
            }
            return out.toString()
        }

        /** S3 paths are encoded once, with "/" kept as the separator. */
        fun encodePath(path: String): String = encode(path, keepSlash = true)

        fun canonicalQuery(q: Map<String, String>): String =
            q.entries.map { encode(it.key) to encode(it.value) }.sortedWith(compareBy({ it.first }, { it.second }))
                .joinToString("&") { "${it.first}=${it.second}" }

        fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

        fun hmac(key: ByteArray, data: String): ByteArray =
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(key, "HmacSHA256"))
                doFinal(data.toByteArray(Charsets.UTF_8))
            }

        fun hex(bytes: ByteArray): String = bytes.joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 0xFF) }
    }
}
