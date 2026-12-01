package app.melobox.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.documentfile.provider.DocumentFile
import app.melobox.data.StoragePaths
import app.melobox.data.db.MeloboxDatabase
import app.melobox.data.db.TrackEntity
import app.melobox.model.TrackSource
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Context.storageDataStore: DataStore<Preferences> by preferencesDataStore(name = "storage")

/** One place downloads can live: the app's own folder on the phone storage or an SD card. */
data class MusicVolume(
    /** "primary" for the built-in storage, the volume UUID for a card. */
    val id: String,
    val label: String,
    val removable: Boolean,
    /** `<app external files>/music` on this volume. */
    val dir: File,
    val freeBytes: Long,
    val totalBytes: Long,
    /** What our downloads take there. */
    val ourBytes: Long,
)

/** The user's own folder (SAF): survives uninstalling, visible to other players. */
data class SafFolder(
    val treeUri: Uri,
    /** "Music/Melobox/": the folder relative to its volume, as MediaStore reports it. */
    val relativePath: String,
    /** The volume it is on ("primary" or a card UUID), for the free-space numbers. */
    val volumeId: String,
)

/** Where new downloads go. */
sealed interface DownloadTarget {
    data class Dir(val dir: File) : DownloadTarget
    data class Saf(val root: DocumentFile, val folder: SafFolder) : DownloadTarget
}

/**
 * Where downloaded music lives, and what to do when a card goes away. In app folders files are
 * named by track id (`<id>.<ext>`); in the user's own folder they are laid out for people and
 * other players (`Artist/Album/01 Title.opus`). A track's `local_uri` is `file://` or `content://`.
 */
class MusicStorage(private val context: Context, private val db: MeloboxDatabase, private val scope: CoroutineScope) {
    private val store = context.applicationContext.storageDataStore
    private val resolver get() = context.contentResolver

    /** Selected volume id: "primary", a card UUID, or [SAF]. */
    val selectedId: StateFlow<String> = store.data.map { it[VOLUME] ?: PRIMARY }
        .stateIn(scope, SharingStarted.Eagerly, PRIMARY)

    val safFolder: StateFlow<SafFolder?> = store.data.map { p -> p[SAF_TREE]?.let { safFolderOf(it.toUri()) } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private val _missing = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * Downloaded tracks whose file is not there now (card removed, file deleted by hand). They
     * stay in the library and play from the cloud meanwhile; see [refreshMissing].
     */
    val missing: StateFlow<Set<Long>> = _missing.asStateFlow()

    suspend fun select(id: String) {
        store.edit { it[VOLUME] = id }
    }

    /**
     * Takes the folder the user picked: keeps access across restarts, creates our "Melobox"
     * subfolder in it (so our files never mix with theirs) and selects it.
     */
    suspend fun setSafTree(tree: Uri) = withContext(Dispatchers.IO) {
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val old = store.data.first()[SAF_TREE]?.toUri()
        if (old != null && old != tree) runCatching { resolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        val picked = DocumentFile.fromTreeUri(context, tree) ?: throw IOException("folder not accessible")
        // Picking the Melobox folder itself (e.g. after a reinstall) uses it as is.
        if (picked.name != SAF_SUBDIR && picked.findFile(SAF_SUBDIR) == null) picked.createDirectory(SAF_SUBDIR) ?: throw IOException("cannot create $SAF_SUBDIR")
        store.edit { it[SAF_TREE] = tree.toString(); it[VOLUME] = SAF }
    }

    private fun safFolderOf(tree: Uri): SafFolder? = runCatching {
        val docId = DocumentsContract.getTreeDocumentId(tree) // "primary:Music" or "6EF7-B802:Music"
        val volume = docId.substringBefore(':')
        val path = docId.substringAfter(':', "").trim('/')
        val rel = if (path.substringAfterLast('/') == SAF_SUBDIR) "$path/" else listOf(path, SAF_SUBDIR).filter { it.isNotEmpty() }.joinToString("/") + "/"
        SafFolder(tree, rel, if (volume == "primary") PRIMARY else volume)
    }.getOrNull()

    private fun safRoot(f: SafFolder): DocumentFile? {
        val picked = DocumentFile.fromTreeUri(context, f.treeUri) ?: return null
        if (!picked.canWrite()) return null
        return if (picked.name == SAF_SUBDIR) picked else picked.findFile(SAF_SUBDIR)
    }

    /** Mounted volumes with their numbers; computed on a background thread. */
    suspend fun volumes(): List<MusicVolume> = withContext(Dispatchers.IO) {
        val sm = context.getSystemService(StorageManager::class.java)
        context.getExternalFilesDirs(null).filterNotNull().mapNotNull { base ->
            if (Environment.getExternalStorageState(base) != Environment.MEDIA_MOUNTED) return@mapNotNull null
            val sv = sm?.getStorageVolume(base)
            val id = when {
                sv == null || sv.isPrimary -> PRIMARY
                else -> sv.uuid ?: base.path
            }
            val dir = File(base, StoragePaths.MUSIC_DIR)
            MusicVolume(
                id = id,
                label = sv?.getDescription(context) ?: base.path,
                removable = sv?.isRemovable ?: false,
                dir = dir,
                freeBytes = allocatable(base),
                totalBytes = base.totalSpace,
                ourBytes = dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L,
            )
        }
    }

    /**
     * Where new downloads go, or null when that place is not available now (card out, folder
     * permission revoked). Before anything was chosen: the phone storage.
     */
    suspend fun downloadTarget(): DownloadTarget? = withContext(Dispatchers.IO) {
        val id = store.data.first()[VOLUME] ?: PRIMARY
        if (id == SAF) {
            val f = safFolder.value ?: store.data.first()[SAF_TREE]?.let { safFolderOf(it.toUri()) } ?: return@withContext null
            return@withContext safRoot(f)?.let { DownloadTarget.Saf(it, f) }
        }
        val v = volumes().firstOrNull { it.id == id }
        val dir = v?.dir ?: if (id == PRIMARY) File(context.filesDir, StoragePaths.MUSIC_DIR) else return@withContext null
        DownloadTarget.Dir(dir.apply { mkdirs() })
    }

    /** Local work folder for downloads into the user's folder: SAF writes go in one copy at the end. */
    fun stagingDir(): File =
        File(File(context.getExternalFilesDir(null) ?: context.filesDir, StoragePaths.MUSIC_DIR), STAGING).apply { mkdirs() }

    /** Every app music folder we may have written to (plus staging). */
    suspend fun allDirs(): List<File> = volumes().map { it.dir } + File(context.filesDir, StoragePaths.MUSIC_DIR) + stagingDir()

    /** Bytes we may still write there, counting cache the system would clear for us. */
    fun allocatable(path: File): Long {
        val sm = context.getSystemService(StorageManager::class.java) ?: return path.freeSpace
        return runCatching { sm.getAllocatableBytes(sm.getUuidForPath(path)) }.getOrDefault(path.freeSpace)
    }

    /** Free/total of the volume the user's folder is on, if it is mounted. */
    suspend fun safSpace(f: SafFolder): Pair<Long, Long>? = volumes().firstOrNull { it.id == f.volumeId }?.let { it.freeBytes to it.totalBytes }

    // ---------- Files by URI (file:// or content://) ----------

    fun exists(uri: String): Boolean = when {
        uri.startsWith("file:") -> fileOf(uri)?.exists() == true
        uri.startsWith("content:") -> runCatching { DocumentFile.fromSingleUri(context, uri.toUri())?.exists() == true }.getOrDefault(false)
        else -> false
    }

    fun length(uri: String): Long = when {
        uri.startsWith("file:") -> fileOf(uri)?.length() ?: -1
        else -> runCatching { DocumentFile.fromSingleUri(context, uri.toUri())?.length() ?: -1 }.getOrDefault(-1)
    }

    fun delete(uri: String): Boolean = when {
        uri.startsWith("file:") -> fileOf(uri)?.delete() == true
        else -> runCatching { DocumentsContract.deleteDocument(resolver, uri.toUri()) }.getOrDefault(false)
    }

    fun openInput(uri: String): InputStream = when {
        uri.startsWith("file:") -> fileOf(uri)?.inputStream() ?: throw IOException("bad uri")
        else -> resolver.openInputStream(uri.toUri()) ?: throw IOException("cannot open $uri")
    }

    /** Overwrites the file at [uri] with [bytes] (used to rewrite tags in place). */
    fun write(uri: String, bytes: ByteArray) {
        if (uri.startsWith("file:")) {
            fileOf(uri)!!.writeBytes(bytes)
        } else {
            (resolver.openOutputStream(uri.toUri(), "wt") ?: throw IOException("cannot write $uri")).use { it.write(bytes) }
        }
    }

    /** Is [uri] inside [target]? Used by the mover to skip what is already there. */
    fun isIn(uri: String, target: DownloadTarget): Boolean = when (target) {
        is DownloadTarget.Dir -> uri.startsWith("file:") && fileOf(uri)?.canonicalFile?.parentFile == target.dir.canonicalFile
        is DownloadTarget.Saf -> uri.startsWith("content:") && runCatching {
            DocumentsContract.getDocumentId(uri.toUri()).startsWith(DocumentsContract.getDocumentId(target.root.uri) + "/")
        }.getOrDefault(false)
    }

    /**
     * Copies [file] into the user's folder as `Artist/Album/NN Title.ext`, replacing a file of the
     * same name, and returns its content URI.
     */
    fun placeInSaf(root: DocumentFile, t: TrackEntity, file: File, ext: String): Uri {
        val artist = safeName(t.albumArtist ?: t.artist ?: UNKNOWN)
        val album = safeName(t.album ?: UNKNOWN)
        var dir = root
        for (part in listOf(artist, album)) dir = dir.findFile(part)?.takeIf { it.isDirectory } ?: dir.createDirectory(part) ?: throw IOException("cannot create $part")
        val number = t.trackNumber?.let { "%02d ".format(it) }.orEmpty()
        val name = safeName("$number${t.title}") + ".$ext"
        dir.findFile(name)?.delete()
        // octet-stream: providers append their own extension for known MIME types.
        val doc = dir.createFile("application/octet-stream", name) ?: throw IOException("cannot create $name")
        (resolver.openOutputStream(doc.uri, "w") ?: throw IOException("cannot write $name")).use { out ->
            file.inputStream().use { it.copyTo(out, 256 * 1024) }
        }
        if (doc.length() != file.length()) { doc.delete(); throw IOException("copy of $name is incomplete") }
        return doc.uri
    }

    /** Re-checks which downloaded files are missing; call on start and when storage changes. */
    fun refreshMissing() {
        scope.launch(Dispatchers.IO) {
            val gone = db.trackDao().getBySource(TrackSource.DOWNLOADED)
                .filter { t -> t.localUri?.let { !exists(it) } ?: true }
                .mapTo(HashSet()) { it.id }
            _missing.value = gone
        }
    }

    companion object {
        const val PRIMARY = "primary"
        const val SAF = "saf"
        const val SAF_SUBDIR = "Melobox"
        private const val STAGING = ".staging"
        private const val UNKNOWN = "Unknown"
        private val VOLUME = stringPreferencesKey("volume")
        private val SAF_TREE = stringPreferencesKey("saf_tree")
        private val BAD_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]")

        /** "opus", "flac", …: from the file name in a file:// URI or the document id of a content:// one. */
        fun extensionOf(uri: String): String {
            val name = if (uri.startsWith("file:")) fileOf(uri)?.name.orEmpty()
            else runCatching { DocumentsContract.getDocumentId(uri.toUri()) }.getOrDefault(uri)
            return name.substringAfterLast('/').substringAfterLast('.', "audio").lowercase()
        }

        fun fileOf(uri: String): File? =
            if (uri.startsWith("file:")) uri.toUri().path?.let(::File) else null

        /** A file or folder name that FAT/exFAT cards accept: no reserved characters, not too long. */
        fun safeName(s: String): String = s.replace(BAD_CHARS, "_").trim().trimEnd('.').take(100).ifEmpty { "_" }
    }
}
