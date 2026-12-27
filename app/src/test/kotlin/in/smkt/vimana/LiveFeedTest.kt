package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.upstox.ProtoWriter
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.upstox.LiveFeed
import `in`.smkt.vimana.data.upstox.MarketDataRepository
import `in`.smkt.vimana.data.upstox.UpstoxClient
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class LiveFeedTest {
    private lateinit var db: VimanaDatabase
    private val server = MockWebServer()
    private val subscriptions = CopyOnWriteArrayList<String>()
    private val expiry = LocalDate.now().plusDays(20)
    @Volatile private var authStatus = 200
    @Volatile private var closesAfterFirstTick = false

    private fun ltpcFeed(ltp: Double, cp: Double) =
        ProtoWriter().bytes(1, ProtoWriter().double(1, ltp).int(2, 1797152400000).double(4, cp).build()).build()
    private fun entry(k: String, feed: ByteArray) = ProtoWriter().string(1, k).bytes(2, feed).build()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val q = request.url.query ?: ""
                return when {
                    path == "/v2/instruments/search" && "segments=EQ" in q -> MockResponse.Builder().body("""{"status":"success","data":[
                        {"isin":"INE066F01020","instrument_type":"EQ","instrument_key":"NSE_EQ|INE066F01020","lot_size":1,"trading_symbol":"HAL"}]}""").build()
                    path == "/v2/instruments/search" -> MockResponse.Builder().body("""{"status":"success","data":[
                        {"instrument_key":"NSE_FO|12345","trading_symbol":"HAL FUT","lot_size":150,"instrument_type":"FUT","expiry":"$expiry","underlying_symbol":"HAL"},
                        {"instrument_key":"NSE_FO|22222","trading_symbol":"HAL FUT","lot_size":150,"instrument_type":"FUT","expiry":"${expiry.plusDays(28)}","underlying_symbol":"HAL"},
                        {"instrument_key":"NSE_FO|33333","trading_symbol":"HAL FUT","lot_size":150,"instrument_type":"FUT","expiry":"${expiry.plusDays(56)}","underlying_symbol":"HAL"}]}""").build()
                    path == "/v3/feed/market-data-feed/authorize" -> if (authStatus != 200)
                        MockResponse.Builder().code(authStatus).body("""{"status":"error","errors":[{"message":"Invalid token"}]}""").build()
                    else MockResponse.Builder().body("""{"status":"success","data":{"authorized_redirect_uri":"ws://${server.hostName}:${server.port}/feed?code=one-time"}}""").build()
                    path == "/feed" -> MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                            subscriptions += bytes.utf8()
                            val msg = ProtoWriter().int(1, 1)
                                .bytes(2, entry("NSE_EQ|INE066F01020", ltpcFeed(5484.5, 5475.0)))
                                .bytes(2, entry("NSE_INDEX|Nifty 50", ltpcFeed(25921.8, 25719.45)))
                                .bytes(2, entry("NSE_EQ|SOMETHING_ELSE", ltpcFeed(1.0, 1.0)))
                                .build()
                            webSocket.send(msg.toByteString())
                            if (closesAfterFirstTick) webSocket.close(1001, "restarting")
                        }
                        override fun onOpen(webSocket: WebSocket, response: Response) {}
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
                    }).build()
                    else -> MockResponse.Builder().code(404).body("{}").build()
                }
            }
        }
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), VimanaDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun tearDown() { db.close(); server.close() }

    private fun feed(): LiveFeed {
        val client = UpstoxClient(token = { "test-token-abcdefghijklmnopqrstuvwxyz" }, baseUrl = "http://${server.hostName}:${server.port}")
        return LiveFeed(db, client, MarketDataRepository(db, client), inMarketHours = { true }, requireSecureFeed = false)
    }

    @Test fun streamsTicksIntoQuotes() = runBlocking {
        val f = feed()
        f.start()
        try {
            val quotes = withTimeout(15_000) {
                db.market().observeQuotes().first { qs -> qs.any { it.instrumentKey == MarketKeys.SPOT } && qs.any { it.instrumentKey == MarketKeys.NIFTY_50 } }
            }.associateBy { it.instrumentKey }
            assertEquals(548450L, quotes.getValue(MarketKeys.SPOT).lastPaise)
            assertEquals(547500L, quotes.getValue(MarketKeys.SPOT).previousClosePaise)
            assertEquals(LiveFeed.SOURCE, quotes.getValue(MarketKeys.SPOT).source)
            assertEquals("unsubscribed keys ignored", 2, quotes.size)
            assertEquals(LiveFeed.State.LIVE, f.status.value.state)
            val sub = subscriptions.first()
            assertTrue(sub, sub.contains("\"method\":\"sub\"") && sub.contains("\"mode\":\"ltpc\""))
            assertTrue(sub.contains("NSE_EQ|INE066F01020") && sub.contains("NSE_FO|12345") && sub.contains("NSE_INDEX|India VIX"))
            assertTrue("the far month is live too, for the roll planner", sub.contains("NSE_FO|33333"))
        } finally { f.stop(); Thread.sleep(500) }
    }

    /** Review 2026-12-26: a feed closed by Upstox kept saying Live, with no new prices, until a ping failed 40 seconds later. */
    @Test fun reconnectsAsSoonAsUpstoxClosesTheFeed() = runBlocking {
        closesAfterFirstTick = true
        val f = feed()
        f.start()
        try {
            withTimeout(15_000) { f.status.first { it.state == LiveFeed.State.LIVE } }
            withTimeout(5_000) { f.status.first { it.state == LiveFeed.State.WAITING } }
            closesAfterFirstTick = false
            withTimeout(15_000) { f.status.first { it.state == LiveFeed.State.LIVE } }
            assertEquals("subscribed again", 2, subscriptions.size)
        } finally { f.stop(); Thread.sleep(500) }
    }

    @Test fun rejectedTokenStopsRetrying() = runBlocking {
        authStatus = 401
        val f = feed()
        f.start()
        try {
            val s = withTimeout(15_000) { f.status.first { it.state == LiveFeed.State.ERROR } }
            assertTrue(s.message ?: "", (s.message ?: "").isNotEmpty())
        } finally { f.stop() }
    }
}
