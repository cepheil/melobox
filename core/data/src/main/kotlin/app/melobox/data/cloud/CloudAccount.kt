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
import app.melobox.cloud.CollectionInvite
import app.melobox.cloud.DriveLink
import app.melobox.cloud.StorageLink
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
 * The connected collections, each one owner's storages (CollectionInvite): the phone's own and,
 * for family access, other people's. The first one is the phone's own; the others get a badge.
 * All of it is encrypted with [box]; if it can't be decrypted (new device, reinstall), the phone
 * reads as not connected and the user simply scans the QR again.
 *
 * Before collections the phone kept one bucket or drive; it reads as a collection of one, with
 * the code [CloudKeys.LEGACY] for both, and is written in the new form on the next change.
 */
class CloudAccountStore(private val store: DataStore<Preferences>, private val box: SecretBox) {

    constructor(context: Context) : this(context.applicationContext.credentialsDataStore, KeystoreSecretBox())

    val collections: Flow<List<CollectionInvite>> = store.data.map(::read)

    suspend fun current(): List<CollectionInvite> = collections.first()

    private fun read(p: Preferences): List<CollectionInvite> {
        p[COLLECTIONS]?.let { sealed ->
            val text = box.decrypt(sealed) ?: return emptyList()
            return text.split(SEPARATOR).mapNotNull(CollectionInvite::decode)
        }
        return listOfNotNull(legacy(p))
    }

    private fun legacy(p: Preferences): CollectionInvite? {
        val id = CloudKeys.LEGACY
        val link: StorageLink = p[DRIVE]?.let { sealed -> box.decrypt(sealed)?.let(DriveLink::decode)?.let { StorageLink.Drive(id, it) } }
            ?: run {
                val endpoint = p[ENDPOINT] ?: return null
                val bucket = p[BUCKET] ?: return null
                val access = p[ACCESS_KEY]?.let(box::decrypt) ?: return null
                val secret = p[SECRET_KEY]?.let(box::decrypt) ?: return null
                StorageLink.S3(id, R2Config(endpoint, bucket, access, secret))
            }
            ?: return null
        return CollectionInvite(id, null, id, listOf(link))
    }

    private suspend fun change(transform: (List<CollectionInvite>) -> List<CollectionInvite>) {
        store.edit { p ->
            val next = transform(read(p)).filter { it.storages.isNotEmpty() }
            p.clear() // also the keys from before collections
            if (next.isNotEmpty()) p[COLLECTIONS] = box.encrypt(next.joinToString(SEPARATOR) { it.encode() })
        }
    }

    /**
     * Adds a scanned QR. The same collection code updates that collection: its storages are
     * added or replaced (a OneDrive QR joins the rest), its name and main storage updated. A
     * bucket or drive account already in another collection moves here (it was connected
     * before under another code). Returns the storage codes that are gone.
     */
    suspend fun add(invite: CollectionInvite): Set<String> {
        val gone = HashSet<String>()
        change { list ->
            val places = invite.storages.mapTo(HashSet()) { it.place() }
            val others = list.filter { it.id != invite.id }.map { c ->
                val (moved, kept) = c.storages.partition { it.place() in places }
                gone += moved.map { it.id }
                c.copy(storages = kept, main = c.main?.takeIf { m -> kept.any { it.id == m } })
            }
            val old = list.firstOrNull { it.id == invite.id }
            val merged = if (old == null) invite else {
                val fresh = invite.storages.associateBy { it.id }
                val samePlace = invite.storages.map { it.place() }.toSet()
                val keep = old.storages.filter { it.id !in fresh && it.place() !in samePlace }
                gone += old.storages.filter { it.id !in fresh && it.place() in samePlace }.map { it.id }
                // A OneDrive-only QR carries no main: the collection keeps what it knew.
                CollectionInvite(invite.id, invite.name ?: old.name, invite.main ?: old.main, keep + invite.storages)
            }
            val at = list.indexOfFirst { it.id == invite.id }
            val result = others.toMutableList()
            if (at < 0) result += merged else result.add(at.coerceAtMost(result.size), merged)
            result
        }
        return gone
    }

    /** Forgets a collection; returns its storage codes. */
    suspend fun remove(collection: String): Set<String> {
        var gone = emptySet<String>()
        change { list ->
            gone = list.firstOrNull { it.id == collection }?.storages?.mapTo(HashSet()) { it.id }.orEmpty()
            list.filter { it.id != collection }
        }
        return gone
    }

    /** Microsoft sends a new refresh token on every renewal: the old one stops working soon. */
    suspend fun replaceRefreshToken(storage: String, token: String) {
        change { list ->
            list.map { c ->
                c.copy(storages = c.storages.map { s ->
                    val l = (s as? StorageLink.Drive)?.link as? DriveLink.OneDrive
                    if (s.id == storage && l != null) StorageLink.Drive(s.id, l.copy(refreshToken = token)) else s
                })
            }
        }
    }

    suspend fun clear() {
        store.edit { it.clear() }
    }

    /** The single connection of a phone from before collections (tests of the upgrade). */
    internal suspend fun saveLegacy(c: R2Config) {
        store.edit {
            it.clear()
            it[ENDPOINT] = c.endpoint
            it[BUCKET] = c.bucket
            it[ACCESS_KEY] = box.encrypt(c.accessKey)
            it[SECRET_KEY] = box.encrypt(c.secretKey)
        }
    }

    internal suspend fun saveLegacy(link: DriveLink) {
        store.edit {
            it.clear()
            it[DRIVE] = box.encrypt(link.encode())
        }
    }

    private companion object {
        val COLLECTIONS = stringPreferencesKey("collections")
        const val SEPARATOR = "\n\n"
        // Before collections.
        val ENDPOINT = stringPreferencesKey("endpoint")
        val BUCKET = stringPreferencesKey("bucket")
        val ACCESS_KEY = stringPreferencesKey("access_key")
        val SECRET_KEY = stringPreferencesKey("secret_key")
        val DRIVE = stringPreferencesKey("drive_link")
    }
}
