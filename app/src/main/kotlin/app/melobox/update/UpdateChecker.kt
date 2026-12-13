package app.melobox.update

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private val Context.updateDataStore: DataStore<Preferences> by preferencesDataStore(name = "updates")

/** A published release: its version ("0.2.0"), its page and the APK to download, if any. */
data class AppRelease(val version: String, val pageUrl: String, val apkUrl: String?)

/**
 * Looks for a newer release of the app on GitHub (the full build only: the Play build is updated
 * by Google Play, see Distribution.updateRepo). At most once a day, only when enabled, and the
 * request carries nothing about the user. The answer is kept, so the "update available" bar
 * survives a restart without asking again.
 */
class UpdateChecker(context: Context, private val repo: String, private val currentVersion: String) {

    private val store = context.applicationContext.updateDataStore
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }
    private val newer = MutableStateFlow<AppRelease?>(null)

    /** A release newer than this app, if the last check found one. */
    val newerRelease: StateFlow<AppRelease?> = newer.asStateFlow()

    val enabled: Flow<Boolean> = store.data.map { it[ENABLED] ?: true }

    /** What the bar shows: the newer release, unless checks are off or the user hid this version. */
    val available: Flow<AppRelease?> = combine(newer, store.data) { r, p ->
        r?.takeIf { (p[ENABLED] ?: true) && p[DISMISSED] != it.version }
    }

    suspend fun setEnabled(on: Boolean) {
        store.edit { it[ENABLED] = on }
    }

    /** Hides the bar until a version newer than [version] comes out. */
    suspend fun dismiss(version: String) {
        store.edit { it[DISMISSED] = version }
    }

    /** On app start: restores the last answer, then asks GitHub if a day has passed. */
    suspend fun checkIfDue(now: Long = System.currentTimeMillis()) {
        val p = store.data.first()
        if (newer.value == null) {
            val v = p[LAST_VERSION]
            val page = p[LAST_PAGE]
            if (v != null && page != null && isNewer(v, currentVersion)) newer.value = AppRelease(v, page, p[LAST_APK])
        }
        if (p[ENABLED] == false || now - (p[CHECKED_AT] ?: 0L) < DAY_MS) return
        runCatching { check(now) }
    }

    /** Asks GitHub now. Returns the newer release, or null when this is the latest; throws when offline. */
    suspend fun check(now: Long = System.currentTimeMillis()): AppRelease? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Melobox")
            .build()
        val release = client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            parseRelease(r.body.string()) ?: throw IOException("Unexpected answer")
        }
        store.edit {
            it[CHECKED_AT] = now
            it[LAST_VERSION] = release.version
            it[LAST_PAGE] = release.pageUrl
            if (release.apkUrl != null) it[LAST_APK] = release.apkUrl else it.remove(LAST_APK)
        }
        release.takeIf { isNewer(it.version, currentVersion) }.also { newer.value = it }
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private val ENABLED = booleanPreferencesKey("enabled")
        private val CHECKED_AT = longPreferencesKey("checked_at")
        private val DISMISSED = stringPreferencesKey("dismissed")
        private val LAST_VERSION = stringPreferencesKey("last_version")
        private val LAST_PAGE = stringPreferencesKey("last_page")
        private val LAST_APK = stringPreferencesKey("last_apk")

        /** GitHub's "latest release" JSON: tag vX.Y.Z, its page, the first .apk asset. */
        fun parseRelease(json: String): AppRelease? {
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
            val version = o.optString("tag_name").removePrefix("v").ifEmpty { return null }
            val page = o.optString("html_url").ifEmpty { return null }
            val assets = o.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0)).mapNotNull { assets?.optJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") }?.optString("browser_download_url")?.ifEmpty { null }
            return AppRelease(version, page, apk)
        }

        /** "0.10.0" is newer than "0.9.1"; a suffix ("-demo") and a leading "v" are ignored. */
        fun isNewer(candidate: String, current: String): Boolean {
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
                if (d != 0) return d > 0
            }
            return false
        }

        private fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    }
}
