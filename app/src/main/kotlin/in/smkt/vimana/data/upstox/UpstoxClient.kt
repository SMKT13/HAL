package `in`.smkt.vimana.data.upstox

import `in`.smkt.vimana.core.upstox.UpstoxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import `in`.smkt.vimana.core.upstox.UpstoxParser

/**
 * Read-only Upstox REST client. Only GET requests exist in this class; there is no code path
 * that can place, modify or cancel orders. The token is sent only in the Authorization header
 * and never logged.
 */
class UpstoxClient(
    private val token: () -> String?,
    private val baseUrl: String = "https://api.upstox.com",
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build(),
) {
    suspend fun get(path: String, query: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val t = token() ?: throw UpstoxException("No Upstox Analytics token saved", 401)
        val url: HttpUrl = (baseUrl + path).toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val req = Request.Builder().url(url).get()
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $t")
            .build()
        var attempt = 0
        while (true) {
            attempt++
            val resp = try { http.newCall(req).execute() } catch (e: IOException) {
                if (attempt < 3) { delay(1000L * attempt); continue }
                throw UpstoxException("Network error: ${e.javaClass.simpleName}", cause = e)
            }
            resp.use { r ->
                val body = r.body.string()
                when {
                    r.isSuccessful -> return@withContext body
                    r.code == 401 || r.code == 403 -> throw UpstoxException("Upstox rejected the token (HTTP ${r.code}); it may be invalid or expired", r.code)
                    (r.code == 429 || r.code >= 500) && attempt < 3 -> delay(1500L * attempt)
                    else -> {
                        val msg = runCatching { UpstoxParser.quotes(body); "" }.exceptionOrNull()?.message
                        throw UpstoxException("Upstox HTTP ${r.code}${msg?.let { ": $it" } ?: ""}", r.code)
                    }
                }
            }
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }
}
