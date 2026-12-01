package app.melobox.data.mediastore

import app.melobox.data.db.TextKey
import app.melobox.data.db.TrackEntity

/**
 * Fills in a missing "album artist" so albums don't fall apart, using only tracks of the same
 * album title in the same folder (so two different "Greatest Hits" never merge):
 *
 * - one main artist plus their "feat./ft./&" variants → everything goes under the main artist;
 * - several unrelated artists → a compilation, album artist [VARIOUS_ARTISTS].
 *
 * A real album-artist tag always wins: such tracks are never touched.
 */
object AlbumGrouping {

    /** Stored as is; the UI shows it localized ("Разные исполнители"). */
    const val VARIOUS_ARTISTS = "Various Artists"

    private val featuring = Regex("""\s*(?:\(|\[)?\s*(?:feat\.?|ft\.?|featuring|with|vs\.?|&|x|и|,)\s""", RegexOption.IGNORE_CASE)

    fun resolve(tracks: List<TrackEntity>): List<TrackEntity> {
        val groups = tracks.withIndex()
            .filter { (_, t) -> t.albumArtist == null && t.artist != null && TextKey.of(t.album) != null }
            .groupBy { (_, t) -> (t.folder.orEmpty()) to TextKey.of(t.album) }
        if (groups.isEmpty()) return tracks

        val result = tracks.toMutableList()
        for (members in groups.values) {
            val artists = members.mapNotNull { TextKey.of(it.value.artist) }.distinct()
            if (artists.size < 2) continue
            val albumArtist = mainArtist(members.map { it.value }) ?: VARIOUS_ARTISTS
            for ((i, t) in members) result[i] = t.copy(albumArtist = albumArtist)
        }
        return result
    }

    /**
     * The artist every track of the group starts with ("Limp Bizkit" for "Limp Bizkit feat. X"),
     * spelled as most tracks spell it; null when the artists are unrelated.
     */
    private fun mainArtist(group: List<TrackEntity>): String? {
        val byKey = group.groupBy { TextKey.of(it.artist)!! }
        // Candidate: the most frequent artist; on a tie the shortest name (the one without "feat.").
        val candidate = byKey.entries.sortedWith(compareByDescending<Map.Entry<String, List<TrackEntity>>> { it.value.size }.thenBy { it.key.length }).first().key
        val related = byKey.keys.all { it == candidate || isFeaturing(it, candidate) }
        if (!related) return null
        return byKey.getValue(candidate).groupingBy { it.artist!!.trim() }.eachCount().maxBy { it.value }.key
    }

    /** "limp bizkit feat. snoop dogg" is the main artist "limp bizkit" with a guest. */
    private fun isFeaturing(artistKey: String, mainKey: String): Boolean {
        if (!artistKey.startsWith(mainKey)) return false
        return featuring.matchesAt(artistKey.substring(mainKey.length), 0)
    }
}
