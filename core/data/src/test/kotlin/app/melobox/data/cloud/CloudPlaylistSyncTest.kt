package app.melobox.data.cloud

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.melobox.cloud.CloudCollection
import app.melobox.cloud.S3Exception
import app.melobox.cloud.S3Object
import app.melobox.data.db.MeloboxDatabase
import app.melobox.data.db.TrackEntity
import app.melobox.data.db.inMemoryDatabase
import app.melobox.model.TrackSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudPlaylistSyncTest {

    private class FakeBucket : CloudBucket {
        var collection: ByteArray? = null
        override suspend fun listAll() = emptyList<S3Object>()
        override suspend fun getRange(key: String, start: Long, endInclusive: Long): ByteArray {
            check(key == CloudCollection.KEY)
            return collection ?: throw S3Exception(404, "NoSuchKey", key)
        }
    }

    private lateinit var db: MeloboxDatabase
    private lateinit var sync: CloudPlaylistSync
    private val bucket = FakeBucket()

    @Before
    fun setUp() {
        db = inMemoryDatabase()
        sync = CloudPlaylistSync(db)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun cloudTrack(path: String, title: String, available: Boolean = true, store: String = CloudKeys.LEGACY): Long {
        val key = CloudKeys.of(store, path)
        db.trackDao().upsert(listOf(TrackEntity(source = TrackSource.CLOUD, cloudKey = key, title = title, durationMs = 1000, dateAdded = 0, dateModified = 0, available = available)))
        return db.trackDao().idByCloudKey(key)!!
    }

    @Test
    fun theSharedSampleBecomesReadOnlyPlaylistsWithMissingSongsKept() = runTest {
        val paranoid = cloudTrack("Music/Radiohead/OK Computer/02 Paranoid Android.mp3", "Paranoid Android")
        bucket.collection = java.io.File("../../testdata/collection-v1.json").readBytes()

        assertEquals(CloudPlaylistSync.Result.Read(2), sync.sync(bucket))

        val lists = db.cloudPlaylistDao().observePlaylists().first()
        assertEquals(listOf("Liked Songs", "Лето 2025"), lists.map { it.name })
        // "Группа крови" has a key, but the scan hasn't found the file: missing too.
        assertEquals(listOf(1, 3), lists.map { it.trackCount })
        assertEquals(listOf(1, 2), lists.map { it.missing })

        val items = db.cloudPlaylistDao().observeItems(lists[1].id).first()
        assertEquals(listOf("Paranoid Android - Remastered", "Glory Box", "Demo & Song"), items.map { it.item.title })
        assertEquals(paranoid, items[0].track?.id)
        assertNull(items[1].track)
        assertEquals(187_000L, items[2].item.durationMs)
    }

    @Test
    fun aRefreshKeepsPlaylistIdsAndDropsWhatLeftTheCloud() = runTest {
        cloudTrack("a.mp3", "A")
        bucket.collection = """{"format":1,"playlists":[
            {"id":"p1","name":"One","source":"melobox","tracks":[{"artist":"X","title":"A","key":"a.mp3"}]},
            {"id":"p2","name":"Two","source":"spotify","tracks":[]}]}""".toByteArray()
        sync.sync(bucket)
        val before = db.cloudPlaylistDao().observePlaylists().first().associate { it.name to it.id }

        bucket.collection = """{"format":1,"playlists":[
            {"id":"p1","name":"One renamed","source":"melobox","tracks":[{"title":"B"},{"title":"A","key":"a.mp3"}]}]}""".toByteArray()
        sync.sync(bucket)
        val after = db.cloudPlaylistDao().observePlaylists().first()
        assertEquals(listOf("One renamed"), after.map { it.name })
        assertEquals(before["One"], after.single().id)
        assertEquals(listOf("B", "A"), db.cloudPlaylistDao().observeItems(after.single().id).first().map { it.item.title })
        assertEquals(1, after.single().missing)
    }

    @Test
    fun aNewerOrBrokenFileKeepsWhatThePhoneHasAndNoFileClearsIt() = runTest {
        bucket.collection = """{"format":1,"playlists":[{"id":"p1","name":"One","source":"m","tracks":[]}]}""".toByteArray()
        sync.sync(bucket)

        bucket.collection = """{"format":9,"playlists":[]}""".toByteArray()
        assertEquals(CloudPlaylistSync.Result.Skipped, sync.sync(bucket))
        bucket.collection = """{"format":1,"playl""".toByteArray()
        assertEquals(CloudPlaylistSync.Result.Skipped, sync.sync(bucket))
        assertEquals(1, db.cloudPlaylistDao().observePlaylists().first().size)

        bucket.collection = null
        assertEquals(CloudPlaylistSync.Result.Read(0), sync.sync(bucket))
        assertEquals(0, db.cloudPlaylistDao().observePlaylists().first().size)
    }

    @Test
    fun anUnavailableTrackCountsAsMissing() = runTest {
        cloudTrack("gone.mp3", "Gone", available = false)
        bucket.collection = """{"format":1,"playlists":[{"id":"p","name":"P","source":"m","tracks":[{"title":"Gone","key":"gone.mp3"}]}]}""".toByteArray()
        sync.sync(bucket)
        assertEquals(1, db.cloudPlaylistDao().observePlaylists().first().single().missing)
    }

    @Test
    fun aSongIsFoundInItsStorageOrInACopyAndCollectionsKeepTheirOwnPlaylists() = runTest {
        val inB2 = cloudTrack("Music/Radiohead/OK Computer/02 Paranoid Android.mp3", "Paranoid Android", store = "r2main01")
        bucket.collection = java.io.File("../../testdata/collection-v1.json").readBytes()
        sync.sync("mine", bucket, listOf("r2main01", "b2second"))
        // The song says b2second, but the file is known in r2main01 (a copy): it plays from there.
        val summer = db.cloudPlaylistDao().observePlaylists().first().single { it.name == "Лето 2025" }
        assertEquals(inB2, db.cloudPlaylistDao().observeItems(summer.id).first().first().track?.id)

        bucket.collection = """{"format":1,"playlists":[{"id":"spotify::Liked","name":"Mom's","source":"spotify","tracks":[]}]}""".toByteArray()
        sync.sync("mom", bucket, listOf("yd000001"))
        val all = db.cloudPlaylistDao().observePlaylists().first()
        assertEquals(3, all.size)
        assertEquals(setOf("mine", "mom"), all.mapTo(HashSet()) { it.collection })
        db.cloudPlaylistDao().clear("mom")
        assertEquals(2, db.cloudPlaylistDao().observePlaylists().first().size)
        db.cloudPlaylistDao().keepOnly(listOf("other"))
        assertEquals(0, db.cloudPlaylistDao().observePlaylists().first().size)
    }
}
