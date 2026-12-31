package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.upstox.MarketDataRepository
import `in`.smkt.vimana.data.upstox.UpstoxClient
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

/** Runs the refresh pipeline against a local fake Upstox server using documented response shapes. */
@RunWith(RobolectricTestRunner::class)
class MarketDataRepositoryTest {
    private lateinit var db: VimanaDatabase
    private lateinit var server: HttpServer
    private val seen = CopyOnWriteArrayList<Triple<String, String, String?>>() // method, path+query, auth
    private var expiry = LocalDate.now().plusDays(20)
    private var nextExpiry: LocalDate? = null
    /** Before 09:15 Upstox has no intraday session yet; simulate the call failing. */
    @Volatile private var intradayFails = false
    @Volatile private var futureDailyFails = false
    /** Upstox adds a day to its daily history only the next morning; until then the day is in the intraday service alone. */
    @Volatile private var historyLags = false
    @Volatile private var intradayClose = 4801.0

    private fun nextFuture() = nextExpiry?.let {
        """,{"name":"HAL","segment":"NSE_FO","exchange":"NSE","instrument_key":"NSE_FO|22222","trading_symbol":"HAL FUT",
             "lot_size":150,"instrument_type":"FUT","expiry":"$it","underlying_symbol":"HAL"}"""
    }.orEmpty()

    private fun route(path: String, query: String): Pair<Int, String> = when {
        path == "/v2/instruments/search" && "segments=EQ" in query -> 200 to """{"status":"success","data":[
            {"name":"HINDUSTAN AERONAUTICS LTD","segment":"NSE_EQ","exchange":"NSE","isin":"INE066F01020","instrument_type":"EQ",
             "instrument_key":"NSE_EQ|INE066F01020","lot_size":1,"trading_symbol":"HAL"}]}"""
        path == "/v2/instruments/search" -> 200 to """{"status":"success","data":[
            {"name":"HAL","segment":"NSE_FO","exchange":"NSE","instrument_key":"NSE_FO|12345","trading_symbol":"HAL FUT",
             "lot_size":150,"instrument_type":"FUT","expiry":"$expiry","underlying_symbol":"HAL"}${nextFuture()}]}"""
        path == "/v3/market-quote/quotes" -> 200 to """{"status":"success","data":{
            "NSE_EQ:HAL":{"instrument_token":"NSE_EQ|INE066F01020","last_price":4805.2,"prev_close_price":4790.5,"volume":1000,"timestamp":"2026-12-11T10:15:00.000+05:30"},
            "NSE_FO:HAL FUT":{"instrument_token":"NSE_FO|12345","last_price":4830.0,"prev_close_price":4800,"volume":50,"oi":9000,"previous_oi":8000},
            "NSE_INDEX:Nifty 50":{"instrument_token":"NSE_INDEX|Nifty 50","last_price":26000.5,"prev_close_price":25900}}}"""
        path == "/v2/market/holidays" -> 200 to """{"status":"success","data":[
            {"date":"2026-12-25","description":"Christmas","holiday_type":"TRADING_HOLIDAY","closed_exchanges":["NSE","NFO"],"open_exchanges":[]}]}"""
        path.startsWith("/v2/news") -> 403 to """{"status":"error","errors":[{"errorCode":"UDAPI1","message":"Not permitted"}]}"""
        path.startsWith("/v2/option/chain") -> 200 to """{"status":"success","data":[
            {"expiry":"$expiry","strike_price":4400,"underlying_spot_price":4805.2,
             "call_options":{"market_data":{"ltp":0,"volume":0,"oi":0,"prev_oi":0},"option_greeks":{"iv":0}},
             "put_options":{"market_data":{"ltp":10.0,"volume":500,"oi":90000,"prev_oi":75000},"option_greeks":{"iv":36.5}}}]}"""
        intradayFails && path.contains("historical-candle/intraday") -> 400 to """{"status":"error","errors":[{"message":"no intraday data"}]}"""
        futureDailyFails && "NSE_FO" in path && "/days/" in path -> 400 to """{"status":"error","errors":[{"message":"no data"}]}"""
        path.contains("historical-candle/intraday") && path.endsWith("/days/1") -> 200 to
            """{"status":"success","data":{"candles":[["2026-12-10T09:15:00+05:30",4790,4850,4770,$intradayClose,1900,0]]}}"""
        historyLags && "/days/" in path -> 200 to """{"status":"success","data":{"candles":[["2026-12-09T00:00:00+05:30",4780,4800,4760,4790.5,1500,0]]}}"""
        path.contains("historical-candle") -> 200 to """{"status":"success","data":{"candles":[["2026-12-10T00:00:00+05:30",4790,4850,4770,4805.2,2000,0]]}}"""
        path.contains("key-ratios") -> 200 to """{"status":"success","data":[{"name":"P/E","company_value":38.2}]}"""
        path.contains("income-statement") -> 200 to """{"status":"success","data":{}}"""
        else -> 404 to """{"status":"error","errors":[{"message":"not found"}]}"""
    }

    @Before fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            seen += Triple(ex.requestMethod, ex.requestURI.rawPath + "?" + (ex.requestURI.rawQuery ?: ""), ex.requestHeaders.getFirst("Authorization"))
            val (code, body) = route(ex.requestURI.path, ex.requestURI.rawQuery ?: "")
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong()); ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, VimanaDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun tearDown() { db.close(); server.stop(0) }

    private fun repo() = MarketDataRepository(db, UpstoxClient(token = { "test-token-abcdefghijklmnopqrstuvwxyz" }, baseUrl = "http://127.0.0.1:${server.address.port}"))

    @Test fun refreshStoresDataAndIsolatesFailures() = runTest {
        val r = repo().refresh(includeSlow = true)
        val quotes = db.market().observeQuotes().first().associateBy { it.instrumentKey }
        assertEquals(480520L, quotes.getValue(MarketKeys.SPOT).lastPaise)
        assertEquals(2600050L, quotes.getValue(MarketKeys.NIFTY_50).lastPaise)
        assertTrue("futures quote mapped to our key", quotes.keys.any { MarketKeys.isHalFuture(it) })
        assertTrue("VIX missing from response must not be invented", MarketKeys.INDIA_VIX !in quotes)
        assertTrue("news failure reported: ${r.errors}", r.errors.any { it.startsWith("News") })
        assertTrue("other parts still succeeded: ${r.errors}", r.errors.none { it.startsWith("Quotes") || it.startsWith("Option chain") })
    }

    @Test fun preMarketDailyBarsAreStoredEvenWhenIntradayFails() = runTest {
        intradayFails = true
        val r = repo().refresh(includeSlow = false)
        val future = db.market().allQuoteKeys().first { MarketKeys.isHalFuture(it) }
        assertTrue("future daily bars stored: ${r.errors}", db.market().candles(future, "1d").isNotEmpty())
        assertTrue("spot daily bars stored", db.market().candles(MarketKeys.SPOT, "1d").isNotEmpty())
        assertTrue("intraday failure still reported: ${r.errors}", r.errors.any { it.startsWith("Signal candles") })
        assertTrue(r.errors.none { it.startsWith("Signal daily") })
    }

    @Test fun halDailyBarsAreStoredEvenWhenTheFuturesCallFails() = runTest {
        futureDailyFails = true
        val r = repo().refresh(includeSlow = false)
        assertTrue("the trend signal needs these: ${r.errors}", db.market().candles(MarketKeys.SPOT, "1d").isNotEmpty())
        assertTrue("the futures failure is still reported", r.errors.any { it.startsWith("Signal daily") })
    }

    @Test fun todaysDailyBarIsStoredOnlyAfterTheClose() = runTest {
        // The fake server's daily bar is dated 10 Dec 2026.
        fun at(h: Int, m: Int) = MarketDataRepository(db, UpstoxClient(token = { "test-token-abcdefghijklmnopqrstuvwxyz" },
            baseUrl = "http://127.0.0.1:${server.address.port}"), clock = { LocalDate.of(2026, 12, 10).atTime(h, m).atZone(IST) })
        at(11, 0).refresh(includeSlow = false)
        assertTrue("a half-finished day is not a daily close", db.market().candles(MarketKeys.SPOT, "1d").isEmpty())
        // Review 2026-12-29: the closing auction (15:30 to 15:45) sets the official close, so 15:30 is too early.
        at(15, 44).refresh(includeSlow = false)
        assertTrue("the closing auction is still running", db.market().candles(MarketKeys.SPOT, "1d").isEmpty())
        at(15, 50).refresh(includeSlow = false)
        assertEquals(1, db.market().candles(MarketKeys.SPOT, "1d").size)
    }

    /** 1.21.0: closing-price alerts would otherwise wait for the next morning. */
    @Test fun todaysCloseIsStoredTheSameEveningAndCorrectedByTheHistoryLater() = runTest {
        historyLags = true
        fun at(day: Int, h: Int, m: Int) = MarketDataRepository(db, UpstoxClient(token = { "test-token-abcdefghijklmnopqrstuvwxyz" },
            baseUrl = "http://127.0.0.1:${server.address.port}"), clock = { LocalDate.of(2026, 12, day).atTime(h, m).atZone(IST) })
        suspend fun closes() = db.market().candles(MarketKeys.SPOT, "1d").map { it.close }
        at(10, 15, 44).refresh(includeSlow = false)
        assertEquals("the close is not known yet", listOf(4790.5), closes())
        at(10, 15, 50).refresh(includeSlow = false)
        assertEquals(listOf(4790.5, 4801.0), closes())
        intradayClose = 4803.0
        at(10, 16, 5).refresh(includeSlow = false)
        assertEquals("a later price for the same evening replaces it", listOf(4790.5, 4803.0), closes())
        historyLags = false
        at(11, 8, 15).refresh(includeSlow = false)
        assertEquals("one bar for the day, now with the official close", listOf(4790.5, 4805.2), closes())
    }

    @Test fun holidaysAreFetchedAndPeersThatCannotBeFoundAreSkipped() = runTest {
        var got: Map<LocalDate, String>? = null
        val r = MarketDataRepository(db, UpstoxClient(token = { "test-token-abcdefghijklmnopqrstuvwxyz" }, baseUrl = "http://127.0.0.1:${server.address.port}")) { got = it }
            .refresh(includeSlow = true)
        assertEquals(mapOf(LocalDate.of(2026, 12, 25) to "Christmas"), got)
        assertTrue("peer search found only HAL, so no peer quotes are invented", db.market().observeQuotes().first().none { it.instrumentKey.startsWith("BEL") })
        assertTrue(r.errors.none { it.startsWith("Peers") || it.startsWith("Holidays") })
    }

    /** Review 2026-12-26: only a manual refresh loaded them, so last year's list was used after 1 January. */
    @Test fun backgroundRefreshLoadsHolidaysWhenThisYearsAreMissing() = runTest {
        var stored: Map<LocalDate, String>? = null
        val repo = MarketDataRepository(db, UpstoxClient(token = { "test-token-abcdefghijklmnopqrstuvwxyz" }, baseUrl = "http://127.0.0.1:${server.address.port}"),
            needsHolidays = { stored == null }) { stored = it }
        fun asked() = seen.count { "/market/holidays" in it.second }
        repo.refresh(includeSlow = false)
        assertEquals(mapOf(LocalDate.of(2026, 12, 25) to "Christmas"), stored)
        repo.refresh(includeSlow = false)
        assertEquals("not asked again once stored", 1, asked())
    }

    /** The nearest future ends today, so tomorrow's ideas need the next one's bars. */
    @Test fun onExpiryDayTheNextFuturesBarsAreStoredToo() = runTest {
        expiry = LocalDate.now(IST)
        nextExpiry = expiry.plusDays(28)
        repo().refresh(includeSlow = false)
        val next = "HAL:FUTURE:$nextExpiry"
        assertTrue("one-minute bars", db.market().candles(next, "1m").isNotEmpty())
        assertTrue("daily bars", db.market().candles(next, "1d").isNotEmpty())
    }

    @Test fun onlyReadOnlyGetsWithBearerToken() = runTest {
        repo().refresh(includeSlow = true)
        assertTrue(seen.isNotEmpty())
        assertTrue(seen.all { it.first == "GET" })
        assertTrue(seen.all { it.third == "Bearer test-token-abcdefghijklmnopqrstuvwxyz" })
        assertTrue("no order, portfolio or user endpoints", seen.none { Regex("/(order|portfolio|user|charges)").containsMatchIn(it.second) })
    }

    @Test fun badTokenGivesClearError() = runTest {
        server.removeContext("/")
        server.createContext("/") { ex ->
            val b = """{"status":"error","errors":[{"errorCode":"UDAPI100050","message":"Invalid token used to access API"}]}""".toByteArray()
            ex.sendResponseHeaders(401, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        val r = repo().refresh()
        assertEquals(1, r.errors.size)
        assertTrue(r.errors[0], r.errors[0].contains("token", ignoreCase = true))
        assertTrue(db.market().observeQuotes().first().isEmpty())
    }
}
