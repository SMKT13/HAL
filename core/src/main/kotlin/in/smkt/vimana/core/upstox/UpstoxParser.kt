package `in`.smkt.vimana.core.upstox

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.DataStamp
import `in`.smkt.vimana.core.market.OptionChain
import `in`.smkt.vimana.core.market.OptionChainRow
import `in`.smkt.vimana.core.money.Paise
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

/** Thrown when Upstox returns an error or a body that does not match the documented format. */
class UpstoxException(message: String, val httpCode: Int? = null, cause: Throwable? = null) : Exception(message, cause)

/**
 * Parses Upstox v2/v3 REST responses (formats from upstox.com/developer/api-documentation).
 * Parsing is strict about required fields: a missing price is reported as missing, never as zero.
 */
object UpstoxParser {
    const val SOURCE = "Upstox"
    private val json = Json { ignoreUnknownKeys = true }

    data class SearchResult(
        val instrumentKey: String, val tradingSymbol: String, val instrumentType: String, val isin: String?,
        val lotSize: Int, val expiry: LocalDate?, val strike: Double?, val underlyingSymbol: String?,
    )

    data class QuoteResult(
        val instrumentKey: String, val lastPrice: Paise, val previousClose: Paise?, val volume: Long?,
        val oi: Long?, val previousOi: Long?, val timestamp: Instant?,
    )

    data class Ratio(val name: String, val value: Double)
    data class Statement(val category: String, val period: String, val value: Double)
    data class NewsItem(val heading: String, val summary: String?, val link: String?, val publishedMillis: Long)

    /** "data" as an array; null or missing (Upstox sends `"data": null` when there is nothing) is empty. */
    private fun dataArray(body: String): JsonArray = root(body)["data"] as? JsonArray ?: JsonArray(emptyList())

    /** "data" as an object; null or missing is empty. */
    private fun dataObject(body: String): JsonObject = root(body)["data"] as? JsonObject ?: JsonObject(emptyMap())

    private fun root(body: String): JsonObject {
        val o = try { json.parseToJsonElement(body).jsonObject } catch (e: IllegalArgumentException) { throw UpstoxException("Unreadable response from Upstox", cause = e) }
        val status = o["status"]?.str()
        if (status != "success") {
            val err = (o["errors"] as? JsonArray)?.firstOrNull()?.jsonObject
            throw UpstoxException(err?.get("message")?.str() ?: "Upstox returned status '$status'")
        }
        return o
    }

    private fun JsonElement.str(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonObject.d(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
    private fun JsonObject.s(k: String): String? = this[k]?.str()
    private fun rupees(x: Double?): Paise? = x?.takeIf { it.isFinite() }?.let { Paise.ofRupees(it) }

    /** One-time wss:// URL from /v3/feed/market-data-feed/authorize. */
    fun feedAuthorizeUri(body: String, requireSecure: Boolean = true): String {
        val d = root(body)["data"] as? JsonObject ?: throw UpstoxException("Feed authorisation returned no data")
        val u = d.s("authorized_redirect_uri") ?: d.s("authorizedRedirectUri") ?: throw UpstoxException("Feed authorisation returned no URL")
        if (requireSecure && !u.startsWith("wss://")) throw UpstoxException("Feed URL is not secure")
        return u
    }

    /**
     * NSE F&O trading holidays from /v2/market/holidays: TRADING_HOLIDAY entries whose closed exchanges
     * include NFO (or NSE when NFO is not listed). Settlement holidays and special timings are not closures.
     */
    fun holidays(body: String): Map<LocalDate, String> = (root(body)["data"] as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        if (o.s("holiday_type") != "TRADING_HOLIDAY") return@mapNotNull null
        val closed = (o["closed_exchanges"] as? JsonArray).orEmpty().mapNotNull { it.str() }
        if ("NFO" !in closed && "NSE" !in closed) return@mapNotNull null
        val d = o.s("date")?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null
        d to (o.s("description") ?: "Holiday")
    }.toMap()

    fun search(body: String): List<SearchResult> = dataArray(body).map { it.jsonObject }.mapNotNull { o ->
        val key = o.s("instrument_key") ?: return@mapNotNull null
        SearchResult(
            key, o.s("trading_symbol") ?: "", o.s("instrument_type") ?: "", o.s("isin"),
            o.l("lot_size")?.toInt() ?: 1, o.s("expiry")?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() },
            o.d("strike_price"), o.s("underlying_symbol"),
        )
    }

    /** v3 full market quote. The response is keyed by symbol, so results are matched by `instrument_token`. */
    fun quotes(body: String): List<QuoteResult> = dataObject(body).values.mapNotNull { e ->
        val o = e.jsonObject
        val key = o.s("instrument_token") ?: return@mapNotNull null
        val last = rupees(o.d("last_price")) ?: return@mapNotNull null
        val prev = rupees(o.d("prev_close_price")) ?: (o["ohlc"] as? JsonObject)?.let { rupees(it.d("close")) }
        val ts = o.l("last_trade_time")?.let { Instant.ofEpochMilli(it) } ?: o.s("timestamp")?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }
        QuoteResult(key, last, prev, o.l("volume"), o.l("oi"), o.l("previous_oi"), ts)
    }

    /** Candles arrive newest first as [timestamp, open, high, low, close, volume, oi]; returned oldest first. */
    fun candles(body: String): List<Candle> {
        val arr = dataObject(body)["candles"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { row ->
            val a = row.jsonArray
            if (a.size < 6) return@mapNotNull null
            val t = runCatching { OffsetDateTime.parse(a[0].jsonPrimitive.content).toInstant() }.getOrNull() ?: return@mapNotNull null
            val v = (1..4).map { a[it].jsonPrimitive.doubleOrNull ?: return@mapNotNull null }
            runCatching {
                Candle(t, v[0], v[1], v[2], v[3], a[5].jsonPrimitive.doubleOrNull?.toLong() ?: 0, a.getOrNull(6)?.jsonPrimitive?.doubleOrNull?.toLong())
            }.getOrNull()
        }.sortedBy { it.time }
    }

    /**
     * v2 put/call option chain. IV is reported in percent and converted to a fraction.
     * A zero LTP with zero volume is treated as "no trade", not as a price of zero.
     */
    fun optionChain(body: String, underlying: String, lotSize: Int, asOf: Instant): OptionChain? {
        val rows = dataArray(body).map { it.jsonObject }
        if (rows.isEmpty()) return null
        val first = rows.first()
        val expiry = first.s("expiry")?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
            ?: throw UpstoxException("Option chain has no expiry date")
        val spot = rupees(first.d("underlying_spot_price")) ?: throw UpstoxException("Option chain has no underlying price")
        fun side(o: JsonObject?): List<Any?> {
            val md = o?.get("market_data") as? JsonObject
            val g = o?.get("option_greeks") as? JsonObject
            val ltp = md?.d("ltp")
            val vol = md?.l("volume")
            val oi = md?.l("oi")
            val prevOi = md?.l("prev_oi")
            val traded = ltp != null && (ltp > 0 || (vol ?: 0) > 0)
            return listOf(if (traded) rupees(ltp) else null, oi, if (oi != null && prevOi != null) oi - prevOi else null, vol, g?.d("iv")?.takeIf { it > 0 }?.div(100.0),
                rupees(md?.d("close_price")?.takeIf { it > 0 }))
        }
        val out = rows.mapNotNull { r ->
            val strike = rupees(r.d("strike_price")) ?: return@mapNotNull null
            val c = side(r["call_options"] as? JsonObject)
            val p = side(r["put_options"] as? JsonObject)
            OptionChainRow(strike, c[0] as Paise?, c[1] as Long?, c[2] as Long?, c[3] as Long?, c[4] as Double?, p[0] as Paise?, p[1] as Long?, p[2] as Long?, p[3] as Long?, p[4] as Double?,
                callPrevClose = c[5] as Paise?, putPrevClose = p[5] as Paise?,
                callKey = (r["call_options"] as? JsonObject)?.s("instrument_key"), putKey = (r["put_options"] as? JsonObject)?.s("instrument_key"))
        }.sortedBy { it.strike.value }
        return OptionChain(underlying, expiry, spot, lotSize, out, DataStamp(SOURCE, asOf))
    }

    fun keyRatios(body: String): List<Ratio> = dataArray(body).mapNotNull { e ->
        val o = e.jsonObject
        val v = o.s("company_value")?.replace(",", "")?.toDoubleOrNull() ?: return@mapNotNull null
        Ratio(o.s("name") ?: return@mapNotNull null, v)
    }

    fun incomeStatement(body: String): List<Statement> {
        val data = dataObject(body)
        return (data["income_statement"] as? JsonArray).orEmpty().flatMap { c ->
            val o = c.jsonObject
            val cat = o.s("category") ?: return@flatMap emptyList()
            (o["history"] as? JsonArray).orEmpty().mapNotNull { h ->
                val ho = h.jsonObject
                Statement(cat, ho.s("period") ?: return@mapNotNull null, ho.d("value") ?: ho.s("value")?.replace(",", "")?.toDoubleOrNull() ?: return@mapNotNull null)
            }
        }
    }

    /** Annual line items from income-statement with fs=true (e.g. "EPS - Basic"); category = the particular. */
    fun fullStatement(body: String): List<Statement> =
        (dataObject(body)["full_statement"] as? JsonArray).orEmpty().flatMap { c -> history(c.jsonObject, "particular") }

    /** Share holdings by category (promoters, fii, mutual_funds, other_dii, retail_and_other); value = % of shares. */
    fun shareHoldings(body: String): List<Statement> =
        (root(body)["data"] as? JsonArray).orEmpty().flatMap { c -> history(c.jsonObject, "category") }

    private fun history(o: JsonObject, nameKey: String): List<Statement> {
        val name = o.s(nameKey) ?: return emptyList()
        return (o["history"] as? JsonArray).orEmpty().mapNotNull { h ->
            val ho = h.jsonObject
            val value = ho.d("value") ?: ho.s("value")?.replace(",", "")?.toDoubleOrNull()
            val period = ho.s("period")
            if (value == null || period == null) null else Statement(name, period, value)
        }
    }

    fun news(body: String): List<NewsItem> = dataObject(body).values.flatMap { (it as? JsonArray).orEmpty() }.mapNotNull { e ->
        val o = e.jsonObject
        NewsItem(o.s("heading")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null, o.s("summary"), o.s("article_link"), o.l("published_time") ?: return@mapNotNull null)
    }.distinctBy { it.heading.lowercase().filter(Char::isLetterOrDigit) }.sortedByDescending { it.publishedMillis }
}
