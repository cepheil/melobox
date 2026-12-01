package app.melobox.player.sound

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A named equalizer setting. Built-in presets are named by the UI from their [id]. */
data class EqPreset(
    val id: String,
    val name: String?,
    val bands: List<Float>,
    val preampDb: Float = 0f,
) {
    val isBuiltIn: Boolean get() = id in BuiltInPresets.ids
}

object BuiltInPresets {
    private fun p(id: String, vararg b: Int) = EqPreset(id, null, b.map { it.toFloat() })

    val all = listOf(
        p("flat", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        p("bass", 6, 5, 4, 2, 0, 0, 0, 0, 0, 0),
        p("vocal", -2, -2, -1, 1, 3, 4, 3, 1, 0, -1),
        p("treble", 0, 0, 0, 0, 0, 1, 2, 4, 5, 6),
        p("loudness", 5, 4, 2, 0, -1, -1, 0, 2, 4, 5),
        p("rock", 5, 4, 2, -1, -2, -1, 1, 3, 4, 5),
        p("pop", -1, 0, 2, 3, 4, 3, 1, 0, -1, -1),
        p("jazz", 3, 2, 1, 2, -1, -1, 0, 1, 2, 3),
        p("classical", 4, 3, 2, 1, -1, -1, 0, 2, 3, 4),
        p("electronic", 6, 5, 2, 0, -2, 1, 0, 2, 4, 5),
        p("hiphop", 6, 5, 2, 3, -1, -1, 1, -1, 2, 3),
    )
    val ids = all.map { it.id }.toSet()
}

/** Everything the user set on the Sound screen. */
data class SoundConfig(
    val eq: EqParams = EqParams(),
    /** Preset the current bands came from; null once the user moved a slider ("Custom"). */
    val presetId: String? = "flat",
    val userPresets: List<EqPreset> = emptyList(),
    val normMode: NormMode = NormMode.AUTO,
    val normLevel: NormLevel = NormLevel.NORMAL,
    /** Swiping the app away from Recents stops playback unless this is on. */
    val keepPlayingOnClose: Boolean = false,
)

private val Context.soundDataStore: DataStore<Preferences> by preferencesDataStore(name = "sound_settings")

/** Persists [SoundConfig]; read by the playback service and the Sound screen. */
class SoundSettings(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.soundDataStore)

    val config: Flow<SoundConfig> = store.data.map(::read)

    suspend fun update(transform: (SoundConfig) -> SoundConfig) {
        store.edit { p ->
            val c = transform(read(p))
            p[EQ_ON] = c.eq.enabled
            p[BANDS] = c.eq.bands.joinToString(",")
            p[PREAMP] = c.eq.preampDb
            if (c.presetId != null) p[PRESET] = c.presetId else p.remove(PRESET)
            p[USER_PRESETS] = c.userPresets.map(::encode).toSet()
            p[NORM_MODE] = c.normMode.name
            p[NORM_LEVEL] = c.normLevel.name
            p[KEEP_PLAYING] = c.keepPlayingOnClose
        }
    }

    private fun read(p: Preferences): SoundConfig {
        val d = SoundConfig()
        val bands = p[BANDS]?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == EQ_FREQUENCIES.size }
        return SoundConfig(
            eq = EqParams(
                enabled = p[EQ_ON] ?: d.eq.enabled,
                bands = bands ?: d.eq.bands,
                preampDb = p[PREAMP] ?: d.eq.preampDb,
            ),
            presetId = if (p[BANDS] == null) d.presetId else p[PRESET],
            userPresets = p[USER_PRESETS].orEmpty().mapNotNull(::decode).sortedBy { it.name?.lowercase() },
            normMode = p[NORM_MODE]?.let { runCatching { NormMode.valueOf(it) }.getOrNull() } ?: d.normMode,
            normLevel = p[NORM_LEVEL]?.let { runCatching { NormLevel.valueOf(it) }.getOrNull() } ?: d.normLevel,
            keepPlayingOnClose = p[KEEP_PLAYING] ?: d.keepPlayingOnClose,
        )
    }

    private companion object {
        val EQ_ON = booleanPreferencesKey("eq_enabled")
        val BANDS = stringPreferencesKey("eq_bands")
        val PREAMP = floatPreferencesKey("eq_preamp_db")
        val PRESET = stringPreferencesKey("eq_preset")
        val USER_PRESETS = stringSetPreferencesKey("eq_user_presets")
        val NORM_MODE = stringPreferencesKey("norm_mode")
        val NORM_LEVEL = stringPreferencesKey("norm_level")
        val KEEP_PLAYING = booleanPreferencesKey("keep_playing_on_close")

        const val SEP = '\u001F'

        fun encode(p: EqPreset) = listOf(p.id, p.name.orEmpty(), p.preampDb, p.bands.joinToString(",")).joinToString(SEP.toString())

        fun decode(s: String): EqPreset? {
            val parts = s.split(SEP)
            if (parts.size != 4) return null
            val bands = parts[3].split(',').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == EQ_FREQUENCIES.size } ?: return null
            return EqPreset(parts[0], parts[1], bands, parts[2].toFloatOrNull() ?: 0f)
        }
    }
}
