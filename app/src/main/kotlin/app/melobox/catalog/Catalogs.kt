package app.melobox.catalog

import app.melobox.data.catalog.Catalog
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.melobox.cloud.tags.Picture
import app.melobox.data.catalog.CatalogAlbum
import app.melobox.data.catalog.CatalogFormat
import app.melobox.data.catalog.CatalogTrack
import app.melobox.data.catalog.InternetArchive
import app.melobox.data.catalog.Jamendo
import app.melobox.data.cloud.ArtworkStore
import app.melobox.data.db.MeloboxDatabase
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private val Context.catalogDataStore: DataStore<Preferences> by preferencesDataStore(name = "catalogs")

/** Download format from the catalogs: MP3 by default; FLAC where the catalog has it. */
class CatalogSettings(context: Context) {
    private val store = context.applicationContext.catalogDataStore

    val format: Flow<CatalogFormat> = store.data.map { p -> p[FORMAT]?.let { runCatching { CatalogFormat.valueOf(it) }.getOrNull() } ?: CatalogFormat.MP3 }

    suspend fun setFormat(f: CatalogFormat) {
        store.edit { it[FORMAT] = f.name }
    }

    private companion object {
        val FORMAT = stringPreferencesKey("format")
    }
}

/**
 * Stream and cover links of library tracks from the catalogs, for code that builds the play queue
 * outside composition; kept in sync with the database by [Catalogs].
 */
object CatalogStreams {
    @Volatile var urls: Map<Long, String> = emptyMap()
    @Volatile var covers: Map<Long, String> = emptyMap()
}

/** The catalog tracks being streamed (not in the library), for the player's licence line and ↓. */
object CatalogNowPlaying {
    @Volatile var tracks: Map<String, CatalogTrack> = emptyMap()
}

/** A page of "all albums" and whether more follow. */
data class AlbumPage(val albums: List<CatalogAlbum>, val more: Boolean)

/** What the Catalogs tab shows: albums on top, tracks below. */
data class CatalogPage(val albums: List<CatalogAlbum>, val tracks: List<CatalogTrack>)

/**
 * The free-licence catalogs (full build only): Jamendo and Internet Archive. Answers are kept for
 * this run of the app. Adding to the library saves the cover with the app's covers.
 */
class Catalogs(
    jamendoClientId: String,
    private val db: MeloboxDatabase,
    private val artwork: ArtworkStore,
    val settings: CatalogSettings,
    scope: CoroutineScope,
) {
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }
    private val get: suspend (String) -> String = { url ->
        withContext(Dispatchers.IO) {
            client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                r.body.string()
            }
        }
    }
    private val jamendo = Jamendo(jamendoClientId, get)
    private val archive = InternetArchive(get)
    private val pages = HashMap<String, CatalogPage>()
    private val albums = HashMap<String, List<CatalogTrack>>()
    private val albumPages = HashMap<String, AlbumPage>()

    init {
        scope.launch {
            db.catalogDao().observeStreams().collect { list ->
                CatalogStreams.urls = list.associate { it.trackId to it.streamUrl }
                CatalogStreams.covers = list.mapNotNull { s -> s.artworkUrl?.let { s.trackId to it } }.toMap()
            }
        }
    }

    /** Catalog id → library track id. */
    val inLibrary: Flow<Map<String, Long>> = db.catalogDao().observeInLibrary().map { l -> l.associate { it.catalogId to it.trackId } }

    @Volatile private var lastFormat: CatalogFormat? = null

    /** [page] if it is already loaded (in the format last used), without waiting. */
    fun cachedPage(query: String, tag: String?): CatalogPage? =
        lastFormat?.let { pages["${query.trim().lowercase()}|$tag|$it"] }

    /** Popular albums and tracks, or what matches [query] / [tag]. Albums from both catalogs, interleaved. */
    suspend fun page(query: String, tag: String?): CatalogPage {
        val format = settings.format.first()
        lastFormat = format
        val key = "${query.trim().lowercase()}|$tag|$format"
        pages[key]?.let { return it }
        val page = coroutineScope {
            val q = query.trim()
            val tracks = async {
                if (q.isEmpty()) jamendo.popularTracks(tag, format) else jamendo.searchTracks(q, tag, format)
            }
            val jAlbums = async {
                runCatching {
                    when {
                        q.isNotEmpty() -> jamendo.searchAlbums(q)
                        tag == null -> jamendo.popularAlbums()
                        else -> emptyList()
                    }
                }.getOrDefault(emptyList())
            }
            val aAlbums = async { runCatching { archive.albums(q.ifEmpty { null }, tag) }.getOrDefault(emptyList()) }
            val t = tracks.await()
            // With a genre and no Jamendo album search, albums come from the tracks found.
            val fromTracks = if (q.isEmpty() && tag != null) t.filter { it.albumId != null }.distinctBy { it.albumId }
                .map { CatalogAlbum(it.albumId!!, it.album ?: it.title, it.artist, it.year, null, it.artworkUrl, null) } else emptyList()
            CatalogPage(interleave(jAlbums.await() + fromTracks, aAlbums.await()).take(16), t)
        }
        pages[key] = page
        return page
    }

    /**
     * One page (from 0) of all albums for [query] / [tag], from [source] or both catalogs interleaved,
     * and whether there are more. A page may repeat albums of earlier ones (genre albums come from
     * tracks): the caller drops those.
     */
    suspend fun albumPage(query: String, tag: String?, source: Catalog?, page: Int): AlbumPage {
        val key = "${query.trim().lowercase()}|$tag|$source|$page"
        albumPages[key]?.let { return it }
        val q = query.trim()
        val result = coroutineScope {
            val j = async {
                if (source == Catalog.ARCHIVE) emptyList<CatalogAlbum>() to false
                else when {
                    q.isNotEmpty() -> jamendo.searchAlbums(q, PAGE, page * PAGE).let { it to (it.size >= PAGE) }
                    tag != null -> jamendo.genreAlbums(tag, 50, page * 50)
                    else -> jamendo.popularAlbums(PAGE, page * PAGE).let { it to (it.size >= PAGE) }
                }
            }
            val a = async {
                if (source == Catalog.JAMENDO) emptyList<CatalogAlbum>() to false
                else archive.albumPage(q.ifEmpty { null }, tag, PAGE, page + 1)
            }
            // One catalog failing shouldn't hide the other; both failing is an error for the caller.
            val jr = runCatching { j.await() }
            val ar = runCatching { a.await() }
            if (jr.isFailure && ar.isFailure) throw jr.exceptionOrNull()!!
            val (jl, jm) = jr.getOrDefault(emptyList<CatalogAlbum>() to false)
            val (al, am) = ar.getOrDefault(emptyList<CatalogAlbum>() to false)
            AlbumPage(interleave(jl, al), jm || am)
        }
        albumPages[key] = result
        return result
    }

    suspend fun albumTracks(albumId: String): List<CatalogTrack> {
        val format = settings.format.first()
        val key = "$albumId|$format"
        albums[key]?.let { return it }
        val tracks = if (albumId.startsWith("archive:")) archive.albumTracks(albumId, format) else jamendo.albumTracks(albumId, format)
        albums[key] = tracks
        return tracks
    }

    /** Adds [tracks] to the library (they stream until downloaded) with their covers; returns the track ids. */
    suspend fun addToLibrary(tracks: List<CatalogTrack>): List<Long> {
        val covers = HashMap<String, Long>()
        for (url in tracks.mapNotNull { it.artworkUrl }.distinct()) runCatching { fetchCover(url) }.getOrNull()?.let { covers[url] = it }
        return db.catalogDao().addToLibrary(db.trackDao(), tracks, System.currentTimeMillis(), covers)
    }

    private suspend fun fetchCover(url: String): Long? = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { r ->
            if (!r.isSuccessful) return@withContext null
            val mime = r.header("Content-Type")?.substringBefore(';') ?: "image/jpeg"
            if (!mime.startsWith("image/")) return@withContext null
            val bytes = r.body.bytes()
            artwork.save(Picture(mime, bytes))
        }
    }

    private fun <T> interleave(a: List<T>, b: List<T>): List<T> = buildList {
        for (i in 0 until maxOf(a.size, b.size)) { a.getOrNull(i)?.let(::add); b.getOrNull(i)?.let(::add) }
    }

    private companion object {
        const val USER_AGENT = "Melobox (+https://melobox.app)"
        /** Albums per catalog per page. */
        const val PAGE = 12
    }
}
