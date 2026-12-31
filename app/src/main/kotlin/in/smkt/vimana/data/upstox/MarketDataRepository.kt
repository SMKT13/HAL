package `in`.smkt.vimana.data.upstox

import kotlinx.coroutines.CancellationException
import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketHours
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.upstox.UpstoxException
import `in`.smkt.vimana.core.upstox.UpstoxParser
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.core.portfolio.MtmHistory
import kotlinx.coroutines.flow.first
import `in`.smkt.vimana.data.db.AnnouncementEntity
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.FundamentalEntity
import `in`.smkt.vimana.data.db.PeerRatioEntity
import `in`.smkt.vimana.core.fundamentals.Shareholding
import `in`.smkt.vimana.data.db.OptionChainRowEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.instrument
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.LabInterval

data class RefreshResult(
    val at: Instant,
    val errors: List<String>,
    /** Parts that failed; ALL when nothing could be fetched. */
    val failed: Set<String> = emptySet(),
) {
    val ok get() = errors.isEmpty()
    fun failed(part: String) = ALL in failed || part in failed

    /**
     * Whether NSE's daily history should fill in: on a full refresh when Upstox's failed, and on a background one only
     * when HAL's stored daily prices are also [stale], so the trend signal and its alerts keep working without a token.
     */
    fun needsDailyBackup(includeSlow: Boolean, stale: Boolean) = if (includeSlow) failed(DAILY) else failed(HAL_DAILY) && stale

    companion object { const val ALL = "*"; const val QUOTES = "Quotes"; const val DAILY = "Daily prices"; const val HAL_DAILY = "HAL daily" }
}

/**
 * Pulls market data from Upstox into the local database. Screens only ever read the database,
 * so the app works offline with the last stored values and their timestamps.
 */
class MarketDataRepository(
    private val db: VimanaDatabase,
    private val client: UpstoxClient,
    private val clock: () -> ZonedDateTime = { ZonedDateTime.now(IST) },
    /** True while this year's holidays are not stored: they are then loaded on a background refresh too. */
    private val needsHolidays: suspend () -> Boolean = { false },
    /** Receives NSE F&O trading holidays when they are fetched. */
    private val onHolidays: suspend (Map<LocalDate, String>) -> Unit = {},
) {
    /** Upstox keys of the defence peers, found once by instrument search. */
    private val peerKeys = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val peerIsins = java.util.concurrent.ConcurrentHashMap<String, String>()

    data class Resolved(val equityKey: String, val isin: String?, val futures: List<UpstoxParser.SearchResult>)

    suspend fun resolve(): Resolved {
        val eq = UpstoxParser.search(client.get("/v2/instruments/search", mapOf("query" to "HAL", "exchanges" to "NSE", "segments" to "EQ", "records" to "10")))
            .firstOrNull { it.tradingSymbol.equals(MarketKeys.UNDERLYING, true) && it.instrumentType.equals("EQ", true) }
            ?: throw UpstoxException("Could not find HAL on NSE in Upstox instrument search")
        val today = LocalDate.now(IST)
        val futs = UpstoxParser.search(client.get("/v2/instruments/search", mapOf("query" to "HAL", "exchanges" to "NSE", "segments" to "FUT", "records" to "10")))
            .filter { it.instrumentType == "FUT" && it.underlyingSymbol.equals(MarketKeys.UNDERLYING, true) && it.expiry != null && !it.expiry!!.isBefore(today) }
            .sortedBy { it.expiry }
        return Resolved(eq.instrumentKey, eq.isin, futs)
    }

    /** Full refresh. Each part is independent: one failing part is reported but does not stop the others. */
    suspend fun refresh(includeSlow: Boolean = true): RefreshResult {
        val errors = mutableListOf<String>()
        val now = Instant.now()
        val r = try { resolve() } catch (e: UpstoxException) {
            return RefreshResult(now, listOf(e.message ?: "Instrument lookup failed"), setOf(RefreshResult.ALL))
        }
        val failed = mutableSetOf<String>()
        val futInstruments = r.futures.associate { it.instrumentKey to Instrument(MarketKeys.UNDERLYING, InstrumentType.FUTURE, it.expiry, lotSize = it.lotSize) }
        val lotSize = r.futures.firstOrNull()?.lotSize ?: 1

        suspend fun part(name: String, block: suspend () -> Unit) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: UpstoxException) {
                errors += "$name: ${e.message}"; failed += name
            } catch (e: Exception) {
                errors += "$name: ${e.javaClass.simpleName}"; failed += name
            }
        }

        part("Quotes") {
            val keyMap = mapOf(r.equityKey to MarketKeys.SPOT, NIFTY to MarketKeys.NIFTY_50, VIX to MarketKeys.INDIA_VIX) +
                futInstruments.mapValues { it.value.key }
            val quotes = UpstoxParser.quotes(client.get("/v3/market-quote/quotes", mapOf("instrument_key" to keyMap.keys.joinToString(","))))
            db.market().upsertQuotes(quotes.mapNotNull { q ->
                val ours = keyMap[q.instrumentKey] ?: return@mapNotNull null
                QuoteEntity(ours, q.lastPrice.value, q.previousClose?.value, q.volume, q.oi, q.previousOi, UpstoxParser.SOURCE, (q.timestamp ?: now).toEpochMilli())
            })
        }

        part("Peers") {
            for (sym in MarketKeys.PEERS) {
                if (peerKeys.containsKey(sym)) continue
                UpstoxParser.search(client.get("/v2/instruments/search", mapOf("query" to sym, "exchanges" to "NSE", "segments" to "EQ", "records" to "10")))
                    .firstOrNull { it.tradingSymbol.equals(sym, true) && it.instrumentType.equals("EQ", true) }
                    ?.let { peerKeys[sym] = it.instrumentKey; it.isin?.let { i -> peerIsins[sym] = i } }
            }
            val keyMap = peerKeys.entries.associate { (sym, k) -> k to MarketKeys.peerKey(sym) }
            if (keyMap.isNotEmpty()) {
                val quotes = UpstoxParser.quotes(client.get("/v3/market-quote/quotes", mapOf("instrument_key" to keyMap.keys.joinToString(","))))
                db.market().upsertQuotes(quotes.mapNotNull { q ->
                    val ours = keyMap[q.instrumentKey] ?: return@mapNotNull null
                    QuoteEntity(ours, q.lastPrice.value, q.previousClose?.value, q.volume, q.oi, q.previousOi, UpstoxParser.SOURCE, (q.timestamp ?: now).toEpochMilli())
                })
            }
        }

        val optionKeys = mutableMapOf<String, String>()
        part("Option chain") {
            val held = db.transactions().all().filter { !it.voided }.map { it.instrument() }
                .filter { it.underlying == MarketKeys.UNDERLYING && it.type.isOption }.mapNotNull { it.expiry }.toSet()
            // Near, next and far monthly expiries (the futures' expiries), plus any expiry an option position is held in.
            val expiries = (r.futures.take(MAX_EXPIRIES).mapNotNull { it.expiry } + held).filter { !it.isBefore(LocalDate.now(IST)) }.toSortedSet()
            for (exp in expiries) {
                // Each expiry's own lot size (from its future), so a revised lot size applies to the right contracts.
                val expLot = r.futures.firstOrNull { it.expiry == exp }?.lotSize ?: lotSize
                val chain = UpstoxParser.optionChain(
                    client.get("/v2/option/chain", mapOf("instrument_key" to r.equityKey, "expiry_date" to exp.toString())),
                    MarketKeys.UNDERLYING, expLot, now,
                ) ?: continue
                db.derivatives().upsertChain(chain.rows.map { row ->
                    OptionChainRowEntity(MarketKeys.UNDERLYING, chain.expiry.toEpochDay(), now.toEpochMilli(), row.strike.value, chain.underlyingPrice.value, expLot,
                        row.callLtp?.value, row.callOi, row.callOiChange, row.callVolume, row.callIv,
                        row.putLtp?.value, row.putOi, row.putOiChange, row.putVolume, row.putIv, UpstoxParser.SOURCE)
                })
                chain.rows.forEach { row ->
                    row.callKey?.let { optionKeys[Instrument(MarketKeys.UNDERLYING, InstrumentType.CALL, chain.expiry, row.strike).key] = it }
                    row.putKey?.let { optionKeys[Instrument(MarketKeys.UNDERLYING, InstrumentType.PUT, chain.expiry, row.strike).key] = it }
                }
                // Option positions are valued from the chain; strikes with no trade stay unpriced. A strike with no
                // volume today keeps an older time, so its price is never shown or used as today's (review finding 3).
                val stored = db.market().observeQuotes().first().associate { it.instrumentKey to (it.lastPaise to Instant.ofEpochMilli(it.asOfMillis)) }
                fun at(key: String, ltp: Long, vol: Long?) = MtmHistory.optionPriceTime(vol, ltp, stored[key], now, IST).toEpochMilli()
                db.market().upsertQuotes(chain.rows.flatMap { row ->
                    val ck = Instrument(MarketKeys.UNDERLYING, InstrumentType.CALL, chain.expiry, row.strike).key
                    val pk = Instrument(MarketKeys.UNDERLYING, InstrumentType.PUT, chain.expiry, row.strike).key
                    listOfNotNull(
                        row.callLtp?.let {
                            QuoteEntity(ck, it.value, row.callPrevClose?.value, row.callVolume, row.callOi,
                                row.callOi?.let { oi -> row.callOiChange?.let { oi - it } }, UpstoxParser.SOURCE, at(ck, it.value, row.callVolume))
                        },
                        row.putLtp?.let {
                            QuoteEntity(pk, it.value, row.putPrevClose?.value, row.putVolume, row.putOi,
                                row.putOi?.let { oi -> row.putOiChange?.let { oi - it } }, UpstoxParser.SOURCE, at(pk, it.value, row.putVolume))
                        },
                    )
                })
            }
            db.derivatives().deleteChainsBefore(now.minusSeconds(3 * 86400).toEpochMilli())
        }

        part("Intraday prices") {
            val today = LocalDate.now(IST)
            val hist = candles(r.equityKey, "minutes", 5, today.minusDays(7), today)
            val live = UpstoxParser.candles(client.get("/v3/historical-candle/intraday/${enc(r.equityKey)}/minutes/5"))
            store(MarketKeys.SPOT, "5m", (hist + live).distinctBy { it.time }, now)
        }

        // The trend signal and its alerts need these on every refresh; its own part, so a futures problem cannot stop it.
        var halHistory = emptyList<Candle>()
        part(RefreshResult.HAL_DAILY) {
            val today = LocalDate.now(IST)
            halHistory = candles(r.equityKey, "days", 1, today.minusDays(SIGNAL_SPOT_DAYS), today)
            store(MarketKeys.SPOT, "1d", halHistory, now)
        }

        // Upstox adds a day to the daily history only the next morning, around 7. Until then its close comes from the intraday
        // service, so the trend signal and the closing-price alert work the same evening. Kept at the history's time of day
        // (midnight), so the history's own bar replaces it.
        part("HAL close today") {
            val t = clock()
            if (t.toLocalTime().isBefore(MarketHours.CLOSE_KNOWN)) return@part
            val today = t.toLocalDate()
            if (halHistory.any { it.time.atZone(IST).toLocalDate() == today }) return@part
            val bar = UpstoxParser.candles(client.get("/v3/historical-candle/intraday/${enc(r.equityKey)}/days/1"))
                .lastOrNull { it.time.atZone(IST).toLocalDate() == today } ?: return@part
            store(MarketKeys.SPOT, "1d", listOf(bar.copy(time = today.atStartOfDay(IST).toInstant())), now)
        }

        // The pre-market rule needs the previous session's daily bars even on quick background refreshes.
        // Its own part, stored first: before 09:15 the intraday call below can fail, and that must not
        // stop the daily bars from being saved (it did, so no pre-market idea could be worked out).
        part("Signal daily") {
            val today = LocalDate.now(IST)
            for (f in signalFutures(r, today)) {
                store(futInstruments.getValue(f.instrumentKey).key, "1d", candles(f.instrumentKey, "days", 1, today.minusDays(SIGNAL_DAILY_DAYS), today), now)
            }
        }

        part("Signal candles") {
            // One-minute bars of the nearest future, used only to score v3 signals.
            val today = LocalDate.now(IST)
            for (f in signalFutures(r, today)) {
                val hist = candles(f.instrumentKey, "minutes", 1, today.minusDays(5), today)
                val live = UpstoxParser.candles(client.get("/v3/historical-candle/intraday/${enc(f.instrumentKey)}/minutes/1"))
                store(futInstruments.getValue(f.instrumentKey).key, "1m", (hist + live).distinctBy { it.time }, now)
            }
            // Bought-option signals still open are valued on the option's own one-minute bars.
            val openOptions = db.signals().all().filter { it.lockedAtMillis == null && it.levelSide != null }
                .map { Instrument(it.underlying, InstrumentType.valueOf(it.instrumentType), it.expiryEpochDay?.let(LocalDate::ofEpochDay),
                    it.strikePaise?.let { p -> Paise(p) }, it.lotSize).key }.distinct()
            for (key in openOptions) {
                val upKey = optionKeys[key] ?: continue
                val h = candles(upKey, "minutes", 1, today.minusDays(5), today)
                val l = UpstoxParser.candles(client.get("/v3/historical-candle/intraday/${enc(upKey)}/minutes/1"))
                store(key, "1m", (h + l).distinctBy { it.time }, now)
            }
        }

        part("NIFTY daily") {
            val today = LocalDate.now(IST)
            store(MarketKeys.NIFTY_50, "1d", candles(NIFTY, "days", 1, today.minusDays(SIGNAL_SPOT_DAYS), today), now)
        }

        if (includeSlow || needsHolidays()) {
            part("Holidays") {
                val h = UpstoxParser.holidays(client.get("/v2/market/holidays"))
                if (h.isNotEmpty()) onHolidays(h)
            }
        }

        if (includeSlow) {
            part("Daily prices") {
                val today = LocalDate.now(IST)
                store(MarketKeys.SPOT, "1d", candles(r.equityKey, "days", 1, today.minusDays(SPOT_DAILY_DAYS), today), now)
                // The same span of Nifty 50, for HAL against Nifty on Market (beta, correlation, Nifty's down days).
                store(MarketKeys.NIFTY_50, "1d", candles(NIFTY, "days", 1, today.minusDays(SPOT_DAILY_DAYS), today), now)
                store(MarketKeys.SPOT, "30m", candles(r.equityKey, "minutes", 30, today.minusDays(14), today), now)
                for ((key, inst) in futInstruments) store(inst.key, "1d", candles(key, "days", 1, today.minusDays(90), today), now)
            }
            part("Replay history") {
                // About three months of one-minute bars of the nearest future, for the Signals replay.
                // Upstox serves at most a month of one-minute bars per request; chunks already stored are skipped.
                val near = nearest(r)
                val inst = futInstruments.getValue(near.instrumentKey)
                val today = LocalDate.now(IST)
                for (k in 0 until REPLAY_MONTHS) {
                    val to = today.minusDays(k * REPLAY_CHUNK_DAYS)
                    val from = to.minusDays(REPLAY_CHUNK_DAYS - 1)
                    val fromMs = from.atStartOfDay(IST).toInstant().toEpochMilli()
                    val toMs = to.atStartOfDay(IST).toInstant().toEpochMilli()
                    if (k > 0 && db.market().countCandles(inst.key, "1m", fromMs, toMs) > MIN_STORED_BARS) continue
                    store(inst.key, "1m", candles(near.instrumentKey, "minutes", 1, from, to), now)
                }
            }
            part("Fundamentals") {
                val isin = r.isin ?: throw UpstoxException("No ISIN for HAL")
                val ratios = UpstoxParser.keyRatios(client.get("/v2/fundamentals/$isin/key-ratios"))
                val income = UpstoxParser.incomeStatement(client.get("/v2/fundamentals/$isin/income-statement", mapOf("type" to "consolidated", "time_period" to "quarterly")))
                db.derivatives().upsertFundamentals(
                    ratios.map { FundamentalEntity(it.name, "Latest", it.value, if (it.name.startsWith("RO")) "%" else "×", UpstoxParser.SOURCE, now.toEpochMilli()) } +
                        income.mapNotNull { s ->
                            val label = label(s.category) ?: return@mapNotNull null
                            FundamentalEntity("$label (₹ cr, quarterly)", period(s.period), s.value, "", UpstoxParser.SOURCE, now.toEpochMilli())
                        }
                )
            }
            part("Financials") {
                val isin = r.isin ?: throw UpstoxException("No ISIN for HAL")
                val at = now.toEpochMilli()
                val yearly = UpstoxParser.incomeStatement(client.get("/v2/fundamentals/$isin/income-statement",
                    mapOf("type" to "consolidated", "time_period" to "yearly")))
                val full = UpstoxParser.fullStatement(client.get("/v2/fundamentals/$isin/income-statement",
                    mapOf("type" to "consolidated", "time_period" to "yearly", "fs" to "true")))
                val holdings = UpstoxParser.shareHoldings(client.get("/v2/fundamentals/$isin/share-holdings"))
                db.derivatives().upsertFundamentals(
                    yearly.mapNotNull { s ->
                        label(s.category)?.let { FundamentalEntity("$it (₹ cr, annual)", period(s.period), s.value, "", UpstoxParser.SOURCE, at) }
                    } +
                        full.filter { it.category.equals("EPS - Basic", true) }
                            .map { FundamentalEntity("EPS basic (₹, annual)", period(it.period), it.value, "", UpstoxParser.SOURCE, at) } +
                        holdings.map {
                            val name = "${Shareholding.PREFIX}${Shareholding.label(it.category)} (%)"
                            FundamentalEntity(name, period(it.period), it.value, "%", UpstoxParser.SOURCE, at)
                        },
                )
            }
            part("Peer fundamentals") { refreshPeerFundamentals(now) }
            part("News") {
                val items = UpstoxParser.news(client.get("/v2/news", mapOf("category" to "instrument_keys", "instrument_keys" to r.equityKey, "page_size" to "30")))
                db.announcements().insertNew(items.map {
                    AnnouncementEntity(hash(it.heading), it.heading, it.summary, "Upstox News", 4, it.link, it.publishedMillis, false, now.toEpochMilli())
                })
            }
        }
        return RefreshResult(now, errors, failed)
    }

    private fun nearest(r: Resolved) = r.futures.firstOrNull() ?: throw UpstoxException("No HAL future found")

    /** The nearest future; on its expiry day the next one too, because the post-market idea is for tomorrow. */
    private fun signalFutures(r: Resolved, today: LocalDate) =
        listOf(nearest(r)) + r.futures.drop(1).take(1).filter { nearest(r).expiry == today }

    /**
     * One-minute bars of HAL cash shares for the backtest lab's spot proxy (180D, 1Y), fetched a month
     * at a time; months already stored are skipped. Returns the error, or null when done.
     */
    suspend fun loadSpotProxy(months: Int = SPOT_PROXY_MONTHS): String? = try {
        val r = resolve()
        val now = Instant.now()
        val today = LocalDate.now(IST)
        for (k in 0 until months) {
            val to = today.minusDays(k * REPLAY_CHUNK_DAYS)
            val from = to.minusDays(REPLAY_CHUNK_DAYS - 1)
            val fromMs = from.atStartOfDay(IST).toInstant().toEpochMilli()
            val toMs = to.atStartOfDay(IST).toInstant().toEpochMilli()
            if (k > 0 && db.market().countCandles(MarketKeys.SPOT, "1m", fromMs, toMs) > MIN_STORED_BARS) continue
            store(MarketKeys.SPOT, "1m", candles(r.equityKey, "minutes", 1, from, to), now)
        }
        null
    } catch (e: UpstoxException) {
        e.message ?: "Could not load HAL history"
    }

    /**
     * Loads real Upstox candles for a lab Custom window: 30-minute bars in 90-day requests, daily bars of the
     * near future, or one-minute spot bars for the proxy. Returns an error message, or null when done.
     */
    suspend fun loadLabBars(interval: LabInterval, from: LocalDate, to: LocalDate, proxy: Boolean): String? = try {
        val r = resolve()
        val near = r.futures.filter { it.expiry != null }.minByOrNull { it.expiry!! }
        val now = Instant.now()
        val (key, stored) = if (proxy || near == null) r.equityKey to MarketKeys.SPOT
        else near.instrumentKey to Instrument(MarketKeys.UNDERLYING, InstrumentType.FUTURE, near.expiry, lotSize = near.lotSize).key
        when (interval) {
            LabInterval.M1 -> if (proxy) loadSpotProxy() else null
            LabInterval.D1 -> {
                // Spot daily history is already stored for five years; the future's daily bars are fetched for the window.
                if (!proxy) store(stored, "1d", candles(key, "days", 1, from, to), now)
                null
            }
            LabInterval.M30 -> {
                var end = to
                while (!end.isBefore(from)) {
                    val start = maxOf(from, end.minusDays(LAB_CHUNK_DAYS - 1))
                    store(stored, "30m", candles(key, "minutes", LAB_MINUTES, start, end), now)
                    end = start.minusDays(1)
                }
                null
            }
        }
    } catch (e: UpstoxException) {
        e.message ?: "Could not load HAL history"
    }

    /** P/E and ROE from each peer's key ratios, and a year of daily closes for its 1Y change. Upstox only. */
    private suspend fun refreshPeerFundamentals(now: Instant) {
        val today = LocalDate.now(IST)
        for (sym in MarketKeys.PEERS) {
            peerIsins[sym]?.let { isin ->
                val ratios = UpstoxParser.keyRatios(client.get("/v2/fundamentals/$isin/key-ratios"))
                val rows = ratios.filter { it.name in PEER_RATIOS }.map { PeerRatioEntity(sym, it.name, it.value, UpstoxParser.SOURCE, now.toEpochMilli()) }
                db.peerRatios().upsert(rows)
            }
            val key = peerKeys[sym] ?: continue
            val stored = MarketKeys.peerKey(sym)
            val since = today.minusDays(PEER_DAILY_DAYS).atStartOfDay(IST).toInstant().toEpochMilli()
            if (db.market().countCandles(stored, "1d", since, now.toEpochMilli()) < PEER_MIN_DAILY) {
                store(stored, "1d", candles(key, "days", 1, today.minusDays(PEER_DAILY_DAYS), today), now)
            }
        }
    }

    private suspend fun candles(key: String, unit: String, interval: Int, from: LocalDate, to: LocalDate): List<Candle> =
        UpstoxParser.candles(client.get("/v3/historical-candle/${enc(key)}/$unit/$interval/$to/$from"))
            .let { if (unit == "days") completed(it) else it }

    /** Daily bars without today's until its official close is known: the trend signal and levels use finished sessions only. */
    private fun completed(bars: List<Candle>): List<Candle> {
        val now = clock()
        if (!now.toLocalTime().isBefore(MarketHours.CLOSE_KNOWN)) return bars
        return bars.filter { it.time.atZone(IST).toLocalDate().isBefore(now.toLocalDate()) }
    }

    private suspend fun store(key: String, interval: String, c: List<Candle>, now: Instant) {
        if (c.isEmpty()) return
        db.market().upsertCandles(c.map { CandleEntity(key, interval, it.time.toEpochMilli(), it.open, it.high, it.low, it.close, it.volume, it.openInterest, UpstoxParser.SOURCE, now.toEpochMilli()) })
    }

    companion object {
        const val NIFTY = "NSE_INDEX|Nifty 50"
        private const val SIGNAL_DAILY_DAYS = 10L
        private const val SIGNAL_SPOT_DAYS = 60L
        private const val REPLAY_MONTHS = 3
        private const val REPLAY_CHUNK_DAYS = 30L
        private const val SPOT_PROXY_MONTHS = 13
        /** Upstox serves up to a quarter of 30-minute candles per request. */
        private const val LAB_CHUNK_DAYS = 90L
        private const val LAB_MINUTES = 30
        private const val MAX_EXPIRIES = 3
        /** Five years of daily bars for the 5Y chart. */
        private const val SPOT_DAILY_DAYS = 1830L
        /** A month chunk with more bars than this (about 10 sessions) counts as already stored. */
        private const val MIN_STORED_BARS = 3_500
        const val VIX = "NSE_INDEX|India VIX"
        private fun enc(k: String) = java.net.URLEncoder.encode(k, "UTF-8").replace("+", "%20")
        private val MON = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

        /** "Mar 2026" -> "2026-03" so periods sort correctly; unknown formats are kept as-is. */
        private val PEER_RATIOS = setOf("P/E", "ROE")
        /** A year and a week of daily bars, so the close a year ago is always present. */
        private const val PEER_DAILY_DAYS = 375L
        private const val PEER_MIN_DAILY = 240

        fun label(category: String): String? = when (category) {
            "revenue" -> "Revenue"; "operating_profit" -> "Operating profit"; "net_profit" -> "Net profit"; else -> null
        }

        fun period(p: String): String = runCatching { YearMonth.parse(p.trim(), MON).toString() }.getOrDefault(p)

        fun hash(s: String): String = MessageDigest.getInstance("SHA-256")
            .digest(s.lowercase().filter(Char::isLetterOrDigit).toByteArray()).take(16).joinToString("") { "%02x".format(it) }
    }
}
