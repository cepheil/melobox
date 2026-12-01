package app.melobox.data.mediastore

import app.melobox.data.db.TrackEntity

/** What a MediaStore scan changes in the library. */
data class SyncPlan(
    /** New or changed tracks, ready for [app.melobox.data.db.TrackDao.upsert]. */
    val upserts: List<TrackEntity>,
    /** Stored tracks that MediaStore no longer reports. */
    val missingIds: List<Long>,
)

object LibraryDiff {

    /**
     * Compares a full MediaStore scan with the stored MEDIASTORE tracks.
     *
     * - Unchanged tracks are skipped, so a rescan with no changes writes nothing.
     * - Missing tracks are marked unavailable, never deleted: an unmounted SD card must not cost
     *   the user favorites or playlist entries. A track that comes back becomes available again.
     * - Fields MediaStore doesn't know (artwork, loudness from our own tag parser) are kept.
     */
    fun plan(existing: List<TrackEntity>, scanned: List<TrackEntity>): SyncPlan {
        val byMediaStoreId = existing.associateBy { it.mediaStoreId }
        val seen = HashSet<Long>(scanned.size * 2)

        val upserts = scanned.mapNotNull { fresh ->
            val msId = requireNotNull(fresh.mediaStoreId) { "scanned track without mediaStoreId" }
            if (!seen.add(msId)) return@mapNotNull null
            val old = byMediaStoreId[msId]
            val merged = if (old == null) {
                fresh
            } else {
                fresh.copy(
                    id = old.id,
                    artworkId = old.artworkId,
                    trackGainDb = old.trackGainDb,
                    albumGainDb = old.albumGainDb,
                    trackPeak = old.trackPeak,
                    albumPeak = old.albumPeak,
                )
            }.withKeys()
            merged.takeIf { it != old }
        }

        val missingIds = existing
            .filter { it.available && it.mediaStoreId !in seen }
            .map { it.id }

        return SyncPlan(upserts, missingIds)
    }
}
