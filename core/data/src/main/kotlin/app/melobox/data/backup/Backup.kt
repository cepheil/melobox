package app.melobox.data.backup

import app.melobox.data.cloud.CloudKeys
import app.melobox.data.db.TextKey
import app.melobox.data.db.TrackEntity
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/**
 * A track as it is identified in a backup: by what it is, not by local ids, which differ on
 * every device and between the play and full builds.
 */
data class TrackRef(
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    /** Object key in the user's bucket; the strongest match when present. */
    val cloudKey: String? = null,
    val folder: String? = null,
) {
    companion object {
        fun of(t: TrackEntity) = TrackRef(t.title, t.artist, t.album, t.durationMs, t.cloudKey, t.folder)
    }
}

data class FavoriteRef(val track: TrackRef, val likedAt: Long)

data class PlaylistBackup(val name: String, val createdAt: Long, val tracks: List<TrackRef>)

/** An equalizer preset; the app converts it to and from its own preset type. */
data class PresetBackup(val name: String, val preampDb: Float, val bands: List<Float>)

data class Backup(
    val favorites: List<FavoriteRef>,
    val playlists: List<PlaylistBackup>,
    val eqPresets: List<PresetBackup>,
    val exportedAt: Long = 0,
    val appVersion: String = "",
    /** "Don't like" marks (since 0.2.0); [FavoriteRef.likedAt] holds when the mark was set. */
    val dislikes: List<FavoriteRef> = emptyList(),
)

class BackupFormatException(message: String) : Exception(message)

/** JSON file format. Unknown fields are ignored, so older apps can read newer backups. */
object BackupCodec {
    const val FORMAT = "melobox-backup"
    const val VERSION = 1

    fun encode(b: Backup): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", VERSION)
        put("exportedAt", b.exportedAt)
        put("app", b.appVersion)
        put("favorites", JSONArray(b.favorites.map { JSONObject().put("track", ref(it.track)).put("likedAt", it.likedAt) }))
        put("dislikes", JSONArray(b.dislikes.map { JSONObject().put("track", ref(it.track)).put("at", it.likedAt) }))
        put(
            "playlists",
            JSONArray(
                b.playlists.map { p ->
                    JSONObject().put("name", p.name).put("createdAt", p.createdAt).put("tracks", JSONArray(p.tracks.map(::ref)))
                },
            ),
        )
        put(
            "eqPresets",
            JSONArray(
                b.eqPresets.map { p ->
                    JSONObject().put("name", p.name).put("preampDb", p.preampDb.toDouble()).put("bands", JSONArray(p.bands.map { it.toDouble() }))
                },
            ),
        )
    }.toString(2)

    fun decode(text: String): Backup {
        val o = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw BackupFormatException("Not a JSON file")
        }
        if (o.optString("format") != FORMAT) throw BackupFormatException("Not a Melobox backup")
        val version = o.optInt("version", 0)
        if (version < 1 || version > VERSION) throw BackupFormatException("Unsupported backup version $version")
        return Backup(
            favorites = o.optJSONArray("favorites").objects().mapNotNull { f ->
                f.optJSONObject("track")?.let(::readRef)?.let { FavoriteRef(it, f.optLong("likedAt")) }
            },
            playlists = o.optJSONArray("playlists").objects().mapNotNull { p ->
                val name = p.optString("name").trim().ifEmpty { return@mapNotNull null }
                PlaylistBackup(name, p.optLong("createdAt"), p.optJSONArray("tracks").objects().mapNotNull(::readRef))
            },
            eqPresets = o.optJSONArray("eqPresets").objects().mapNotNull { p ->
                val bands = p.optJSONArray("bands") ?: return@mapNotNull null
                val values = (0 until bands.length()).map { bands.optDouble(it, 0.0).toFloat() }
                val name = p.optString("name").trim().ifEmpty { return@mapNotNull null }
                PresetBackup(name, p.optDouble("preampDb", 0.0).toFloat(), values)
            },
            exportedAt = o.optLong("exportedAt"),
            appVersion = o.optString("app"),
            dislikes = o.optJSONArray("dislikes").objects().mapNotNull { f ->
                f.optJSONObject("track")?.let(::readRef)?.let { FavoriteRef(it, f.optLong("at")) }
            },
        )
    }

    private fun ref(r: TrackRef) = JSONObject().apply {
        put("title", r.title)
        r.artist?.let { put("artist", it) }
        r.album?.let { put("album", it) }
        put("durationMs", r.durationMs)
        r.cloudKey?.let { put("cloudKey", it) }
        r.folder?.let { put("folder", it) }
    }

    private fun readRef(o: JSONObject): TrackRef? {
        val title = o.optString("title").ifEmpty { return null }
        return TrackRef(
            title = title,
            artist = o.optString("artist").ifEmpty { null },
            album = o.optString("album").ifEmpty { null },
            durationMs = o.optLong("durationMs"),
            cloudKey = o.optString("cloudKey").ifEmpty { null },
            folder = o.optString("folder").ifEmpty { null },
        )
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}

/**
 * Finds library tracks for backup references. Order of evidence: cloud key; then same title and
 * artist (normalized like the library: case, ё); album and duration (±3 s) narrow it down, the
 * same folder breaks ties.
 */
class TrackMatcher(tracks: List<TrackEntity>) {
    private val byCloudKey = tracks.filter { it.cloudKey != null }.associateBy { it.cloudKey }
    // A backup made before storages had codes holds bare paths; another phone may know the
    // storage under another code. The path alone still finds the file.
    private val byPath = tracks.filter { it.cloudKey != null }.associateBy { CloudKeys.key(it.cloudKey!!) }
    private val byTitleArtist = tracks.groupBy { key(it.title) to key(it.artist) }

    fun find(ref: TrackRef): TrackEntity? {
        ref.cloudKey?.let { k -> (byCloudKey[k] ?: byPath[k] ?: byPath[CloudKeys.key(k)])?.let { return it } }
        val candidates = byTitleArtist[key(ref.title) to key(ref.artist)].orEmpty()
            .filter { ref.durationMs <= 0 || it.durationMs <= 0 || abs(it.durationMs - ref.durationMs) <= DURATION_TOLERANCE_MS }
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(
            compareByDescending<TrackEntity> { key(it.album) == key(ref.album) }
                .thenByDescending { it.available }
                .thenByDescending { it.folder == ref.folder }
                .thenBy { abs(it.durationMs - ref.durationMs) },
        ).first()
    }

    private fun key(s: String?) = TextKey.of(s).orEmpty()

    private companion object {
        const val DURATION_TOLERANCE_MS = 3_000L
    }
}
