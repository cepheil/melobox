package app.melobox.radio

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import app.melobox.data.radio.RadioBrowser
import app.melobox.data.radio.RadioStationEntity
import app.melobox.player.RadioItem
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private val Context.radioDataStore: DataStore<Preferences> by preferencesDataStore(name = "radio")

/** Radio settings: whether station logos are shown (loaded from the stations' own sites). */
class RadioSettings(context: Context) {
    private val store = context.applicationContext.radioDataStore

    /** Off by default: every logo is a request to the station's server, which sees the phone's IP. */
    val showLogos: Flow<Boolean> = store.data.map { it[SHOW_LOGOS] ?: false }

    suspend fun setShowLogos(on: Boolean) {
        store.edit { it[SHOW_LOGOS] = on }
    }

    private companion object {
        val SHOW_LOGOS = booleanPreferencesKey("show_logos")
    }
}

/** The catalogue client with an HTTP client of its own, and answers kept for this run of the app. */
class RadioCatalog {
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }
    private val api = RadioBrowser { url ->
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
            client.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                r.body.string()
            }
        }
    }
    private val cache = HashMap<String, List<RadioStationEntity>>()

    suspend fun popular(): List<RadioStationEntity> = cache.getOrPut("popular") { api.popular() }

    suspend fun search(query: String, tag: String?): List<RadioStationEntity> =
        cache.getOrPut("q:${query.trim().lowercase()}|t:$tag") { api.search(query, tag) }

    private companion object {
        /** Radio Browser asks clients for a speaking User-Agent; nothing about the user is in it. */
        const val USER_AGENT = "Melobox (+https://melobox.app)"
    }
}

/** "London, The United Kingdom" — what the station states, as much as it states. */
val RadioStationEntity.place: String?
    get() = listOfNotNull(state, country).distinct().joinToString(", ").ifEmpty { null }

fun RadioStationEntity.toRadioItem(showLogo: Boolean) =
    RadioItem(id = uuid, url = url, name = name, place = place, artUri = if (showLogo) favicon else null, hls = hls)
