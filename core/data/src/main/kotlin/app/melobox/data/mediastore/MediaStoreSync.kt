package app.melobox.data.mediastore

import androidx.room.withTransaction
import app.melobox.data.db.MeloboxDatabase
import app.melobox.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * How many audio files a top-level folder holds and how many of them made it into the library.
 * [volumes] are MediaStore volume names ("external_primary" is internal storage).
 */
data class FolderStat(val total: Int, val accepted: Int, val volumes: Set<String> = emptySet())

data class SyncResult(
    val scanned: Int,
    val written: Int,
    val markedUnavailable: Int,
    /** Rows left out by [ScanRules], by reason. */
    val skipped: Map<ScanRules.Verdict, Int> = emptyMap(),
    /** Keyed by [topFolder], sorted by total, largest first. */
    val folders: Map<String, FolderStat> = emptyMap(),
) {
    val accepted: Int get() = scanned - skipped.values.sum()
}

/** Brings the MEDIASTORE half of the library in line with what MediaStore reports. */
class MediaStoreSync(
    private val db: MeloboxDatabase,
    private val source: MediaStoreSource,
    private val rules: suspend () -> ScanRules = { ScanRules() },
) {
    suspend fun sync(): SyncResult = withContext(Dispatchers.IO) {
        val rows = source.scan()
        val currentRules = rules()
        val verdicts = rows.map { currentRules.check(it) }
        val accepted = rows.filterIndexed { i, _ -> verdicts[i] == ScanRules.Verdict.ACCEPT }
        // Grouping needs the whole scan at once: it looks at all tracks of an album folder together.
        val scanned = AlbumGrouping.resolve(accepted.map(MediaStoreMapper::toTrack))

        val dao = db.trackDao()
        val (written, missing) = db.withTransaction {
            // Rows dropped by the rules count as missing: they turn unavailable and keep user data.
            val plan = LibraryDiff.plan(dao.getBySource(TrackSource.MEDIASTORE), scanned)
            dao.upsert(plan.upserts)
            plan.missingIds.chunked(MAX_SQL_PARAMS).forEach { dao.setUnavailable(it) }
            plan.upserts.size to plan.missingIds.size
        }

        SyncResult(
            scanned = rows.size,
            written = written,
            markedUnavailable = missing,
            skipped = verdicts.filter { it != ScanRules.Verdict.ACCEPT }.groupingBy { it }.eachCount(),
            folders = folderStats(rows, verdicts),
        )
    }

    private fun folderStats(rows: List<MediaStoreRow>, verdicts: List<ScanRules.Verdict>): Map<String, FolderStat> {
        val total = HashMap<String, Int>()
        val ok = HashMap<String, Int>()
        val volumes = HashMap<String, MutableSet<String>>()
        rows.forEachIndexed { i, row ->
            val key = topFolder(row.folder)
            total.merge(key, 1, Int::plus)
            if (verdicts[i] == ScanRules.Verdict.ACCEPT) ok.merge(key, 1, Int::plus)
            volumeOf(row.uri)?.let { volumes.getOrPut(key) { LinkedHashSet() } += it }
        }
        return total.entries
            .sortedByDescending { it.value }
            .associate { (k, n) -> k to FolderStat(n, ok[k] ?: 0, volumes[k].orEmpty()) }
    }

    companion object {
        /** SQLite on API 26 allows at most 999 bound parameters per statement. */
        private const val MAX_SQL_PARAMS = 900

        /** MediaStore volume name of internal shared storage; other names are SD cards or USB drives. */
        const val VOLUME_INTERNAL = "external_primary"
        private val volumeInUri = Regex("^content://media/([^/]+)/")

        /** "content://media/6ef7-b802/audio/media/5" → "6ef7-b802". */
        fun volumeOf(uri: String): String? = volumeInUri.find(uri)?.groupValues?.get(1)

        /**
         * Folder used to group the scan summary: the first segment ("Music/"), or the app folder
         * for shared app media ("Android/media/com.whatsapp/"). "" is the volume root.
         */
        fun topFolder(folder: String?): String {
            val parts = folder.orEmpty().split('/').filter { it.isNotEmpty() }
            val depth = if (parts.size >= 3 && parts[0].equals("Android", true) && parts[1].equals("media", true)) 3 else 1
            return parts.take(depth).joinToString("") { "$it/" }
        }
    }
}
