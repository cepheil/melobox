package app.melobox.data.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.melobox.cloud.R2Config
import app.melobox.data.StoragePaths
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Encrypts small secrets. Android Keystore in the app; a fake in tests (Robolectric has no Keystore). */
interface SecretBox {
    fun encrypt(plain: String): String
    /** Null when the text can't be decrypted, e.g. the device key is gone after a reinstall. */
    fun decrypt(sealed: String): String?
}

/** AES-256-GCM with a non-exportable key in the Android Keystore. */
class KeystoreSecretBox(private val alias: String = "melobox_cloud_credentials") : SecretBox {

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    override fun decrypt(sealed: String): String? = runCatching {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        }
        String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}

// File name must stay in sync with StoragePaths.CREDENTIALS_DATASTORE_PATH (excluded from backup).
private val Context.credentialsDataStore: DataStore<Preferences> by preferencesDataStore(name = StoragePaths.CREDENTIALS_DATASTORE_NAME)

/**
 * The connected bucket. Endpoint and bucket are stored as is; the key and the secret are
 * encrypted with [box]. If they can't be decrypted (new device, reinstall), the account reads
 * as not connected and the user simply connects again.
 */
class CloudAccountStore(private val store: DataStore<Preferences>, private val box: SecretBox) {

    constructor(context: Context) : this(context.applicationContext.credentialsDataStore, KeystoreSecretBox())

    val config: Flow<R2Config?> = store.data.map { p ->
        val endpoint = p[ENDPOINT] ?: return@map null
        val bucket = p[BUCKET] ?: return@map null
        val access = p[ACCESS_KEY]?.let(box::decrypt) ?: return@map null
        val secret = p[SECRET_KEY]?.let(box::decrypt) ?: return@map null
        R2Config(endpoint, bucket, access, secret)
    }

    suspend fun current(): R2Config? = config.first()

    suspend fun save(c: R2Config) {
        store.edit {
            it[ENDPOINT] = c.endpoint
            it[BUCKET] = c.bucket
            it[ACCESS_KEY] = box.encrypt(c.accessKey)
            it[SECRET_KEY] = box.encrypt(c.secretKey)
        }
    }

    suspend fun clear() {
        store.edit { it.clear() }
    }

    private companion object {
        val ENDPOINT = stringPreferencesKey("endpoint")
        val BUCKET = stringPreferencesKey("bucket")
        val ACCESS_KEY = stringPreferencesKey("access_key")
        val SECRET_KEY = stringPreferencesKey("secret_key")
    }
}
