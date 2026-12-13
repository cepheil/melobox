package app.melobox.data

import app.melobox.data.db.TrackEntity
import app.melobox.model.TrackSource
import kotlin.math.abs

/** Which copy stays visible when the same track is on the phone and in the cloud. */
enum class DuplicatePreference { PHONE, CLOUD }

/**
 * The same song on the phone (MediaStore) and in the cloud (streamed or downloaded) is listed
 * once. Found by title, artist and album (normalized keys) and a duration within
 * [DURATION_TOLERANCE_MS]; only available tracks count, so a phone file that went missing lets
 * its cloud copy show again. Nothing is stored: the result is computed from the library.
 */
class Duplicates private constructor(
    /** Copies left out of lists. */
    val hidden: Set<Long>,
    /** Shown copy → where its other copy lives (for "also in the cloud" in the track menu). */
    val otherCopy: Map<Long, TrackSource>,
) {
    val isEmpty: Boolean get() = hidden.isEmpty()

    /** Hidden copies per album (album artist key, album key), to correct album track counts. */
    fun hiddenPerAlbum(tracks: List<TrackEntity>): Map<Pair<String?, String?>, Int> =
        if (hidden.isEmpty()) emptyMap() else tracks.filter { it.id in hidden }.groupingBy { it.albumArtistKey to it.albumKey }.eachCount()

    companion object {
        const val DURATION_TOLERANCE_MS = 2_000L
        val NONE = Duplicates(emptySet(), emptyMap())

        fun find(tracks: List<TrackEntity>, prefer: DuplicatePreference): Duplicates {
            val hidden = HashSet<Long>()
            val other = HashMap<Long, TrackSource>()
            tracks.asSequence()
                .filter { it.available }
                .groupBy { Triple(it.titleKey, it.artistKey ?: it.albumArtistKey, it.albumKey) }
                .values
                .filter { it.size > 1 }
                .forEach { group ->
                    val phone = group.filter { it.source == TrackSource.MEDIASTORE }.toMutableList()
                    val cloud = group.filter { it.source != TrackSource.MEDIASTORE }.toMutableList()
                    // Pair each phone copy with the closest-length cloud copy.
                    for (p in phone.sortedBy { it.id }) {
                        val c = cloud.filter { abs(it.durationMs - p.durationMs) <= DURATION_TOLERANCE_MS }
                            .minByOrNull { abs(it.durationMs - p.durationMs) } ?: continue
                        cloud.remove(c)
                        val (keep, drop) = if (prefer == DuplicatePreference.PHONE) p to c else c to p
                        hidden += drop.id
                        other[keep.id] = drop.source
                    }
                }
            return if (hidden.isEmpty()) NONE else Duplicates(hidden, other)
        }
    }
}
