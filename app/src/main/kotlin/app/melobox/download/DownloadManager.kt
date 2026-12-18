package app.melobox.download

import android.content.Context
import android.net.Uri
import android.os.storage.StorageManager
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import app.melobox.player.CloudSource
import app.melobox.transcode.AlbumLoudness
import app.melobox.transcode.Loudness
import app.melobox.transcode.OpusTagEditor
import app.melobox.transcode.Transcoder
import kotlinx.coroutines.CancellationException
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.melobox.CloudLibrary
import app.melobox.storage.DownloadTarget
import app.melobox.storage.MusicStorage
import app.melobox.data.StoragePaths
import app.melobox.data.db.DownloadState
import app.melobox.data.db.DownloadTaskEntity
import app.melobox.data.db.MeloboxDatabase
import app.melobox.data.db.TrackEntity
import app.melobox.model.TrackSource
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private val Context.downloadDataStore: DataStore<Preferences> by preferencesDataStore(name = "downloads")

/** When downloads may run. Wi-Fi only by default: FLAC albums are hundreds of megabytes. */
class DownloadSettings(context: Context) {
    private val store = context.applicationContext.downloadDataStore

    val wifiOnly: Flow<Boolean> = store.data.map { it[WIFI_ONLY] ?: true }

    /** Opus kbps for lossless sources (128 / 160 / 192), or 0 to keep the original. */
    val quality: Flow<Int> = store.data.map { it[QUALITY] ?: DEFAULT_QUALITY }

    suspend fun setWifiOnly(value: Boolean) {
        store.edit { it[WIFI_ONLY] = value }
    }

    val chargingOnly: Flow<Boolean> = store.data.map { it[CHARGING_ONLY] ?: false }

    /** The whole queue on hold until the user resumes it. */
    val paused: Flow<Boolean> = store.data.map { it[PAUSED] ?: false }

    suspend fun setChargingOnly(value: Boolean) {
        store.edit { it[CHARGING_ONLY] = value }
    }

    suspend fun setPaused(value: Boolean) {
        store.edit { it[PAUSED] = value }
    }

    /** The "save space?" question is asked before the first download only. */
    val qualityChosen: Flow<Boolean> = store.data.map { it[QUALITY_CHOSEN] ?: false }

    suspend fun setQuality(value: Int) {
        store.edit { it[QUALITY] = value; it[QUALITY_CHOSEN] = true }
    }

    companion object {
        const val DEFAULT_QUALITY = 160
        val QUALITIES = listOf(128, 160, 192, 0)
        private val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        private val QUALITY = intPreferencesKey("quality")
        private val QUALITY_CHOSEN = booleanPreferencesKey("quality_chosen")
        private val CHARGING_ONLY = booleanPreferencesKey("charging_only")
        private val PAUSED = booleanPreferencesKey("paused")
    }
}

/**
 * The running item, kept in memory (not written per chunk): bytes while downloading, then the
 * share converted while transcoding.
 */
data class DownloadProgress(val trackId: Long, val done: Long, val total: Long, val transcoding: Boolean = false)

/**
 * The download queue: cloud tracks become files in app storage. Lossless sources (FLAC, ALAC,
 * WAV) are transcoded to Opus at the chosen quality; lossy ones (MP3, AAC, Ogg) are kept as
 * they are, since re-encoding would lose quality for little space. A finished track is the
 * same library row, so likes and playlists stay; it becomes [TrackSource.DOWNLOADED].
 */
class DownloadManager(
    private val context: Context,
    private val db: MeloboxDatabase,
    private val cloud: CloudLibrary,
    private val storage: MusicStorage,
    val settings: DownloadSettings,
    scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.downloadDao()
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }

    private val _progress = MutableStateFlow<DownloadProgress?>(null)
    val progress: StateFlow<DownloadProgress?> = _progress.asStateFlow()

    val queue = dao.observeQueue()
    val history = dao.observeHistory()
    private val transcoder by lazy { Transcoder(context) }

    /** Tracks that are queued, running or failed: menus offer "Cancel" for them. */
    val queuedIds: StateFlow<Set<Long>> = dao.observeIds().map { it.toHashSet() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    val wifiOnly: StateFlow<Boolean?> = settings.wifiOnly.stateIn(scope, SharingStarted.Eagerly, null)
    val quality: StateFlow<Int?> = settings.quality.stateIn(scope, SharingStarted.Eagerly, null)
    val chargingOnly: StateFlow<Boolean?> = settings.chargingOnly.stateIn(scope, SharingStarted.Eagerly, null)
    val paused: StateFlow<Boolean?> = settings.paused.stateIn(scope, SharingStarted.Eagerly, null)

    /** Cancelled while running: the worker checks this between chunks. */
    private val cancelled = ConcurrentHashMap.newKeySet<Long>()

    init {
        // Pick up a queue left over from the last run (the worker may have been killed).
        scope.launch { if (dao.pendingCount() > 0) schedule() }
    }

    /**
     * Queues the cloud tracks among [tracks] at [quality] (null: the default from settings);
     * returns how many were added.
     */
    suspend fun enqueue(tracks: List<TrackEntity>, quality: Int? = null): Int {
        val todo = tracks.filter { (it.source == TrackSource.CLOUD && it.cloudKey != null || it.source == TrackSource.CATALOG) && it.available }
        if (todo.isEmpty()) return 0
        val q = quality ?: settings.quality.first()
        val at = now()
        todo.forEach { cancelled.remove(it.id) }
        todo.map { it.id }.chunked(SQL_CHUNK).forEach { dao.deleteDone(it) }
        // Catalog files are kept as the catalog gives them (MP3 or FLAC, as the user chose).
        dao.insert(todo.mapIndexed { i, t ->
            DownloadTaskEntity(t.id, DownloadState.QUEUED, bytesTotal = t.sizeBytes ?: 0, addedAt = at + i, quality = if (t.source == TrackSource.CATALOG) 0 else q)
        })
        schedule()
        return todo.size
    }

    suspend fun setQuality(value: Int) = settings.setQuality(value)

    suspend fun clearHistory() = dao.clearHistory()

    suspend fun cancel(trackIds: Collection<Long>) {
        cancelled += trackIds
        trackIds.toList().chunked(SQL_CHUNK).forEach { dao.cancel(it) }
        withContext(Dispatchers.IO) {
            val dirs = storage.allDirs()
            trackIds.forEach { id -> dirs.forEach { d -> partFile(d, id).delete(); opusTmp(d, id).delete() } }
        }
    }

    /** Deletes the files; the tracks stream from the cloud again (or become unavailable if gone there). */
    suspend fun remove(tracks: List<TrackEntity>) {
        val downloaded = tracks.filter { it.source == TrackSource.DOWNLOADED }
        if (downloaded.isEmpty()) return
        withContext(Dispatchers.IO) { downloaded.forEach { t -> t.localUri?.let(storage::delete) } }
        downloaded.map { it.id }.chunked(SQL_CHUNK).forEach { db.trackDao().markNotDownloaded(it) }
    }

    suspend fun retryFailed() {
        dao.retryFailed()
        schedule()
    }

    suspend fun setWifiOnly(value: Boolean) {
        settings.setWifiOnly(value)
        // Re-enqueue with the new network condition; a running download resumes where it was.
        schedule(restart = true)
    }

    suspend fun setChargingOnly(value: Boolean) {
        settings.setChargingOnly(value)
        schedule(restart = true)
    }

    /** Stops the running download (it resumes from the same byte later) and holds the queue. */
    suspend fun pause() {
        settings.setPaused(true)
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        dao.requeueRunning()
        _progress.value = null
    }

    suspend fun resume() {
        settings.setPaused(false)
        schedule(restart = true)
    }

    // A worker in this process reads the queue from the database before each track, so rows
    // added while it runs are picked up without new work. Otherwise any old work (waiting out a
    // retry backoff, or deferred by the system) is replaced by a fresh one that starts now.
    private val workerLock = Mutex()
    private var workerActive = false
    /** Which worker owns [workerActive]: a replaced worker finishing late must not clear it. */
    private var workerGeneration = 0

    internal suspend fun workerStarted(): Int = workerLock.withLock { workerActive = true; ++workerGeneration }

    internal suspend fun workerStopped(generation: Int) = workerLock.withLock {
        if (generation == workerGeneration) workerActive = false
    }

    /** The next task, or null and the worker counts as finished: atomic with [schedule]. */
    internal suspend fun nextTaskOrFinish(generation: Int): DownloadTaskEntity? = workerLock.withLock {
        dao.nextQueued().also { if (it == null && generation == workerGeneration) workerActive = false }
    }

    /** [restart]: the conditions changed, so even a running worker is replaced. */
    suspend fun schedule(restart: Boolean = false) {
        if (settings.paused.first()) return
        workerLock.withLock {
            // The flag lives in memory; if it outlived its worker (stopped by the system without
            // reaching its cleanup), trust WorkManager instead of waiting for a worker that is gone.
            if (workerActive && !restart && workerAlive()) return
            workerActive = false
            val wifi = settings.wifiOnly.first()
            val charging = settings.chargingOnly.first()
            val builder = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
                        .setRequiresCharging(charging)
                        .build(),
                )
            // Started by the user: run now, not when the system finds it convenient. Expedited
            // work can't wait for charging, so that mode stays a regular job.
            if (!charging) builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, builder.build())
        }
    }

    private suspend fun workerAlive(): Boolean =
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK_NAME).first()
            .any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }

    // ---------- Files ----------

    // Downloads live in the app's folder on the volume chosen in MusicStorage (no permission
    // needed, excluded from backup). Each download resolves the folder once, so changing the
    // volume mid-way can't split a track's .part and final file across volumes.

    /** Named by track id: bucket keys can hold characters an SD card's file system refuses. */
    private fun finalFile(dir: File, t: TrackEntity, format: String? = null): File {
        val ext = t.cloudKey?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.length in 1..5 }
            ?: when (format) { "MP3" -> "mp3"; "FLAC" -> "flac"; "Ogg" -> "ogg"; else -> null } ?: "audio"
        return File(dir, "${t.id}.$ext")
    }

    private fun partFile(dir: File, trackId: Long) = File(dir, "$trackId.part")

    private fun opusTmp(dir: File, trackId: Long) = File(dir, "$trackId.opus.tmp")

    /** Space all our downloads take, and what is left on the selected volume. */
    suspend fun storage(): Pair<Long, Long> = withContext(Dispatchers.IO) {
        val vols = storage.volumes()
        val ours = db.trackDao().getBySource(TrackSource.DOWNLOADED).sumOf { t -> t.localUri?.let { storage.length(it).coerceAtLeast(0) } ?: 0L }
        val free = if (storage.selectedId.value == MusicStorage.SAF) storage.safFolder.value?.let { storage.safSpace(it)?.first }
        else vols.firstOrNull { it.id == storage.selectedId.value }?.freeBytes
        ours to (free ?: vols.firstOrNull()?.freeBytes ?: 0L)
    }

    // ---------- One download (called by DownloadWorker) ----------

    sealed interface Outcome {
        data class Done(val bytes: Long, val format: String) : Outcome
        data object Cancelled : Outcome
        /** Network trouble: keep it queued and try again later. */
        data class Retry(val reason: String) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    internal suspend fun downloadOne(task: DownloadTaskEntity): Outcome {
        val track = db.trackDao().get(task.trackId)
        val key = track?.cloudKey
        val catalog = if (track?.source == TrackSource.CATALOG) db.catalogDao().get(track.id) else null
        val url: suspend () -> CloudSource? = when {
            track == null -> { { null } }
            track.source == TrackSource.CLOUD && key != null -> { { cloud.cloudSource(key) } }
            catalog?.downloadUrl != null -> { { catalog.downloadUrl?.let(::CloudSource) } }
            else -> { { null } }
        }
        if (track == null || (track.source == TrackSource.CLOUD && key == null) || (track.source != TrackSource.CLOUD && catalog?.downloadUrl == null)) {
            dao.delete(listOf(task.trackId))
            return Outcome.Cancelled
        }
        dao.setState(track.id, DownloadState.RUNNING)
        val outcome = try {
            fetch(track, url, catalog?.format, task.quality)
        } catch (e: IOException) {
            Outcome.Retry(e.message ?: e.javaClass.simpleName)
        }
        _progress.value = null
        when (outcome) {
            is Outcome.Done -> {
                dao.markDone(track.id, now(), outcome.bytes, outcome.format)
                // Never fail a finished download over the album tag.
                runCatching { updateAlbumGain(track) }
            }
            Outcome.Cancelled -> Unit
            is Outcome.Retry -> if (dao.get(track.id) != null) dao.setState(track.id, DownloadState.QUEUED, outcome.reason)
            is Outcome.Failed -> if (dao.get(track.id) != null) dao.setState(track.id, DownloadState.FAILED, outcome.reason)
        }
        return outcome
    }

    /** [catalogFormat]: set for a catalog track, whose size is only an estimate until it arrives. */
    private suspend fun fetch(track: TrackEntity, link: suspend () -> CloudSource?, catalogFormat: String?, quality: Int): Outcome = withContext(Dispatchers.IO) {
        val src = link() ?: return@withContext Outcome.Failed("cloud not connected")
        // The card is out (or the folder permission gone): keep it queued, it runs again later.
        val dest = storage.downloadTarget() ?: return@withContext Outcome.Retry("storage not available")
        // The user's own folder is written once, at the end; the work happens in a local folder.
        val dir = when (dest) {
            is DownloadTarget.Dir -> dest.dir
            is DownloadTarget.Saf -> storage.stagingDir()
        }
        val part = partFile(dir, track.id)
        val expected = if (catalogFormat != null) -1 else track.sizeBytes ?: -1
        var have = if (part.exists()) part.length() else 0L
        if (expected > 0 && have > expected) { part.delete(); have = 0 }
        if (expected > 0 && storage.allocatable(dir) < expected - have + RESERVE_BYTES) return@withContext Outcome.Failed("not enough space")

        if (have == 0L || have < expected || expected < 0) {
            val request = Request.Builder().url(src.url).apply {
                src.headers.forEach { (k, v) -> header(k, v) }
                if (have > 0) header("Range", "bytes=$have-")
            }.build()
            client.newCall(request).execute().use { resp ->
                val append = when (resp.code) {
                    206 -> true
                    200 -> { have = 0; false } // server ignored the range: start over
                    // Catalog files have no known size: a part that is already whole gets "nothing past the end".
                    416 -> if (have > 0 && expected < 0) return@use else return@withContext Outcome.Retry("HTTP 416")
                    403, 404 -> return@withContext Outcome.Failed("HTTP ${resp.code}")
                    else -> return@withContext Outcome.Retry("HTTP ${resp.code}")
                }
                val body = resp.body
                val total = if (expected > 0) expected else have + body.contentLength()
                FileOutputStream(part, append).use { out ->
                    val input = body.byteStream()
                    val buf = ByteArray(64 * 1024)
                    var done = have
                    var reported = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        if (track.id in cancelled) return@withContext Outcome.Cancelled
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done - reported >= PROGRESS_STEP) {
                            reported = done
                            _progress.value = DownloadProgress(track.id, done, total)
                        }
                    }
                }
            }
        }
        if (track.id in cancelled) { part.delete(); return@withContext Outcome.Cancelled }
        if (expected > 0 && part.length() != expected) {
            val got = part.length()
            part.delete()
            return@withContext Outcome.Retry("size $got of $expected")
        }
        finish(dir, dest, track, part, quality)
    }

    /** Turns the verified download into the library file: transcoded or as is. */
    private suspend fun finish(dir: File, dest: DownloadTarget, track: TrackEntity, part: File, quality: Int): Outcome {
        val mime = Transcoder.audioMime(context, part)
        val sourceFormat = formatName(mime, track)
        val target: File
        val format: String
        if (quality > 0 && mime in LOSSLESS) {
            val tmp = opusTmp(dir, track.id)
            try {
                transcoder.toOpus(part, tmp, quality, tagsOf(track)) { f ->
                    _progress.value = DownloadProgress(track.id, (f * 1000).toLong(), 1000, transcoding = true)
                }
            } catch (e: CancellationException) {
                tmp.delete()
                throw e
            } catch (e: Exception) {
                // A file we can't decode stays as it is rather than failing the download.
                tmp.delete()
                return keepOriginal(dir, dest, track, part, sourceFormat)
            }
            if (track.id in cancelled) { tmp.delete(); part.delete(); return Outcome.Cancelled }
            target = File(dir, "${track.id}.opus")
            target.delete()
            if (!tmp.renameTo(target)) return Outcome.Failed("cannot save file")
            part.delete()
            format = "Opus $quality"
        } else {
            return keepOriginal(dir, dest, track, part, sourceFormat)
        }
        return commit(dest, track, target, format)
    }

    /** Records the finished file; for the user's folder copies it there first. */
    private suspend fun commit(dest: DownloadTarget, track: TrackEntity, file: File, format: String): Outcome {
        val bytes = file.length()
        val uri = when (dest) {
            is DownloadTarget.Dir -> Uri.fromFile(file)
            is DownloadTarget.Saf -> storage.placeInSaf(dest.root, track, file, file.extension).also { file.delete() }
        }
        db.trackDao().markDownloaded(track.id, uri.toString())
        return Outcome.Done(bytes, format)
    }

    /**
     * Once every track of an album is on the phone as our Opus file, writes the album loudness
     * (R128_ALBUM_GAIN) into each of them, so "Auto" normalization keeps the album's dynamics.
     */
    private suspend fun updateAlbumGain(track: TrackEntity) = withContext(Dispatchers.IO) {
        val albumKey = track.albumKey ?: return@withContext
        val tracks = db.trackDao().observeAlbumTracks(track.albumArtistKey, albumKey).first()
        if (tracks.size < 2) return@withContext
        val uris = tracks.map { t ->
            if (t.source != TrackSource.DOWNLOADED) return@withContext
            t.localUri?.takeIf(storage::exists) ?: return@withContext
        }
        // The tags sit in the first pages: 64 KB is plenty, no need to read whole files.
        val loudness = uris.mapIndexed { i, uri ->
            val head = storage.openInput(uri).use { readUpTo(it, 64 * 1024) }
            val tags = runCatching { OpusTagEditor.read(head) }.getOrNull() ?: return@withContext // not our Opus
            val gain = tags.firstOrNull { it.first == "R128_TRACK_GAIN" }?.second ?: return@withContext
            (AlbumLoudness.lufsFromR128(gain) ?: return@withContext) to tracks[i].durationMs
        }
        val album = AlbumLoudness.combine(loudness) ?: return@withContext
        val q78 = Loudness.r128GainQ78(album).toString()
        val edit: (List<Pair<String, String>>) -> List<Pair<String, String>> =
            { tags -> tags.filterNot { it.first == "R128_ALBUM_GAIN" } + ("R128_ALBUM_GAIN" to q78) }
        for (uri in uris) {
            val file = MusicStorage.fileOf(uri)
            if (file != null) OpusTagEditor.edit(file, edit)
            else storage.write(uri, OpusTagEditor.edit(storage.openInput(uri).use { it.readBytes() }, edit))
        }
    }

    private suspend fun keepOriginal(dir: File, dest: DownloadTarget, track: TrackEntity, part: File, format: String): Outcome {
        val target = finalFile(dir, track, format)
        target.delete()
        if (!part.renameTo(target)) return Outcome.Failed("cannot save file")
        return commit(dest, track, target, format)
    }

    private fun formatName(mime: String?, t: TrackEntity): String = when (mime) {
        "audio/flac" -> "FLAC"
        "audio/alac" -> "ALAC"
        "audio/raw" -> "WAV"
        "audio/mpeg" -> "MP3"
        "audio/mp4a-latm" -> "AAC"
        "audio/opus" -> "Opus"
        "audio/vorbis" -> "Vorbis"
        else -> t.cloudKey?.substringAfterLast('.', "")?.uppercase().orEmpty()
    }

    /** Tags for the Opus file: what the library knows (cloud tags), as Vorbis comments. */
    private fun tagsOf(t: TrackEntity): List<Pair<String, String>> = listOfNotNull(
        "TITLE" to t.title,
        t.artist?.let { "ARTIST" to it },
        t.albumArtist?.let { "ALBUMARTIST" to it },
        t.album?.let { "ALBUM" to it },
        t.trackNumber?.let { "TRACKNUMBER" to it.toString() },
        t.discNumber?.let { "DISCNUMBER" to it.toString() },
        t.year?.let { "DATE" to it.toString() },
        t.genre?.let { "GENRE" to it },
        // Album gain from the source tags, if any (relative to -18 LUFS; R128 is relative to -23).
        t.albumGainDb?.let { "R128_ALBUM_GAIN" to Math.round((it - 5f) * 256).toString() },
    )

    /** The first [max] bytes (fewer at the end of the stream); InputStream.readNBytes needs API 33. */
    private fun readUpTo(input: java.io.InputStream, max: Int): ByteArray {
        val buf = ByteArray(max)
        var n = 0
        while (n < max) {
            val r = input.read(buf, n, max - n)
            if (r < 0) break
            n += r
        }
        return buf.copyOf(n)
    }

    companion object {
        const val WORK_NAME = "downloads"
        /** Sources worth transcoding; lossy ones are kept as they are. */
        private val LOSSLESS = setOf("audio/flac", "audio/alac", "audio/raw", "audio/x-wav", "audio/wav")
        private const val SQL_CHUNK = 500
        private const val PROGRESS_STEP = 256 * 1024L
        /** Leave room on the volume for the system and the database. */
        private const val RESERVE_BYTES = 200L * 1024 * 1024
    }
}
