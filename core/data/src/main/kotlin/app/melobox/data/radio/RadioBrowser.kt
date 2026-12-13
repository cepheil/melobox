package app.melobox.data.radio

import java.net.URLEncoder
import org.json.JSONArray

/**
 * Client of the Radio Browser catalogue (radio-browser.info): an open community database of
 * internet radio stations, free to use without a key. [fetch] does the HTTP GET (the app passes
 * its OkHttp client; this module stays free of it). Nothing is sent back to the catalogue: no
 * clicks, no votes.
 */
class RadioBrowser(private val fetch: suspend (String) -> String) {

    /** The most voted-for stations. */
    suspend fun popular(limit: Int = 60): List<RadioStationEntity> =
        parse(fetch("$BASE/json/stations/topvote/$limit?hidebroken=true"))

    /**
     * Stations whose name contains [name] and/or that carry exactly [tag], most voted first.
     * Null or blank arguments are left out.
     */
    suspend fun search(name: String?, tag: String?, limit: Int = 60): List<RadioStationEntity> {
        val q = buildList {
            name?.trim()?.takeIf { it.isNotEmpty() }?.let { add("name=" + enc(it)) }
            tag?.trim()?.takeIf { it.isNotEmpty() }?.let { add("tag=" + enc(it)); add("tagExact=true") }
            add("order=votes"); add("reverse=true"); add("hidebroken=true"); add("limit=$limit")
        }
        return parse(fetch("$BASE/json/stations/search?" + q.joinToString("&")))
    }

    companion object {
        /** Round-robin name over all public servers. */
        const val BASE = "https://all.api.radio-browser.info"

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        /** Stations without a stream or a name are dropped; the same station listed twice is kept once. */
        fun parse(json: String): List<RadioStationEntity> {
            val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
            return (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val uuid = o.optString("stationuuid").ifBlank { return@mapNotNull null }
                val url = o.optString("url_resolved").ifBlank { o.optString("url") }.trim().ifBlank { return@mapNotNull null }
                if (!url.startsWith("http://") && !url.startsWith("https://")) return@mapNotNull null
                RadioStationEntity(
                    uuid = uuid,
                    name = o.optString("name").trim().ifBlank { return@mapNotNull null },
                    url = url,
                    codec = o.optString("codec").trim().ifBlank { null },
                    bitrate = o.optInt("bitrate").takeIf { it > 0 },
                    country = o.optString("country").trim().ifBlank { null },
                    countryCode = o.optString("countrycode").trim().ifBlank { null },
                    state = o.optString("state").trim().ifBlank { null },
                    tags = o.optString("tags").trim().ifBlank { null },
                    favicon = o.optString("favicon").trim().takeIf { it.startsWith("https://") || it.startsWith("http://") },
                    hls = o.optInt("hls") == 1,
                )
            }.distinctBy { it.uuid }
        }
    }
}
