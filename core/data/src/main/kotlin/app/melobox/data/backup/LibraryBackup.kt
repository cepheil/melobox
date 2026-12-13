package app.melobox.data.backup

import androidx.room.withTransaction
import app.melobox.data.db.MeloboxDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ImportReport(
    val favoritesFound: Int,
    val favoritesTotal: Int,
    val playlistsCreated: Int,
    val playlistTracksFound: Int,
    val playlistTracksTotal: Int,
    val presetsImported: Int = 0,
    /** Playlists skipped because the same name with the same tracks is already in the library. */
    val playlistsAlreadyThere: Int = 0,
) {
    val tracksMissing: Int get() = (favoritesTotal - favoritesFound) + (playlistTracksTotal - playlistTracksFound)
}

/** Builds backups from the library and restores them into it. Presets are handled by the caller. */
class LibraryBackup(private val db: MeloboxDatabase) {

    suspend fun export(eqPresets: List<PresetBackup>, appVersion: String, now: Long): Backup = withContext(Dispatchers.IO) {
        val tracks = db.trackDao().getAll().associateBy { it.id }
        val favorites = db.userDataDao().getFavorites().mapNotNull { u ->
            tracks[u.trackId]?.let { FavoriteRef(TrackRef.of(it), u.favoriteChangedAt) }
        }
        val playlists = db.playlistDao().getAll().map { p ->
            PlaylistBackup(p.name, p.createdAt, db.playlistDao().getTrackIds(p.id).mapNotNull { tracks[it] }.map(TrackRef::of))
        }
        val dislikes = db.userDataDao().getDislikes().mapNotNull { u ->
            tracks[u.trackId]?.let { FavoriteRef(TrackRef.of(it), u.dislikedChangedAt) }
        }
        Backup(favorites, playlists, eqPresets, exportedAt = now, appVersion = appVersion, dislikes = dislikes)
    }

    /**
     * Adds the backup to the library: likes are set (keeping the original like time, so the
     * Favorites order survives), playlists are created as new ones — a name that already exists
     * gets a " (2)" suffix — and nothing existing is overwritten or removed. A playlist that is
     * already there (same name, same tracks in the same order) is skipped, so restoring a backup
     * on the phone it came from creates no duplicates.
     */
    suspend fun import(backup: Backup, now: Long): ImportReport = withContext(Dispatchers.IO) {
        val matcher = TrackMatcher(db.trackDao().getAll())
        db.withTransaction {
            var favoritesFound = 0
            for (f in backup.favorites) {
                val t = matcher.find(f.track) ?: continue
                db.userDataDao().setFavorite(t.id, true, f.likedAt.takeIf { it > 0 } ?: now)
                favoritesFound++
            }
            // A track liked in the library stays liked: the backup's "Don't like" doesn't override it.
            for (d in backup.dislikes) {
                val t = matcher.find(d.track) ?: continue
                if (db.userDataDao().get(t.id)?.favorite == true) continue
                db.userDataDao().setDisliked(t.id, true, d.likedAt.takeIf { it > 0 } ?: now)
            }

            val existing = db.playlistDao().getAll()
            val taken = existing.map { it.name.lowercase() }.toMutableSet()
            val contentsByName = existing.groupBy({ it.name.lowercase() }) { db.playlistDao().getTrackIds(it.id) }
            var found = 0
            var total = 0
            var created = 0
            var alreadyThere = 0
            for (p in backup.playlists) {
                val ids = p.tracks.mapNotNull(matcher::find).map { it.id }
                total += p.tracks.size
                found += ids.size
                if (contentsByName[p.name.lowercase()].orEmpty().any { it == ids }) {
                    alreadyThere++
                    continue
                }
                var name = p.name
                var n = 2
                while (name.lowercase() in taken) name = "${p.name} (${n++})"
                taken += name.lowercase()
                val id = db.playlistDao().create(name, now)
                if (ids.isNotEmpty()) db.playlistDao().addTracks(id, ids, now)
                created++
            }
            ImportReport(favoritesFound, backup.favorites.size, created, found, total, playlistsAlreadyThere = alreadyThere)
        }
    }
}
