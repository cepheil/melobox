package app.melobox.data.mediastore

import app.melobox.data.DuplicatePreference
import app.melobox.data.TrackSort
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.libraryDataStore: DataStore<Preferences> by preferencesDataStore(name = "library_settings")

/** Persists [ScanRules]. Unset values fall back to the defaults in [ScanRules]. */
class LibrarySettings(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.libraryDataStore)

    val rules: Flow<ScanRules> = store.data.map(::read)

    suspend fun current(): ScanRules = rules.first()

    /** True once the user has confirmed the folder choice shown on first launch. */
    val folderSetupDone: Flow<Boolean> = store.data.map { it[FOLDER_SETUP_DONE] ?: false }

    suspend fun markFolderSetupDone() {
        store.edit { it[FOLDER_SETUP_DONE] = true }
    }

    /** Sort order of the Tracks tab and whether it is reversed. */
    val trackSort: Flow<Pair<TrackSort, Boolean>> = store.data.map { p ->
        val sort = p[TRACK_SORT]?.let { runCatching { TrackSort.valueOf(it) }.getOrNull() } ?: TrackSort.TITLE
        sort to (p[TRACK_SORT_REVERSE] ?: false)
    }

    suspend fun setTrackSort(sort: TrackSort, reverse: Boolean) {
        store.edit { it[TRACK_SORT] = sort.name; it[TRACK_SORT_REVERSE] = reverse }
    }

    /** Same track on the phone and in the cloud: listed once (default), and which copy plays. */
    val duplicates: Flow<Pair<Boolean, DuplicatePreference>> = store.data.map { p ->
        val prefer = p[DUPLICATE_PREFER]?.let { runCatching { DuplicatePreference.valueOf(it) }.getOrNull() } ?: DuplicatePreference.PHONE
        (p[MERGE_DUPLICATES] ?: true) to prefer
    }

    suspend fun setDuplicates(merge: Boolean, prefer: DuplicatePreference) {
        store.edit { it[MERGE_DUPLICATES] = merge; it[DUPLICATE_PREFER] = prefer.name }
    }

    suspend fun update(transform: (ScanRules) -> ScanRules) {
        store.edit { p ->
            val next = transform(read(p))
            p[MODE] = next.mode.name
            p[INCLUDED] = next.included
            p[EXCLUDED] = next.excluded
            p[MIN_DURATION_MS] = next.minDurationMs
        }
    }

    private fun read(p: Preferences): ScanRules {
        val defaults = ScanRules()
        return ScanRules(
            mode = p[MODE]?.let { runCatching { ScanRules.Mode.valueOf(it) }.getOrNull() } ?: defaults.mode,
            included = p[INCLUDED] ?: defaults.included,
            excluded = p[EXCLUDED] ?: defaults.excluded,
            minDurationMs = p[MIN_DURATION_MS] ?: defaults.minDurationMs,
        )
    }

    private companion object {
        val MODE = stringPreferencesKey("scan_mode")
        val INCLUDED = stringSetPreferencesKey("scan_included")
        val EXCLUDED = stringSetPreferencesKey("scan_excluded")
        val MIN_DURATION_MS = longPreferencesKey("scan_min_duration_ms")
        val FOLDER_SETUP_DONE = booleanPreferencesKey("folder_setup_done")
        val TRACK_SORT = stringPreferencesKey("track_sort")
        val TRACK_SORT_REVERSE = booleanPreferencesKey("track_sort_reverse")
        val MERGE_DUPLICATES = booleanPreferencesKey("merge_duplicates")
        val DUPLICATE_PREFER = stringPreferencesKey("duplicate_prefer")
    }
}
