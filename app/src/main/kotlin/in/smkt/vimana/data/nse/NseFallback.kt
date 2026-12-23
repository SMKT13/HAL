package `in`.smkt.vimana.data.nse

import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.nse.NseMcpException
import `in`.smkt.vimana.core.nse.NseMcpParser
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import `in`.smkt.vimana.core.market.Candle

/**
 * Read-only client for NSE's official MCP servers (no login). Only tools/call for data tools is used.
 * Data is for personal, informational use per NSE's terms.
 */
class NseMcpClient(
    private val baseUrl: String = "https://mcp.nseindia.in",
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).build(),
) {
    private val ids = AtomicLong(1)

    suspend fun call(server: String, tool: String, args: JsonObject): String = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("jsonrpc", "2.0"); put("id", ids.getAndIncrement()); put("method", "tools/call")
            put("params", buildJsonObject { put("name", tool); put("arguments", args) })
        }.toString()
        val req = Request.Builder().url("$baseUrl/$server/mcp")
            .header("Accept", "application/json, text/event-stream")
            .post(body.toRequestBody("application/json".toMediaType())).build()
        try {
            http.newCall(req).execute().use { r ->
                val s = r.body.string()
                if (!r.isSuccessful) throw NseMcpException("NSE server error ${r.code}")
                s
            }
        } catch (e: IOException) { throw NseMcpException("NSE network error: ${e.javaClass.simpleName}", e) }
    }

    companion object { const val LIVE = "cmmkt"; const val BHAVCOPY = "bhavcopy/cm" }
}

/**
 * Backup source used only when Upstox has no token or a part of its refresh failed.
 * It never overwrites newer data, and everything it stores is labelled "NSE (delayed)".
 */
class NseFallback(private val db: VimanaDatabase, private val client: NseMcpClient) {

    /** Returns error messages; empty on success. [dailyChunks] is how many 3-month pages of daily history to fetch. */
    suspend fun refresh(quotes: Boolean, daily: Boolean, dailyChunks: Int = FULL_HISTORY): List<String> {
        val errors = mutableListOf<String>()
        val now = Instant.now()
        if (quotes) try {
            val existing = db.market().observeQuotes().first().associateBy { it.instrumentKey }
            val got = buildList {
                NseMcpParser.stockQuote(client.call(NseMcpClient.LIVE, "cm_get_stock_quote", buildJsonObject { put("symbol", MarketKeys.UNDERLYING) }))
                    ?.let { add(MarketKeys.SPOT to it) }
                for ((key, name) in listOf(MarketKeys.NIFTY_50 to "NIFTY 50", MarketKeys.INDIA_VIX to "INDIA VIX")) {
                    runCatching { NseMcpParser.indexQuote(client.call(NseMcpClient.LIVE, "cm_get_index_quote", buildJsonObject { put("indexName", name) })) }
                        .getOrNull()?.let { add(key to it) }
                }
            }
            if (got.isEmpty()) throw NseMcpException("NSE returned no prices")
            db.market().upsertQuotes(got.mapNotNull { (key, q) ->
                val at = (q.time ?: now).toEpochMilli()
                val old = existing[key]
                if (old != null && old.asOfMillis >= at) return@mapNotNull null // never replace newer data
                QuoteEntity(key, q.last.value, q.previousClose?.value, q.volume, old?.openInterest, old?.previousOpenInterest, NseMcpParser.SOURCE, at)
            })
        } catch (e: NseMcpException) { errors += "NSE backup prices: ${e.message}" }

        if (daily) try {
            // A full refresh takes about 13 months in 3-month chunks: enough for SMA200 and the 1Y chart.
            var end: LocalDate? = LocalDate.now(IST)
            val all = mutableListOf<Candle>()
            repeat(dailyChunks) {
                val e = end ?: return@repeat
                val h = NseMcpParser.history(client.call(NseMcpClient.BHAVCOPY, "get_stock_history",
                    buildJsonObject { put("symbol", MarketKeys.UNDERLYING); put("months", 3); put("endDate", e.toString()) }))
                all += h.candles
                end = h.nextEndDate
            }
            val have = db.market().observeCandles(MarketKeys.SPOT, "1d").first().map { it.timeMillis }.toSet()
            // Only fill days that are missing; Upstox bars are kept as they are.
            val fill = all.distinctBy { it.time }.filter { it.time.toEpochMilli() !in have }
            if (fill.isNotEmpty()) db.market().upsertCandles(fill.map {
                CandleEntity(MarketKeys.SPOT, "1d", it.time.toEpochMilli(), it.open, it.high, it.low, it.close, it.volume, null, NseMcpParser.SOURCE, now.toEpochMilli())
            })
        } catch (e: NseMcpException) { errors += "NSE backup history: ${e.message}" }
        return errors
    }

    companion object {
        const val FULL_HISTORY = 5
        /** Background refreshes only need the days just missed. */
        const val RECENT = 1
    }
}
