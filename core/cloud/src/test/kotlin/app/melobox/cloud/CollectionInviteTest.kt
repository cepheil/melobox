package app.melobox.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionInviteTest {

    @Test
    fun decodesAndEncodesTheSharedVectors() {
        val vectors = Json.obj(java.io.File("../../testdata/collection-invites.json").readText()).list("vectors")
        assertTrue(vectors.size >= 2)
        for (v in vectors) {
            val encoded = v.str("encoded")!!
            val c = CollectionInvite.decode(encoded)!!
            assertEquals(v.str("id"), c.id)
            assertEquals(v.str("name"), c.name)
            assertEquals(v.str("main"), c.main)
            val storages = v.list("storages")
            assertEquals(storages.map { it.str("id") }, c.storages.map { it.id })
            assertEquals(storages.map { it.str("text") }, c.storages.map { it.text() })
            assertEquals(encoded, c.encode())
        }
    }

    @Test
    fun readsAnOldSingleStorageQrAsACollectionOfOne() {
        val text = "melobox:r2?v=1&e=0123456789abcdef0123456789abcdef&b=music&k=fedcba9876543210fedcba9876543210" +
            "&s=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaabbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb&n=Mom"
        val c = CollectionInvite.decode(text)!!
        assertEquals("Mom", c.name)
        assertEquals(1, c.storages.size)
        assertEquals(c.id, c.storages[0].id)
        assertEquals(c.id, c.main)
        // Scanning it again finds the same collection; another bucket is another one.
        assertEquals(c.id, CollectionInvite.decode(text.replace("&n=Mom", ""))!!.id)
        assertNotEquals(c.id, CollectionInvite.decode(text.replace("b=music", "b=other"))!!.id)

        val drive = CollectionInvite.decode("melobox:yadisk?v=1&t=T&x=1&a=me&n=Dad")!!
        assertEquals("Dad", drive.name)
        assertNull((drive.storages[0] as StorageLink.Drive).link.name)
    }

    @Test
    fun rejectsBrokenOrNewer() {
        assertNull(CollectionInvite.decode("melobox:collection?v=2&c=x\nmelobox:yadisk?v=1&t=T&a=me&i=a"))
        assertNull(CollectionInvite.decode("melobox:collection?v=1&c=x")) // no storages
        assertNull(CollectionInvite.decode("melobox:collection?v=1&c=x\nmelobox:yadisk?v=1&t=T&a=me")) // no code
        assertNull(CollectionInvite.decode("melobox:collection?v=1&c=x\nhttps://example.org&i=a"))
        assertNull(CollectionInvite.decode("hello"))
        assertTrue(CollectionInvite.looksLikeInvite("melobox:collection?v=1"))
    }

    @Test
    fun theSameBucketIsTheSamePlace() {
        val a = StorageLink.S3("a", R2Config("https://s3.example.com/", "b", "k1", "s1"))
        val b = StorageLink.S3("b", R2Config("https://S3.example.com", "b", "k2", "s2"))
        assertEquals(a.place(), b.place())
    }

    @Test
    fun doesNotPrintSecrets() {
        val c = CollectionInvite.decode("melobox:yadisk?v=1&t=SECRETTOKEN&x=1&a=me")!!
        assertTrue("SECRETTOKEN" !in c.toString())
    }
}
