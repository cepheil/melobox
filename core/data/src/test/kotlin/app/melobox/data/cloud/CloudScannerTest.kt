package app.melobox.data.cloud

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.melobox.cloud.S3Object
import app.melobox.data.db.MeloboxDatabase
import app.melobox.data.db.inMemoryDatabase
import app.melobox.model.TrackSource
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudScannerTest {

    private class FakeBucket : CloudBucket {
        val files = LinkedHashMap<String, Pair<ByteArray, String>>() // key -> bytes, etag
        var reads = 0
        fun put(key: String, bytes: ByteArray, etag: String = "e1") { files[key] = bytes to etag }
        override suspend fun listAll() = files.map { (k, v) -> S3Object(k, v.first.size.toLong(), v.second, 1_000L) }
        override suspend fun getRange(key: String, start: Long, endInclusive: Long): ByteArray {
            reads++
            val b = files.getValue(key).first
            return b.copyOfRange(start.toInt(), minOf(b.size.toLong(), endInclusive + 1).toInt())
        }
    }

    private lateinit var db: MeloboxDatabase
    private lateinit var scanner: CloudScanner
    private lateinit var artDir: java.io.File
    private val bucket = FakeBucket()

    @Before
    fun setUp() {
        db = inMemoryDatabase()
        artDir = Files.createTempDirectory("art").toFile()
        scanner = CloudScanner(db, ArtworkStore(artDir, db.artworkDao()), now = { 42L })
    }

    @After
    fun tearDown() {
        db.close()
        artDir.deleteRecursively()
    }

    /** A minimal MP3: ID3v2.3 with the given text frames, then one MPEG frame. */
    private fun mp3(vararg frames: Pair<String, String>): ByteArray {
        val body = ByteArrayOutputStream()
        for ((id, text) in frames) {
            val data = byteArrayOf(3) + text.toByteArray(Charsets.UTF_8)
            body.write(id.toByteArray())
            body.write(byteArrayOf(0, 0, (data.size shr 8).toByte(), data.size.toByte(), 0, 0))
            body.write(data)
        }
        val tag = body.toByteArray()
        val n = tag.size
        val header = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, (n shr 21 and 0x7F).toByte(), (n shr 14 and 0x7F).toByte(), (n shr 7 and 0x7F).toByte(), (n and 0x7F).toByte())
        val frame = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0) + ByteArray(400)
        return header + tag + frame
    }

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 9, 9, 0xFF.toByte(), 0xD9.toByte())

    @Test
    fun firstScanReadsEverythingSecondScanReadsNothing() = runTest {
        bucket.put("Кино/Группа крови/01 - Группа крови.mp3", mp3("TIT2" to "Группа крови", "TPE1" to "Кино", "TALB" to "Группа крови", "TRCK" to "1"))
        bucket.put("Кино/Группа крови/02 - Закрой за мной дверь.mp3", mp3())
        bucket.put("Кино/Группа крови/cover.jpg", jpeg)
        bucket.put("notes/readme.mp3", "not really audio".toByteArray())
        bucket.put("notes/todo.txt", "x".toByteArray())

        val first = scanner.scan(bucket)
        assertEquals(3, first.audioObjects)
        assertEquals(2, first.read)
        assertEquals(1, first.unreadable)

        val tracks = db.trackDao().getCloudKeyed().associateBy { CloudKeys.key(it.cloudKey!!) }
        val tagged = tracks.getValue("Кино/Группа крови/01 - Группа крови.mp3")
        assertEquals(TrackSource.CLOUD, tagged.source)
        assertEquals("Группа крови", tagged.title)
        assertEquals("Кино", tagged.artist)
        assertNull(tagged.localUri)
        assertEquals(42L, tagged.dateAdded)
        // No tags at all: names come from the path, the cover from cover.jpg.
        val untagged = tracks.getValue("Кино/Группа крови/02 - Закрой за мной дверь.mp3")
        assertEquals("Закрой за мной дверь", untagged.title)
        assertEquals("Кино", untagged.artist)
        assertEquals("Группа крови", untagged.album)
        assertEquals(2, untagged.trackNumber)
        assertArrayEquals(jpeg, ArtworkStore(artDir, db.artworkDao()).file(untagged.artworkId!!).readBytes())
        assertEquals("artwork:${untagged.artworkId}", untagged.coverUri)

        // Both tracks form one album whose cover comes from the stored artwork.
        val album = db.trackDao().observeAlbums().first().single()
        assertEquals(2, album.trackCount)
        assertTrue(album.coverUri!!.startsWith("artwork:"))

        bucket.reads = 0
        val second = scanner.scan(bucket)
        assertEquals(0, second.read + second.unreadable)
        assertEquals(0, bucket.reads)
    }

    @Test
    fun changedObjectIsReadAgainAndKeepsItsTrackAndFavorite() = runTest {
        val key = "a/b/song.mp3"
        bucket.put(key, mp3("TIT2" to "Old"))
        scanner.scan(bucket)
        val id = db.trackDao().idByCloudKey(CloudKeys.of(CloudKeys.LEGACY, key))!!
        db.userDataDao().setFavorite(id, true, now = 1)

        bucket.put(key, mp3("TIT2" to "New"), etag = "e2")
        assertEquals(1, scanner.scan(bucket).read)

        val t = db.trackDao().get(id)!!
        assertEquals("New", t.title)
        assertTrue(db.userDataDao().get(id)!!.favorite)
        assertEquals(42L, t.dateAdded)
    }

    @Test
    fun removedObjectMakesTrackUnavailableAndReturningRevivesIt() = runTest {
        val key = "x/y/z.mp3"
        val bytes = mp3("TIT2" to "Z")
        bucket.put(key, bytes)
        scanner.scan(bucket)
        val id = db.trackDao().idByCloudKey(CloudKeys.of(CloudKeys.LEGACY, key))!!

        bucket.files.remove(key)
        assertEquals(1, scanner.scan(bucket).removed)
        assertFalse(db.trackDao().get(id)!!.available)

        bucket.put(key, bytes)
        scanner.scan(bucket)
        assertTrue(db.trackDao().get(id)!!.available)
        assertEquals(id, db.trackDao().idByCloudKey(CloudKeys.of(CloudKeys.LEGACY, key)))
    }

    @Test
    fun networkErrorAbortsTheScanWithoutMarkingFilesUnreadable() = runTest {
        val broken = object : CloudBucket {
            override suspend fun listAll() = listOf(S3Object("a.mp3", 1000, "e", 0))
            override suspend fun getRange(key: String, start: Long, endInclusive: Long): ByteArray = throw java.io.IOException("offline")
        }
        val result = runCatching { scanner.scan(broken) }
        assertTrue(result.exceptionOrNull() is java.io.IOException)
        assertTrue(scanner.state.value is CloudScanState.Failed)
        assertTrue(db.cloudObjectDao().getAll().isEmpty())
    }

    @Test
    fun namesFromPath() {
        assertEquals(PathNames("Track", "Artist", "Album", 3), PathNames.of("Music/Artist/Album/03. Track.flac"))
        assertEquals(PathNames("song name", null, null, null), PathNames.of("song_name.mp3"))
        assertEquals(PathNames("1999", null, "Prince", null), PathNames.of("Prince/1999.mp3"))
    }

    @Test
    fun aCopyInASecondStorageMakesNoSecondTrackAndAnotherCollectionDoes() = runTest {
        val second = FakeBucket()
        val mom = FakeBucket()
        for (b in listOf(bucket, second, mom)) b.put("Кино/01.mp3", mp3("TIT2" to "Кукушка"))
        second.put("Кино/02.mp3", mp3("TIT2" to "Звезда"))
        val r = scanner.scan(
            listOf(StoreToScan("r2main01", "mine", bucket), StoreToScan("b2second", "mine", second), StoreToScan("yd000001", "mom", mom)),
        )
        assertEquals(mapOf("mine" to 1), r.copies)
        assertEquals(
            setOf("r2main01/Кино/01.mp3", "b2second/Кино/02.mp3", "yd000001/Кино/01.mp3"),
            db.trackDao().getCloudKeyed().mapTo(HashSet()) { it.cloudKey },
        )
    }

    @Test
    fun aStorageThatFailsLeavesItsTracksAndTheOthersAreScanned() = runTest {
        bucket.put("a.mp3", mp3("TIT2" to "A"))
        scanner.scan(listOf(StoreToScan("one", "c", bucket)))
        val broken = object : CloudBucket {
            override suspend fun listAll(): List<S3Object> = throw java.io.IOException("offline")
            override suspend fun getRange(key: String, start: Long, endInclusive: Long) = throw java.io.IOException("offline")
        }
        val other = FakeBucket().apply { put("b.mp3", mp3("TIT2" to "B")) }
        val r = scanner.scan(listOf(StoreToScan("one", "c", broken), StoreToScan("two", "c", other)))
        assertEquals(setOf("one"), r.failed.keys)
        assertTrue(db.trackDao().getCloudKeyed().all { it.available })
        assertEquals(2, db.trackDao().getCloudKeyed().size)
    }

    @Test
    fun theSameFileInANewlyConnectedStorageKeepsTheOldTrack() = runTest {
        bucket.put("Кино/01.mp3", mp3("TIT2" to "Кукушка"))
        scanner.scan(bucket) // the phone's one storage from before collections
        val id = db.trackDao().idByCloudKey("legacy00/Кино/01.mp3")!!
        db.userDataDao().setFavorite(id, true, 1)

        scanner.scan(listOf(StoreToScan("r2main01", "mine", bucket)))
        val t = db.trackDao().getCloudKeyed().single()
        assertEquals(id, t.id)
        assertEquals("r2main01/Кино/01.mp3", t.cloudKey)
        assertTrue(db.userDataDao().get(id)!!.favorite)
    }
}
