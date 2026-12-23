package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.nse.NseFallback
import `in`.smkt.vimana.data.nse.NseMcpClient
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class NseFallbackTest {
    private lateinit var db: VimanaDatabase
    private lateinit var server: HttpServer
    private val calls = CopyOnWriteArrayList<String>()
    private val ist = ZoneId.of("Asia/Kolkata")

    private fun wrap(inner: String) = """{"jsonrpc":"2.0","id":1,"result":{"content":[{"type":"text","text":${JsonPrimitive(inner)}}],"isError":false}}"""

    @Before fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val req = ex.requestBody.readBytes().decodeToString()
            calls += ex.requestURI.path + " " + req
            val resp = when {
                "cm_get_stock_quote" in req -> wrap("""{"stock":{"symbol":"HAL","lastTradedPrice":5484.5,"preClosePrice":5475.0,"volume":573993,"latestTimestamp":"2026-12-11 15:30:00"}}""")
                "NIFTY 50" in req -> wrap("""{"index":{"indexName":"NIFTY 50","last":25921.8,"previousClose":25719.45,"timeVal":"11-Dec-2026 15:30"}}""")
                "INDIA VIX" in req -> """{"jsonrpc":"2.0","id":1,"result":{"content":[{"type":"text","text":"Index not found"}],"isError":true}}"""
                "get_stock_history" in req && "2026-11-10" !in req -> wrap("""{"data":[
                    {"series":"EQ","open":4999,"high":5055,"low":4921.1,"close":4949,"volume":843514,"date":"2026-11-11"},
                    {"series":"EQ","open":4962,"high":5017.9,"low":4736.6,"close":4843.4,"volume":2596682,"date":"2026-11-12"}],"next_end_date":"2026-11-10"}""")
                "get_stock_history" in req -> wrap("""{"data":[],"next_end_date":null}""")
                else -> wrap("{}")
            }.toByteArray()
            ex.sendResponseHeaders(200, resp.size.toLong()); ex.responseBody.use { it.write(resp) }
        }
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), VimanaDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun tearDown() { db.close(); server.stop(0) }

    private fun fallback() = NseFallback(db, NseMcpClient(baseUrl = "http://127.0.0.1:${server.address.port}"))

    @Test fun quotesStoredWithNseLabelAndNeverReplaceNewer() = runTest {
        val newer = java.time.LocalDateTime.of(2026, 12, 11, 15, 45).atZone(ist).toInstant().toEpochMilli()
        db.market().upsertQuotes(listOf(QuoteEntity(MarketKeys.NIFTY_50, 2600000, null, null, null, null, "Upstox", newer)))
        val errors = fallback().refresh(quotes = true, daily = false)
        assertTrue(errors.toString(), errors.isEmpty())
        val q = db.market().observeQuotes().first().associateBy { it.instrumentKey }
        assertEquals(548450L, q.getValue(MarketKeys.SPOT).lastPaise)
        assertEquals("NSE (delayed)", q.getValue(MarketKeys.SPOT).source)
        assertEquals("newer Upstox value kept", "Upstox", q.getValue(MarketKeys.NIFTY_50).source)
        assertTrue("missing VIX stays missing", MarketKeys.INDIA_VIX !in q)
        assertTrue(calls.all { it.startsWith("/cmmkt/mcp") })
    }

    @Test fun dailyHistoryFillsOnlyMissingDays() = runTest {
        val d11 = LocalDate.of(2026, 11, 11).atStartOfDay(ist).toInstant().toEpochMilli()
        db.market().upsertCandles(listOf(CandleEntity(MarketKeys.SPOT, "1d", d11, 1.0, 2.0, 0.5, 1.5, 10, null, "Upstox", 1)))
        fallback().refresh(quotes = false, daily = true)
        val c = db.market().observeCandles(MarketKeys.SPOT, "1d").first().sortedBy { it.timeMillis }
        assertEquals(2, c.size)
        assertEquals("Upstox", c[0].source)
        assertEquals(1.5, c[0].close, 0.0)
        assertEquals("NSE (delayed)", c[1].source)
        assertTrue("pages back using next_end_date", calls.any { "2026-11-10" in it })
    }

    @Test fun aBackgroundRefreshReadsOnlyTheLatestPage() = runTest {
        fallback().refresh(quotes = false, daily = true, dailyChunks = NseFallback.RECENT)
        assertTrue(db.market().observeCandles(MarketKeys.SPOT, "1d").first().any { it.source == "NSE (delayed)" })
        assertTrue("no older page is fetched", calls.none { "2026-11-10" in it })
    }
}
