package `in`.smkt.vimana.data

import kotlinx.coroutines.flow.flowOn
import `in`.smkt.vimana.core.ai.AiPlan
import `in`.smkt.vimana.core.ai.AiSend
import `in`.smkt.vimana.core.ai.AiTracker
import `in`.smkt.vimana.core.ai.BriefingKind
import `in`.smkt.vimana.core.charges.FeeRates
import `in`.smkt.vimana.core.market.BriefingWindow
import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.market.MarketHours
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.BacktestLab
import `in`.smkt.vimana.core.signals.Briefing
import `in`.smkt.vimana.core.signals.BriefingInputs
import `in`.smkt.vimana.core.signals.CostModel
import `in`.smkt.vimana.core.news.NewsLabel
import `in`.smkt.vimana.core.signals.EventDays
import `in`.smkt.vimana.core.signals.LabInterval
import `in`.smkt.vimana.core.signals.LabResult
import `in`.smkt.vimana.core.signals.LabWindow
import `in`.smkt.vimana.core.signals.LiveBriefing
import `in`.smkt.vimana.core.signals.LiveRule
import `in`.smkt.vimana.core.signals.ManualIdea
import `in`.smkt.vimana.core.signals.ManualIdeas
import `in`.smkt.vimana.core.signals.Period
import `in`.smkt.vimana.core.signals.PostMarketBriefing
import `in`.smkt.vimana.core.signals.PreMarketPlan
import `in`.smkt.vimana.core.signals.RuleVersion
import `in`.smkt.vimana.core.signals.ScoredSignal
import `in`.smkt.vimana.core.signals.SessionBriefings
import `in`.smkt.vimana.core.signals.Signal
import `in`.smkt.vimana.core.signals.SignalSource
import `in`.smkt.vimana.core.signals.YourTrade
import `in`.smkt.vimana.core.signals.YourTrades
import `in`.smkt.vimana.data.db.OptionChainRowEntity
import `in`.smkt.vimana.data.db.SignalEntity
import `in`.smkt.vimana.data.db.SignalTakeEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.settings.DEFAULT_SLIPPAGE_TICKS
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext


data class SignalsState(
    val briefing: Briefing?,
    val contract: Instrument?,
    val ledger: List<ScoredSignal>,
    val rows: List<SignalEntity>,
    /** Your recorded trades by signal id, and their outcomes. */
    val takes: Map<Long, YourTrade> = emptyMap(),
    val yours: List<ScoredSignal> = emptyList(),
    val live: LiveBriefing? = null,
    /** Possible event days from stored HAL news (results, orders, board meetings, dividends). */
    val events: Map<LocalDate, List<String>> = emptyMap(),
    val post: PostMarketBriefing? = null,
    /** Everything the briefings look at, each with its formula and time. */
    val inputs: BriefingInputs? = null,
    /** Why today's pre-market idea was or was not issued, from the last check; null until the first check. */
    val issueStatus: IssueStatus? = null,
)

/** The outcome of the last check for today's pre-market idea, in plain words, with when it was checked. */
data class IssueStatus(val text: String, val checkedAt: Instant, val issued: Boolean = false)

/**
 * The v3 signal ledger. Issues at most one pre-market signal per day, scores open signals against
 * stored one-minute bars, and locks each result once. It never places an order.
 */
@Suppress("TooManyFunctions") // one entry point per briefing mode plus scoring and persistence
class SignalRepository(
    private val db: VimanaDatabase,
    private val cost: suspend () -> Long,
    private val clock: () -> ZonedDateTime = { ZonedDateTime.now(IST) },
    /** Costs for rule v3.1 signals: NSE charges at the day's rates plus slippage. */
    private val nseCosts: suspend () -> CostModel = { CostModel.nse(FeeRates.DEFAULTS, DEFAULT_SLIPPAGE_TICKS, RuleVersion.V3_1.tick) },
    /** NSE F&O trading holidays; null until known (then only weekends are skipped). */
    private val holidays: Flow<Map<LocalDate, String>?> = flowOf(null),
    /** Headline labels by news id; null while news sorting is off. */
    newsLabels: Flow<Map<String, NewsLabel>?> = flowOf(null),
) {
    /** Rules for new signals. Signals already stored keep the rules they were issued under. */
    private val rules = RuleVersion.V3_1

    private val issueStatus = MutableStateFlow<IssueStatus?>(null)
    private val scoring = SignalScoring(db, cost, nseCosts) { clock().toInstant() }

    private val base: Flow<SignalsState> = combine(
        db.signals().observeAll(), db.market().observeAllCandles("1d"), db.market().observeQuotes(), db.market().observeLotSize(MarketKeys.UNDERLYING),
        issueStatus,
    ) { rows, daily, quotes, lot, status ->
        val today = clock().toLocalDate()
        val contract = lot?.let { tradableContract(quotes.map { it.instrumentKey } + daily.map { it.instrumentKey }, clock(), it) }
        val briefing = contract?.let { c ->
            val prior = { key: String -> daily.filter { it.instrumentKey == key }.map { it.toCore() }.filter { date(it.time) < today } }
            val sameExpiry = quotes.map { it.instrumentKey }.filter { it.startsWith("${MarketKeys.UNDERLYING}:CALL:${c.expiry}:") }
                .mapNotNull { it.substringAfterLast(':').toLongOrNull() }.map(::Paise)
            PreMarketPlan.build(0, c, prior(c.key), prior(MarketKeys.SPOT), clock().toInstant(), rules, sameExpiry)
        }
        SignalsState(briefing, contract, rows.map { ScoredSignal(it.toSignal(), it.toOutcome()) }, rows, issueStatus = status)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val sessions: Flow<Pair<LiveBriefing?, PostMarketBriefing?>> =
        base.map { it.contract to it.briefing?.levels }.distinctUntilChanged().flatMapLatest { (contract, levels) ->
            if (contract == null) return@flatMapLatest flowOf(null to null)
            val now = clock()
            val since = now.toLocalDate().atStartOfDay(IST).toInstant().toEpochMilli()
            combine(
                db.market().observeCandles(contract.key, "1m"),
                db.market().observeCandles(MarketKeys.SPOT, "1d"),
                db.market().observeQuotes(),
                db.derivatives().observeChainsSince(MarketKeys.UNDERLYING, contract.expiry!!.toEpochDay(), since),
            ) { m1, spotDaily, quotes, chains ->
                val bars = m1.map { it.toCore() }
                val day = clock().toLocalDate()
                val q = quotes.firstOrNull { it.instrumentKey == contract.key }
                val oi = q?.openInterest?.let { a -> q.previousOpenInterest?.let { a - it } }
                val live = SessionBriefings.live(bars, day, levels, atmIvChange(chains), oi)
                val strikes = chains.map { Paise(it.strikePaise) }.distinct()
                val post = if (clock().toLocalTime().isBefore(POST_FROM)) null
                    else SessionBriefings.postMarket(
                        bars, day, contract, spotDaily.map { it.toCore() }, strikes, clock().toInstant(),
                    )
                live to post
            }
        }

    private val events = combine(db.announcements().observeTop(EVENT_NEWS_LIMIT), newsLabels) { items, labels ->
        items.filter { EventDays.isEvent(it.title, labels?.get(it.id)) }
            .groupBy({ date(Instant.ofEpochMilli(it.publishedAtMillis)) }, { it.title })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val inputsFlow: Flow<BriefingInputs> = combine(
        db.market().observeQuotes(), db.market().observeCandles(MarketKeys.SPOT, "1d"),
        istDates(clock).flatMapLatest { db.derivatives().observeLatestChain(MarketKeys.UNDERLYING, it.toEpochDay()) },
        db.transactions().observeActive(),
    ) { quotes, spotDaily, chain, txns -> buildInputs(quotes, spotDaily, chain, txns) }

    val state: Flow<SignalsState> = combine(base, db.signalTakes().observeActive(), sessions, events, inputsFlow) { st, takes, (live, post), ev, inp ->
        val bySignal = st.ledger.associateBy { it.signal.id }
        val yours = takes.associate { t -> t.signalId to t.toCore() }
        st.copy(takes = yours, yours = yours.mapNotNull { (id, t) -> bySignal[id]?.let { ScoredSignal(it.signal, YourTrades.outcome(it.signal, t)) } },
            live = live, post = post, events = ev, inputs = inp)
    }.flowOn(Dispatchers.Default) // plan, briefings and ledger are built from thousands of bars: keep them off the main thread

    private suspend fun currentInputs() = buildInputs(db.market().observeQuotes().first(), db.market().candles(MarketKeys.SPOT, "1d"),
        db.derivatives().observeLatestChain(MarketKeys.UNDERLYING, clock().toLocalDate().toEpochDay()).first(), db.transactions().all().filter { !it.voided })

    /** Adds the inputs summary to an idea's rationale. */
    private fun Signal.withInputs(inp: BriefingInputs) =
        inp.rationale().takeIf { it.isNotEmpty() }?.let { copy(reason = "$reason Inputs: $it.") } ?: this

    /**
     * Backtest lab: the current rule (with NSE charges and slippage) over [period] of stored history.
     * Read-only: nothing is written to the forward-test ledger. Null when there is no contract or lot size yet.
     */
    suspend fun lab(period: Period): LabResult? = withContext(Dispatchers.Default) {
        val today = clock().toLocalDate()
        val lot = db.market().latestLotSize(MarketKeys.UNDERLYING) ?: return@withContext null
        val contract = nearestContract(db.market().allQuoteKeys(), today, lot) ?: return@withContext null
        suspend fun bars(key: String, interval: String) = db.market().candles(key, interval).map { it.toCore() }
        val proxy = period == Period.D180 || period == Period.Y1
        BacktestLab.run(period, contract, bars(contract.key, "1d"), bars(contract.key, "1m"), bars(MarketKeys.SPOT, "1d"),
            if (proxy) bars(MarketKeys.SPOT, "1m") else emptyList(), today, rules, nseCosts())
    }

    /** Backtest lab on a Custom window and candle length, from stored candles. Null without a stored HAL future. */
    suspend fun labWindow(w: LabWindow, interval: LabInterval): LabResult? =
        withContext(Dispatchers.Default) {
            val today = clock().toLocalDate()
            val lot = db.market().latestLotSize(MarketKeys.UNDERLYING) ?: return@withContext null
            val contract = nearestContract(db.market().allQuoteKeys(), today, lot) ?: return@withContext null
            suspend fun bars(key: String, iv: String) = db.market().candles(key, iv).map { it.toCore() }
            val k = interval.storedAs
            BacktestLab.runWindow(w, interval, contract, bars(contract.key, "1d"), bars(contract.key, k),
                bars(MarketKeys.SPOT, "1d"), bars(MarketKeys.SPOT, k), today, rules, nseCosts())
        }

    /** Adds your own idea (source Manual). Returns 1 when added, or null with the reason. */
    suspend fun addManual(i: ManualIdea): Pair<Long?, String> {
        val lot = db.market().latestLotSize(MarketKeys.UNDERLYING) ?: return null to "No HAL lot size is stored. Refresh on the Market tab first."
        val built = ManualIdeas.build(i, MarketKeys.UNDERLYING, lot, clock().toLocalDate(), clock().toInstant(), rules)
        val s = built.getOrNull()
        val (n, dup) = if (s != null) insertManual(listOf(s)) else 0 to (built.exceptionOrNull()?.message ?: "Invalid idea")
        return if (n == 1 && s != null) 1L to "Added as Manual: ${s.instrument.label}." else null to dup
    }

    /** Imports ideas from CSV (source Manual). Returns a short summary with any skipped lines. */
    suspend fun importManual(text: String): String {
        val lot = db.market().latestLotSize(MarketKeys.UNDERLYING) ?: return "No HAL lot size is stored. Refresh on the Market tab first."
        val r = ManualIdeas.parseCsv(text, MarketKeys.UNDERLYING, lot, clock().toLocalDate(), clock().toInstant(), rules)
        val (n, dup) = insertManual(r.signals)
        val skipped = r.errors + listOfNotNull(dup.takeIf { n < r.signals.size })
        return "Imported $n idea${if (n == 1) "" else "s"}." + if (skipped.isEmpty()) "" else " Skipped: " + skipped.take(MAX_ERRORS).joinToString("; ")
    }

    private suspend fun insertManual(signals: List<Signal>): Pair<Int, String> {
        val inp = currentInputs()
        val added = signals.count { s ->
            db.signals().insert(s.withInputs(inp).toEntity(s.issuedAt.atZone(IST).toLocalDate(), late = false)) != -1L
        }
        return added to "${signals.size - added} already had a Manual idea of that kind on that day (one per day per kind)"
    }

    /** "Took it": records or replaces your trade on a signal. Throws IllegalArgumentException on invalid input. */
    suspend fun recordTake(t: YourTrade) {
        db.signalTakes().record(SignalTakeEntity(signalId = t.signalId, entryTimeMillis = t.entryTime.toEpochMilli(), entryPaise = t.entry.value,
            quantity = t.quantity, exitTimeMillis = t.exitTime?.toEpochMilli(), exitPaise = t.exit?.value, chargesPaise = t.charges.value,
            createdAtMillis = 0), System.currentTimeMillis())
    }

    suspend fun removeTake(signalId: Long) = db.signalTakes().remove(signalId, System.currentTimeMillis())

    /** Called after each market refresh: issue today's pre-market and post-market ideas if due, then score open ones. */
    suspend fun update() = withContext(Dispatchers.Default) {
        // A failure here used to be swallowed by the caller, so the idea silently never appeared. Now it is reported.
        val status = try {
            issueToday()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            "Could not work out today's idea (${e.javaClass.simpleName}). Tap Update now to retry."
        }
        issueStatus.value = IssueStatus(status, clock().toInstant(), issued = status.startsWith(ISSUED))
        issuePost()
        scoring.score()
    }

    private suspend fun tradingDay(d: LocalDate) = MarketCalendar.isTradingDay(d, holidays.first())

    /**
     * Live (paper) rule, on demand: looks once for an opening-range break now. At most one live idea per
     * day per kind, and only while no live idea of that kind is still active. Returns what happened.
     */
    suspend fun findLive(): String = withContext(Dispatchers.Default) {
        val now = clock()
        val t = now.toLocalTime()
        val today = now.toLocalDate()
        suspend fun liveCount() = db.signals().all().count { it.source == SignalSource.LIVE.name }
        when {
            !tradingDay(today) -> "The market is closed today."
            !t.isAfter(LIVE_FROM) || !t.isBefore(LIVE_TO) -> "Live ideas can be looked for between 09:31 and 14:30."
            else -> {
                val before = liveCount()
                issueLive(now)
                scoring.score()
                if (liveCount() > before) "Live idea added." else "No live setup right now."
            }
        }
    }

    private suspend fun issueLive(now: ZonedDateTime) {
        val today = now.toLocalDate()
        val lot = db.market().latestLotSize(MarketKeys.UNDERLYING)
        val contract = lot?.let { nearestContract(db.market().allQuoteKeys(), today, it) } ?: return
        suspend fun prior(key: String) = db.market().candles(key, "1d").map { it.toCore() }.filter { date(it.time) < today }
        val strikes = db.derivatives().latestStrikes(MarketKeys.UNDERLYING, contract.expiry!!.toEpochDay()).map(::Paise)
        val daily = prior(contract.key)
        val minute = db.market().candles(contract.key, "1m").map { it.toCore() }
            .filter { !it.time.plusSeconds(60).isAfter(now.toInstant()) } // the minute still running has no close yet
        if (!dailyIsCurrent(daily, minute, today)) return
        val plan = PreMarketPlan.build(0, contract, daily, prior(MarketKeys.SPOT), now.toInstant(), rules)
        val r = LiveRule.find(contract, minute, today, plan.bias, plan.regime, strikes, 0, rules)
        val active = db.signals().all().filter { it.lockedAtMillis == null && it.source == SignalSource.LIVE.name }
        val futBusy = active.any { it.levelSide == null }
        val optBusy = active.any { it.levelSide != null }
        val inp = currentInputs()
        // Scoring starts when the app actually found the break, never earlier: fills before that could not have been taken.
        fun found(s: Signal) = s.copy(issuedAt = maxOf(s.issuedAt, now.toInstant())).withInputs(inp)
        r.future?.takeIf { !futBusy }?.let { db.signals().insert(found(it).toEntity(today, late = false)) }
        r.option?.takeIf { !optBusy }?.let { db.signals().insert(found(it).toEntity(today, late = false)) }
    }

    /** Issues today's pre-market idea when due. Returns, in plain words, what happened or why nothing was issued. */
    private suspend fun issueToday(): String {
        val today = clock().toLocalDate()
        val issuedBefore = db.signals().all().any { it.source == SignalSource.PRE_MARKET.name && it.tradeEpochDay == today.toEpochDay() }
        val result = tryIssueToday()
        // An idea issued on an earlier check still counts (a later check may add the option once strikes load).
        return if (issuedBefore && !result.startsWith(ISSUED)) "$ISSUED earlier today." else result
    }

    @Suppress("ReturnCount", "CyclomaticComplexMethod")
    private suspend fun tryIssueToday(): String {
        val now = clock()
        val t = now.toLocalTime()
        val today = now.toLocalDate()
        if (!tradingDay(today)) return "Market closed today (weekend or exchange holiday), so no idea."
        if (t.isBefore(ISSUE_FROM)) return "Today's idea is worked out from ${ISSUE_FROM}."
        if (!t.isBefore(rules.entryCutoff)) return "No pre-market idea was issued today, and none is issued after ${rules.entryCutoff}."
        val lot = db.market().latestLotSize(MarketKeys.UNDERLYING)
            ?: return "The HAL option chain hasn't loaded, so the lot size is unknown. Tap Update now; if this stays, check your Upstox token."
        val contract = nearestContract(db.market().allQuoteKeys(), today, lot)
            ?: return "No price for a current HAL future is stored yet. Tap Update now."
        suspend fun prior(key: String) = db.market().candles(key, "1d").map { it.toCore() }.filter { date(it.time) < today }
        val strikes = contract.expiry?.let { db.derivatives().latestStrikes(MarketKeys.UNDERLYING, it.toEpochDay()) }.orEmpty().map(::Paise)
        val daily = prior(contract.key)
        val minute = db.market().candles(contract.key, "1m").map { it.toCore() }
        if (!dailyIsCurrent(daily, minute, today)) {
            val last = daily.maxOfOrNull { date(it.time) }
            return if (last == null) "No daily prices for ${contract.label} are stored yet. Tap Update now."
                else "Daily prices for ${contract.label} stop at $last, but a later session exists. Waiting for Upstox to publish it; tap Update now."
        }
        val b = PreMarketPlan.build(0, contract, daily, prior(MarketKeys.SPOT), now.toInstant(), rules, strikes)
        val ideas = listOfNotNull(b.signal, b.optionSignal)
        if (ideas.isEmpty()) return "No trade today. " + (b.reasons.lastOrNull() ?: "The rule found no setup.")
        val late = !t.isBefore(PRE_MARKET_END)
        val inp = currentInputs()
        val added = ideas.count { db.signals().insert(it.withInputs(inp).toEntity(today, late)) != -1L }
        if (added == 0) return "No new idea: today's was already stored."
        return "$ISSUED at ${t.withSecond(0).withNano(0)}" + if (late) " (after the pre-market window, so marked late)." else "."
    }

    /**
     * Post-market ideas (v3.1): after 15:50 on a trading day, the day's bars give levels for the next
     * session. Saved and tracked like the others, tagged Post-market; scoring starts from the next session.
     */
    private suspend fun issuePost() {
        val now = clock()
        val today = now.toLocalDate()
        val due = tradingDay(today) && !now.toLocalTime().isBefore(POST_FROM)
        val lot = if (due) db.market().latestLotSize(MarketKeys.UNDERLYING) else null
        val contract = lot?.let { tradableContract(db.market().allQuoteKeys(), now, it) } ?: return
        val strikes = db.derivatives().latestStrikes(MarketKeys.UNDERLYING, contract.expiry!!.toEpochDay()).map(::Paise)
        val post = SessionBriefings.postMarket(
            db.market().candles(contract.key, "1m").map { it.toCore() }, today, contract,
            db.market().candles(MarketKeys.SPOT, "1d").map { it.toCore() }, strikes, now.toInstant(), rules,
        ) ?: return
        val inp = currentInputs()
        listOfNotNull(post.draft.signal, post.draft.optionSignal).forEach {
            db.signals().insert(it.copy(source = SignalSource.POST_MARKET_DRAFT).withInputs(inp).toEntity(today, late = false))
        }
    }

    /**
     * Sends an AI plan to the tracker as source AI, on the nearest HAL future (or its ATM option). Returns the new
     * signal id, or null with the reason it was not added. One AI idea per day per instrument kind is tracked.
     */
    suspend fun trackAi(
        plan: AiPlan, kind: BriefingKind, option: Boolean, reason: String,
    ): Pair<Long?, String> {
        val today = clock().toLocalDate()
        val contract = db.market().latestLotSize(MarketKeys.UNDERLYING)?.let { tradableContract(db.market().allQuoteKeys(), clock(), it) }
            ?: return null to "No HAL future is stored. Refresh on the Market tab first."
        val at = clock().toInstant()
        val send = if (option) {
            val strikes = db.derivatives().latestStrikes(MarketKeys.UNDERLYING, contract.expiry!!.toEpochDay()).map(::Paise)
            AiTracker.option(plan, kind, contract, strikes, at, rules, reason)
        } else {
            AiTracker.futures(plan, kind, contract, at, rules, reason)
        }
        return when (send) {
            is AiSend.Refused -> null to send.reason
            is AiSend.Ready -> {
                val id = db.signals().insert(send.signal.withInputs(currentInputs()).toEntity(today, late = false))
                if (id == -1L) null to "An AI ${if (option) "options" else "futures"} idea like this was already sent today. One per day per kind is tracked."
                else id to "Added to the tracker as AI: ${send.signal.instrument.label}."
            }
        }
    }

    companion object {
        private val ISSUE_FROM: LocalTime = BriefingWindow.PRE_MARKET.from
        private val PRE_MARKET_END: LocalTime = BriefingWindow.PRE_MARKET.to
        private val POST_FROM: LocalTime = BriefingWindow.POST_MARKET.from
        private const val EVENT_NEWS_LIMIT = 500
        private const val ISSUED = "Today's idea was issued"
        private val LIVE_FROM: LocalTime = LocalTime.of(9, 30)
        private val LIVE_TO: LocalTime = LocalTime.of(14, 31)

        private const val MAX_ERRORS = 5

        /**
         * False when one-minute bars show a session after the last stored daily bar (and before today):
         * the daily data is behind, so levels would come from the wrong day. No signal is issued then.
         */
        fun dailyIsCurrent(daily: List<Candle>, minute: List<Candle>, today: LocalDate): Boolean {
            val lastDaily = daily.maxOfOrNull { date(it.time) } ?: return false
            return minute.none { val d = date(it.time); d > lastDaily && d < today }
        }

        /** ATM implied volatility now minus the first snapshot today, in volatility points; null if either is missing. */
        fun atmIvChange(rows: List<OptionChainRowEntity>): Double? {
            val snaps = rows.groupBy { it.asOfMillis }.toSortedMap().values.mapNotNull { snap ->
                val atm = snap.minByOrNull { kotlin.math.abs(it.strikePaise - it.underlyingPaise) } ?: return@mapNotNull null
                listOfNotNull(atm.callIv, atm.putIv).takeIf { it.isNotEmpty() }?.average()
            }
            return if (snaps.size < 2) null else (snaps.last() - snaps.first()) * PERCENT
        }
        private const val PERCENT = 100

        private fun date(t: Instant): LocalDate = t.atZone(IST).toLocalDate()

        /** The nearest future that can still be traded at [now]: after the close on expiry day that is the next one. */
        fun tradableContract(keys: Collection<String>, now: ZonedDateTime, lotSize: Int): Instrument? =
            nearestContract(keys, if (now.toLocalTime().isBefore(MarketHours.DERIVATIVES_CLOSE)) now.toLocalDate() else now.toLocalDate().plusDays(1), lotSize)

        /** Nearest monthly HAL future that has not expired, with the lot size from the latest option chain. */
        fun nearestContract(keys: Collection<String>, today: LocalDate, lotSize: Int): Instrument? =
            MarketKeys.nearestFuture(keys.distinct(), today) { it }?.let { k ->
                Instrument(MarketKeys.UNDERLYING, InstrumentType.FUTURE, MarketKeys.futureExpiry(k), lotSize = lotSize)
            }
    }
}
