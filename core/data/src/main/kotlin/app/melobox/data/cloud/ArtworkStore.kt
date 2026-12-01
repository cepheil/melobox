package app.melobox.data.cloud

import app.melobox.cloud.tags.Picture
import app.melobox.data.db.ArtworkDao
import app.melobox.data.db.ArtworkEntity
import java.io.File
import java.security.MessageDigest

/**
 * Cover images kept by the app (never written into audio files). Identical images, e.g. the
 * same cover in every track of an album, are stored once: rows are unique by content hash.
 */
class ArtworkStore(private val dir: File, private val dao: ArtworkDao) {

    fun file(id: Long) = File(dir, id.toString())

    /** Returns the artwork id, or null if [picture] is empty or too big to be a cover. */
    suspend fun save(picture: Picture): Long? {
        if (picture.data.isEmpty() || picture.data.size > MAX_BYTES) return null
        val hash = MessageDigest.getInstance("SHA-256").digest(picture.data).joinToString("") { "%02x".format(it) }
        val id = dao.byHash(hash)?.id
            ?: dao.insert(ArtworkEntity(hash = hash, mimeType = picture.mime)).takeIf { it > 0 }
            ?: dao.byHash(hash)?.id
            ?: return null
        val f = file(id)
        if (!f.exists()) {
            dir.mkdirs()
            // Write then rename, so a reader never sees half a file.
            val tmp = File(dir, "$id.tmp")
            tmp.writeBytes(picture.data)
            tmp.renameTo(f)
        }
        return id
    }

    companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
    }
}
