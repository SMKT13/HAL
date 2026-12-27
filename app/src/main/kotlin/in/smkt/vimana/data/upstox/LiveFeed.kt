package `in`.smkt.vimana.data.upstox

import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.upstox.FeedDecoder
import `in`.smkt.vimana.core.upstox.UpstoxException
import `in`.smkt.vimana.core.upstox.UpstoxParser
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.UUID
import java.util.concurrent.TimeUnit
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import kotlinx.coroutines.CancellationException

/**
 * Live prices from the Upstox Market Data Feed V3 while the app is open. Read-only: the socket
 * only ever sends a subscription request. Ticks are batched into the quotes table about once
 * a second, so every screen keeps reading the database as before.
 */
class LiveFeed(
    private val db: VimanaDatabase,
    private val client: UpstoxClient,
    private val market: MarketDataRepository,
    private val http: OkHttpClient = OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build(),
    private val inMarketHours: suspend () -> Boolean,
    /** Only tests may allow a plain ws:// URL. */
    private val requireSecureFeed: Boolean = true,
    /** Called after ticks are stored (about once a second while prices move). */
    private val onTicks: suspend () -> Unit = {},
) {
    enum class State { OFF, CONNECTING, LIVE, WAITING, ERROR }
    data class Status(val state: State, val message: String? = null)

    private val _status = MutableStateFlow(Status(State.OFF))
    private val _marketStatus = MutableStateFlow<String?>(null)
    /** NSE equity segment status from the exchange feed (e.g. NORMAL_OPEN); null until received. */
    val marketStatus: StateFlow<String?> = _marketStatus
    val status: StateFlow<Status> = _status

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    fun stop() {
        job?.cancel(); job = null
        _marketStatus.value = null
        _status.value = Status(State.OFF)
    }

    private suspend fun run() {
        var failures = 0
        while (scope.isActive) {
            if (!inMarketHours()) { _status.value = Status(State.WAITING, "Market closed"); delay(60_000); continue }
            _status.value = Status(State.CONNECTING)
            val closedReason = try { session() } catch (e: UpstoxException) {
                if (e.httpCode == 401 || e.httpCode == 403) { _status.value = Status(State.ERROR, e.message); return }
                e.message
            } catch (e: CancellationException) { throw e } catch (e: Exception) { e.javaClass.simpleName }
            if (closedReason?.startsWith("rejected") == true) { _status.value = Status(State.ERROR, "Upstox refused the live feed $closedReason"); return }
            if (_status.value.state == State.LIVE) failures = 0
            failures++
            val wait = (2_000L shl minOf(failures, 5)).coerceAtMost(60_000)
            _status.value = Status(State.WAITING, "Reconnecting: ${closedReason ?: "connection closed"}")
            delay(wait)
        }
    }

    /** One connection; returns when it closes. */
    private suspend fun session(): String? {
        val r = market.resolve()
        val keyMap = buildMap {
            put(r.equityKey, MarketKeys.SPOT)
            put(MarketDataRepository.NIFTY, MarketKeys.NIFTY_50)
            put(MarketDataRepository.VIX, MarketKeys.INDIA_VIX)
            r.futures.take(FEED_MONTHS).forEach { f ->
                put(f.instrumentKey, Instrument(MarketKeys.UNDERLYING, InstrumentType.FUTURE, f.expiry, lotSize = f.lotSize).key)
            }
        }
        val url = UpstoxParser.feedAuthorizeUri(client.get("/v3/feed/market-data-feed/authorize"), requireSecureFeed)
        val events = Channel<Any>(Channel.UNLIMITED) // ByteArray ticks, or String close reason
        val ws = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(FeedDecoder.subscribe(UUID.randomUUID().toString(), keyMap.keys.toList()).toByteString())
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { events.trySend(bytes.toByteArray()) }
            // Upstox is ending the feed: reconnect now. OkHttp calls onClosed only after our own close, sent below.
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { events.trySend("closed ($code)") }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { events.trySend("closed ($code)") }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                events.trySend(if (response?.code == 401 || response?.code == 403) "rejected (${response.code})" else t.javaClass.simpleName)
            }
        })
        try {
            val pending = mutableMapOf<String, FeedDecoder.Tick>()
            var lastFlush = System.currentTimeMillis()
            while (true) {
                val ev = withTimeoutOrNull(1_000) { events.receive() }
                when (ev) {
                    is ByteArray -> runCatching { FeedDecoder.decode(ev) }.getOrNull()?.let { resp ->
                        resp.ticks.forEach { (k, t) -> if (k in keyMap && t.ltp != null) pending[k] = t }
                        if (resp.ticks.isNotEmpty()) _status.value = Status(State.LIVE)
                        resp.segmentStatus["NSE_EQ"]?.let { _marketStatus.value = it }
                    }
                    is String -> { flush(pending, keyMap); return ev }
                }
                if (!inMarketHours()) { flush(pending, keyMap); return "market closed" }
                if (System.currentTimeMillis() - lastFlush >= 1_000) { flush(pending, keyMap); lastFlush = System.currentTimeMillis() }
            }
        } finally {
            ws.close(1000, null)
        }
    }

    private suspend fun flush(pending: MutableMap<String, FeedDecoder.Tick>, keyMap: Map<String, String>) {
        if (pending.isEmpty()) return
        val existing = db.market().observeQuotes().first().associateBy { it.instrumentKey }
        val now = System.currentTimeMillis()
        db.market().upsertQuotes(pending.mapNotNull { (k, t) ->
            val ours = keyMap[k] ?: return@mapNotNull null
            val old = existing[ours]
            QuoteEntity(
                ours, Paise.ofRupees(t.ltp!!).value,
                t.previousClose?.let { Paise.ofRupees(it).value } ?: old?.previousClosePaise,
                old?.volume, t.oi?.toLong() ?: old?.openInterest, old?.previousOpenInterest,
                SOURCE, t.lastTradeMillis ?: now,
            )
        })
        pending.clear()
        onTicks()
    }

    companion object {
        const val SOURCE = "Upstox live"

        /** Near, next and far: the roll planner compares near with far, so both must be live. */
        private const val FEED_MONTHS = 3
    }
}
