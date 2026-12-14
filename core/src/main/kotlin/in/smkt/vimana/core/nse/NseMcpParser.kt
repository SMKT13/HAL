package `in`.smkt.vimana.core.nse

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.money.Paise
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class NseMcpException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Parses responses from NSE's official MCP servers (mcp.nseindia.in), used only as a backup
 * when Upstox is unavailable. Missing or zero prices are treated as unavailable, never as 0.
 */
object NseMcpParser {
    const val SOURCE = "NSE (delayed)"
    private val IST = ZoneId.of("Asia/Kolkata")
    private val STOCK_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val INDEX_TS = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm", Locale.ENGLISH)

    data class Quote(val last: Paise, val previousClose: Paise?, val volume: Long?, val time: Instant?)

    /** Accepts a plain JSON-RPC body or an SSE stream; returns the tool's JSON payload. */
    fun toolPayload(body: String): JsonObject {
        val json = body.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("data:") }?.removePrefix("data:")?.trim() ?: body
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrElse { throw NseMcpException("NSE returned an unreadable response") }
        (root["error"] as? JsonObject)?.let { throw NseMcpException("NSE: " + (it["message"]?.jsonPrimitive?.contentOrNull ?: "error")) }
        val result = root["result"] as? JsonObject ?: throw NseMcpException("NSE returned no result")
        val text = (result["content"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
            ?: throw NseMcpException("NSE returned no data")
        if (result["isError"]?.jsonPrimitive?.booleanOrNull == true) throw NseMcpException("NSE: ${text.take(200)}")
        return runCatching { Json.parseToJsonElement(text).jsonObject }.getOrElse { throw NseMcpException("NSE: ${text.take(200)}") }
    }

    private fun JsonElement?.d() = (this as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull
    private fun JsonElement?.s() = (this as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    private fun price(x: Double?) = x?.takeIf { it > 0 }?.let { Paise.ofRupees(it) }

    fun stockQuote(body: String): Quote? {
        val p = toolPayload(body)
        val s = p["stock"] as? JsonObject ?: return null
        val last = price(s["lastTradedPrice"].d()) ?: return null
        val t = s["latestTimestamp"].s()?.let { runCatching { LocalDateTime.parse(it, STOCK_TS).atZone(IST).toInstant() }.getOrNull() }
            ?: p["updatedAt"].s()?.let { runCatching { Instant.parse(it) }.getOrNull() }
        return Quote(last, price(s["preClosePrice"].d()), (s["volume"] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull, t)
    }

    fun indexQuote(body: String): Quote? {
        val p = toolPayload(body)
        val i = p["index"] as? JsonObject ?: return null
        val last = price(i["last"].d()) ?: return null
        val t = i["timeVal"].s()?.let { runCatching { LocalDateTime.parse(it, INDEX_TS).atZone(IST).toInstant() }.getOrNull() }
            ?: p["updatedAt"].s()?.let { runCatching { Instant.parse(it) }.getOrNull() }
        return Quote(last, price(i["previousClose"].d()), null, t)
    }

    data class History(val candles: List<Candle>, val nextEndDate: LocalDate?)

    /** Daily bars, oldest first. Bars with impossible OHLC are dropped rather than repaired. */
    fun history(body: String): History {
        val p = toolPayload(body)
        val rows = (p["data"] as? JsonArray).orEmpty().mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            if (o["series"].s()?.let { it != "EQ" } == true) return@mapNotNull null
            val date = o["date"].s()?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@mapNotNull null
            val open = o["open"].d(); val high = o["high"].d(); val low = o["low"].d(); val close = o["close"].d()
            if (open == null || high == null || low == null || close == null || close <= 0) return@mapNotNull null
            runCatching { Candle(date.atStartOfDay(IST).toInstant(), open, high, low, close, (o["volume"] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull ?: 0) }.getOrNull()
        }.distinctBy { it.time }.sortedBy { it.time }
        val next = p["next_end_date"].s()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        return History(rows, next)
    }
}
