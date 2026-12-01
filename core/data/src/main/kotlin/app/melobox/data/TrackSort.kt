package app.melobox.data

import app.melobox.data.db.TrackEntity

/** Sort orders of the Tracks tab. Ties always fall back to album order, then title. */
enum class TrackSort {
    TITLE, ARTIST, ALBUM, DATE_ADDED, YEAR, DURATION;

    /** The natural direction: A→Z, newest first for dates and years, shortest first for duration. */
    fun comparator(): Comparator<TrackEntity> = when (this) {
        TITLE -> byTitle
        ARTIST -> compareBy<TrackEntity, String?>(nullsLast()) { it.albumArtistKey ?: it.artistKey }.then(byAlbum).then(byTitle)
        ALBUM -> byAlbum.then(byTitle)
        DATE_ADDED -> compareByDescending<TrackEntity> { it.dateAdded }.then(byAlbum)
        YEAR -> compareBy<TrackEntity, Int?>(nullsLast(reverseOrder())) { it.year }.then(byAlbum)
        DURATION -> compareBy<TrackEntity> { it.durationMs }.then(byTitle)
    }

    fun sort(tracks: List<TrackEntity>, reverse: Boolean): List<TrackEntity> =
        tracks.sortedWith(if (reverse) comparator().reversed() else comparator())

    private companion object {
        val byTitle = compareBy<TrackEntity> { it.titleKey }.thenBy { it.id }
        val byAlbum = compareBy<TrackEntity, String?>(nullsLast()) { it.albumKey }
            .thenBy(nullsLast()) { it.albumArtistKey }
            .thenBy { it.discNumber ?: 1 }
            .thenBy { it.trackNumber ?: Int.MAX_VALUE }
    }
}
