package app.melobox.cloud

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/** [HttpTransport] over OkHttp. One instance per app: it pools connections. */
class OkHttpTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) : HttpTransport {
    override fun execute(request: HttpRequest): HttpResponse {
        val builder = Request.Builder().url(request.url).method(request.method, null)
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { r ->
            val headers = r.headers.names().associateWith { r.header(it).orEmpty() }
            return HttpResponse(r.code, headers, r.body.bytes())
        }
    }
}
