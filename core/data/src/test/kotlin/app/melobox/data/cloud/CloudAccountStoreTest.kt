package app.melobox.data.cloud

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.melobox.cloud.CollectionInvite
import app.melobox.cloud.DriveLink
import app.melobox.cloud.StorageLink
import app.melobox.cloud.R2Config
import java.io.File
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudAccountStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** Reversible stand-in for the Keystore; "broken" simulates a lost device key. */
    private class FakeBox(var broken: Boolean = false) : SecretBox {
        override fun encrypt(plain: String) = "enc:" + plain.reversed()
        override fun decrypt(sealed: String) = if (broken) null else sealed.removePrefix("enc:").reversed()
    }

    private val config = R2Config("https://acc.r2.cloudflarestorage.com", "music", "AKID", "TOPSECRET")

    private fun TestScope.store(box: SecretBox, file: File) =
        CloudAccountStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { file }, box)

    private fun s3(id: String, bucket: String = "music") = StorageLink.S3(id, config.copy(bucket = bucket))
    private val mine = CollectionInvite("mine0001", "My music", "r2main01", listOf(s3("r2main01"), s3("b2second", "music-2")))

    @Test
    fun collectionsReadBackAndSecretsAreNotStoredInPlainText() = runTest(UnconfinedTestDispatcher()) {
        val file = File(tmp.root, "credentials.preferences_pb")
        val s = store(FakeBox(), file)
        s.add(mine)
        val mom = CollectionInvite("mom00001", "Mom", null, listOf(StorageLink.Drive("yd000001", DriveLink.YandexDisk("TOKEN", 1, "mom"))))
        s.add(mom)
        assertEquals(listOf(mine, mom), s.current())
        val disk = file.readBytes().decodeToString()
        assertFalse("secrets must be encrypted on disk", "TOPSECRET" in disk || "TOKEN" in disk)
    }

    @Test
    fun lostDeviceKeyMeansNotConnected() = runTest(UnconfinedTestDispatcher()) {
        val box = FakeBox()
        val s = store(box, File(tmp.root, "c.preferences_pb"))
        s.add(mine)
        box.broken = true
        assertEquals(emptyList<CollectionInvite>(), s.current())
    }

    @Test
    fun removeAndClearForget() = runTest(UnconfinedTestDispatcher()) {
        val s = store(FakeBox(), File(tmp.root, "d.preferences_pb"))
        s.add(mine)
        assertEquals(setOf("r2main01", "b2second"), s.remove("mine0001"))
        assertEquals(emptyList<CollectionInvite>(), s.current())
        s.add(mine)
        s.clear()
        assertEquals(emptyList<CollectionInvite>(), s.current())
    }

    @Test
    fun theSingleConnectionFromBeforeReadsAsALegacyCollection() = runTest(UnconfinedTestDispatcher()) {
        val s = store(FakeBox(), File(tmp.root, "e.preferences_pb"))
        s.saveLegacy(config)
        val legacy = s.current().single()
        assertEquals(CloudKeys.LEGACY, legacy.id)
        assertEquals(StorageLink.S3(CloudKeys.LEGACY, config), legacy.storages.single())
        // The same bucket in a collection QR moves there; the legacy collection is gone.
        assertEquals(setOf(CloudKeys.LEGACY), s.add(mine))
        assertEquals(listOf(mine), s.current())
    }

    @Test
    fun aSecondQrOfTheSameCollectionJoinsItAndMicrosoftsNewTokenIsKept() = runTest(UnconfinedTestDispatcher()) {
        val s = store(FakeBox(), File(tmp.root, "f.preferences_pb"))
        s.add(mine)
        val od = StorageLink.Drive("od000001", DriveLink.OneDrive("REFRESH1", "client", "me"))
        s.add(CollectionInvite("mine0001", null, null, listOf(od)))
        val c = s.current().single()
        assertEquals("My music", c.name)
        assertEquals("r2main01", c.main)
        assertEquals(listOf("r2main01", "b2second", "od000001"), c.storages.map { it.id })
        s.replaceRefreshToken("od000001", "REFRESH2")
        assertEquals("REFRESH2", ((s.current().single().storages.last() as StorageLink.Drive).link as DriveLink.OneDrive).refreshToken)
    }

    @Test
    fun aDriveSavedBeforeCollectionsStillReads() = runTest(UnconfinedTestDispatcher()) {
        val s = store(FakeBox(), File(tmp.root, "g.preferences_pb"))
        val link = DriveLink.YandexDisk("T", 1, "me")
        s.saveLegacy(link)
        assertEquals(StorageLink.Drive(CloudKeys.LEGACY, link), s.current().single().storages.single())
    }
}
