package app.melobox.data.radio

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * An internet radio station from the Radio Browser catalogue. Only stations the user starred
 * ("My stations") or played ("Recent") are stored; search results live in memory. Added in v6.
 */
@Entity(tableName = "radio_station")
data class RadioStationEntity(
    /** Radio Browser's stationuuid: stable across their servers. */
    @PrimaryKey val uuid: String,
    val name: String,
    /** The stream itself (Radio Browser's url_resolved: playlists already unwrapped). */
    val url: String,
    val codec: String? = null,
    val bitrate: Int? = null,
    val country: String? = null,
    @ColumnInfo(name = "country_code") val countryCode: String? = null,
    /** Region or city, as the station states it. */
    val state: String? = null,
    /** Comma-separated tags ("ai music,lofi"). */
    val tags: String? = null,
    /** Logo on the station's own site; loaded only when the user allows logos. */
    val favicon: String? = null,
    val hls: Boolean = false,
    val starred: Boolean = false,
    @ColumnInfo(name = "starred_at") val starredAt: Long = 0,
    @ColumnInfo(name = "played_at") val playedAt: Long = 0,
) {
    val tagList: List<String> get() = tags.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
}
