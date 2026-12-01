package app.melobox.data.cloud

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.melobox.cloud.R2Config
import java.io.File
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun savedAccountReadsBackAndSecretIsNotStoredInPlainText() = runTest(UnconfinedTestDispatcher()) {
        val file = File(tmp.root, "credentials.preferences_pb")
        val s = store(FakeBox(), file)
        s.save(config)
        assertEquals(config, s.current())
        assertFalse("secret must be encrypted on disk", file.readBytes().decodeToString().contains("TOPSECRET"))
    }

    @Test
    fun lostDeviceKeyMeansNotConnected() = runTest(UnconfinedTestDispatcher()) {
        val box = FakeBox()
        val s = store(box, File(tmp.root, "c.preferences_pb"))
        s.save(config)
        box.broken = true
        assertNull(s.current())
    }

    @Test
    fun clearForgetsTheAccount() = runTest(UnconfinedTestDispatcher()) {
        val s = store(FakeBox(), File(tmp.root, "d.preferences_pb"))
        s.save(config)
        s.clear()
        assertNull(s.current())
    }
}
