package `in`.smkt.vimana.data

import `in`.smkt.vimana.core.signals.BacktestLab
import `in`.smkt.vimana.core.signals.LabResult
import `in`.smkt.vimana.core.signals.Period
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.charges.FeeRates
import `in`.smkt.vimana.core.market.MarketCalendar
import kotlinx.coroutines.flow.first
import `in`.smkt.vimana.core.signals.Briefing
import `in`.smkt.vimana.core.signals.CostModel
import `in`.smkt.vimana.core.signals.CostRule
import `in`.smkt.vimana.core.signals.Excursion
import `in`.smkt.vimana.core.signals.TradeCosts
import `in`.smkt.vimana.data.settings.DEFAULT_SLIPPAGE_TICKS
import `in`.smkt.vimana.core.signals.Outcome
import `in`.smkt.vimana.core.signals.PreMarketPlan
import `in`.smkt.vimana.core.signals.RuleVersion
import `in`.smkt.vimana.core.signals.ScoredSignal
import `in`.smkt.vimana.core.signals.Signal
import `in`.smkt.vimana.core.signals.SignalLedger
import `in`.smkt.vimana.core.signals.SignalScorer
import `in`.smkt.vimana.core.signals.SignalSource
import `in`.smkt.vimana.core.signals.Validity
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.data.db.SignalEntity
import `in`.smkt.vimana.data.db.SignalTakeEntity
import `in`.smkt.vimana.core.signals.YourTrades
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.db.toChain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

data class SignalsState(
    val briefing: Briefing?,
    val contract: Instrument?,
    val ledger: List<ScoredSignal>,
    val rows: List<SignalEntity>,
    /** Your recorded trades by signal id, and their outcomes. */
    val takes: Map<Long, `in`.smkt.vimana.core.signals.YourTrade> = emptyMap(),
    val yours: List<ScoredSignal> = emptyList(),
    val live: `in`.smkt.vimana.core.signals.LiveBriefing? = null,
    /** Possible event days from stored HAL news (results, orders, board meetings, dividends). */
    val events: Map<LocalDate, List<String>> = emptyMap(),
    val post: `in`.smkt.vimana.core.signals.PostMarketBriefing? = null,
    /** Everything the briefings look at, each with its formula and time. */
    val inputs: `in`.smkt.vimana.core.signals.BriefingInputs? = null,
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
) {
    /** Rules for new signals. Signals already stored keep the rules they were issued under. */
    private val rules = RuleVersion.V3_1

    private val issueStatus = kotlinx.coroutines.flow.MutableStateFlow<IssueStatus?>(null)

    private val base: Flow<SignalsState> = combine(
        db.signals().observeAll(), db.market().observeAllCandles("1d"), db.market().observeQuotes(), db.market().observeLotSize(MarketKeys.UNDERLYING),
        issueStatus,
    ) { rows, daily, quotes, lot, status ->
        val today = clock().toLocalDate()
        val contract = lot?.let { nearestContract(quotes.map { it.instrumentKey } + daily.map { it.instrumentKey }, today, it) }
        val briefing = contract?.let { c ->
            val prior = { key: String -> daily.filter { it.instrumentKey == key }.map { it.toCore() }.filter { date(it.time) < today } }
            val sameExpiry = quotes.map { it.instrumentKey }.filter { it.startsWith("${MarketKeys.UNDERLYING}:CALL:${c.expiry}:") }
                .mapNotNull { it.substringAfterLast(':').toLongOrNull() }.map(::Paise)
            PreMarketPlan.build(0, c, prior(c.key), prior(MarketKeys.SPOT), clock().toInstant(), rules, sameExpiry)
        }
        SignalsState(briefing, contract, rows.map { ScoredSignal(it.toSignal(), it.toOutcome()) }, rows, issueStatus = status)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val sessions: Flow<Pair<`in`.smkt.vimana.core.signals.LiveBriefing?, `in`.smkt.vimana.core.signals.PostMarketBriefing?>> =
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
                val live = `in`.smkt.vimana.core.signals.SessionBriefings.live(bars, day, levels, atmIvChange(chains), oi)
                val strikes = chains.map { Paise(it.strikePaise) }.distinct()
                val post = if (clock().toLocalTime().isBefore(POST_FROM)) null
                    else `in`.smkt.vimana.core.signals.SessionBriefings.postMarket(
                        bars, day, contract, spotDaily.map { it.toCore() }, strikes, clock().toInstant(),
                    )
                live to post
            }
        }

    private val events = db.announcements().observeTop(EVENT_NEWS_LIMIT).map { items ->
        `in`.smkt.vimana.core.signals.EventDays.from(items.map { date(Instant.ofEpochMilli(it.publishedAtMillis)) to it.title })
    }

    private val inputsFlow: Flow<`in`.smkt.vimana.core.signals.BriefingInputs> = combine(
        db.market().observeQuotes(), db.market().observeCandles(MarketKeys.SPOT, "1d"),
        db.derivatives().observeLatestChain(MarketKeys.UNDERLYING, clock().toLocalDate().toEpochDay()), db.transactions().observeActive(),
    ) { quotes, spotDaily, chain, txns -> buildInputs(quotes, spotDaily, chain, txns) }

    val state: Flow<SignalsState> = combine(base, db.signalTakes().observeActive(), sessions, events, inputsFlow) { st, takes, (live, post), ev, inp ->
        val bySignal = st.ledger.associateBy { it.signal.id }
        val yours = takes.associate { t -> t.signalId to t.toCore() }
        st.copy(takes = yours, yours = yours.mapNotNull { (id, t) -> bySignal[id]?.let { ScoredSignal(it.signal, YourTrades.outcome(it.signal, t)) } },
            live = live, post = post, events = ev, inputs = inp)
    }

    private suspend fun currentInputs() = buildInputs(db.market().observeQuotes().first(), db.market().candles(MarketKeys.SPOT, "1d"),
        db.derivatives().observeLatestChain(MarketKeys.UNDERLYING, clock().toLocalDate().toEpochDay()).first(), db.transactions().all().filter { !it.voided })

    /** Adds the inputs summary to an idea's rationale. */
    private fun Signal.withInputs(inp: `in`.smkt.vimana.core.signals.BriefingInputs) =
        inp.rationale().takeIf { it.isNotEmpty() }?.let { copy(reason = "$reason Inputs: $it.") } ?: this

    /**
     * Backtest lab: the current rule (with NSE charges and slippage) over [period] of stored history.
     * Read-only: nothing is written to the forward-test ledger. Null when there is no contract or lot size yet.
     */
    suspend fun lab(period: Period): LabResult? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val today = clock().toLocalDate()
        val lot = db.market().latestLotSize(MarketKeys.UNDERLYING) ?: return@withContext null
        val contract = nearestContract(db.market().allQuoteKeys(), today, lot) ?: return@withContext null
        suspend fun bars(key: String, interval: String) = db.market().candles(key, interval).map { it.toCore() }
        val proxy = period == Period.D180 || period == Period.Y1
        BacktestLab.run(period, contract, bars(contract.key, "1d"), bars(contract.key, "1m"), bars(MarketKeys.SPOT, "1d"),
            if (proxy) bars(MarketKeys.SPOT, "1m") else emptyList(), today, rules, nseCosts())
    }

    /** Backtest lab on a Custom window and candle length, from stored candles. Null without a stored HAL future. */
    suspend fun labWindow(w: `in`.smkt.vimana.core.signals.LabWindow, interval: `in`.smkt.vimana.core.signals.LabInterval): LabResult? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val today = clock().toLocalDate()
            val lot = db.market().latestLotSize(MarketKeys.UNDERLYING) ?: return@withContext null
            val contract = nearestContract(db.market().allQuoteKeys(), today, lot) ?: return@withContext null
            suspend fun bars(key: String, iv: String) = db.market().candles(key, iv).map { it.toCore() }
            val k = interval.storedAs
            `in`.smkt.vimana.core.signals.BacktestLab.runWindow(w, interval, contract, bars(contract.key, "1d"), bars(contract.key, k),
                bars(MarketKeys.SPOT, "1d"), bars(MarketKeys.SPOT, k), today, rules, nseCosts())
        }

    /** Adds your own idea (source Manual). Returns 1 when added, or null with the reason. */
    suspend fun addManual(i: `in`.smkt.vimana.core.signals.ManualIdea): Pair<Long?, String> {
        val lot = db.market().latestLotSize(MarketKeys.UNDERLYING) ?: return null to "No HAL lot size is stored. Refresh on the Analysis tab first."
        val built = `in`.smkt.vimana.core.signals.ManualIdeas.build(i, MarketKeys.UNDERLYING, lot, clock().toLocalDate(), clock().toInstant(), rules)
        val s = built.getOrNull()
        val (n, dup) = if (s != null) insertManual(listOf(s)) else 0 to (built.exceptionOrNull()?.message ?: "Invalid idea")
        return if (n == 1 && s != null) 1L to "Added as Manual: ${s.instrument.label}." else null to dup
    }

    /** Imports ideas from CSV (source Manual). Returns a short summary with any skipped lines. */
    suspend fun importManual(text: String): String {
        val lot = db.market().latestLotSize(MarketKeys.UNDERLYING) ?: return "No HAL lot size is stored. Refresh on the Analysis tab first."
        val r = `in`.smkt.vimana.core.signals.ManualIdeas.parseCsv(text, MarketKeys.UNDERLYING, lot, clock().toLocalDate(), clock().toInstant(), rules)
        val (n, dup) = insertManual(r.signals)
        val skipped = r.errors + listOfNotNull(dup.takeIf { n < r.signals.size })
        return "Imported $n idea${if (n == 1) "" else "s"}." + if (skipped.isEmpty()) "" else " Skipped: " + skipped.take(MAX_ERRORS).joinToString("; ")
    }

    private suspend fun insertManual(signals: List<`in`.smkt.vimana.core.signals.Signal>): Pair<Int, String> {
        val inp = currentInputs()
        val added = signals.count { s ->
            db.signals().insert(s.withInputs(inp).toEntity(s.issuedAt.atZone(IST).toLocalDate(), late = false)) != -1L
        }
        return added to "${signals.size - added} already had a Manual idea of that kind on that day (one per day per kind)"
    }

    /** "Took it": records or replaces your trade on a signal. Throws IllegalArgumentException on invalid input. */
    suspend fun recordTake(t: `in`.smkt.vimana.core.signals.YourTrade) {
        db.signalTakes().record(SignalTakeEntity(signalId = t.signalId, entryTimeMillis = t.entryTime.toEpochMilli(), entryPaise = t.entry.value,
            quantity = t.quantity, exitTimeMillis = t.exitTime?.toEpochMilli(), exitPaise = t.exit?.value, chargesPaise = t.charges.value,
            createdAtMillis = 0), System.currentTimeMillis())
    }

    suspend fun removeTake(signalId: Long) = db.signalTakes().remove(signalId, System.currentTimeMillis())

    /** Called after each market refresh: issue today's pre-market and post-market ideas if due, then score open ones. */
    suspend fun update() {
        // A failure here used to be swallowed by the caller, so the idea silently never appeared. Now it is reported.
        val status = try {
            issueToday()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            "Could not work out today's idea (${e.javaClass.simpleName}). Tap Update now to retry."
        }
        issueStatus.value = IssueStatus(status, clock().toInstant(), issued = status.startsWith(ISSUED))
        issuePost()
        score()
    }

    private suspend fun tradingDay(d: LocalDate) = MarketCalendar.isTradingDay(d, holidays.first())

    /**
     * Live (paper) rule, on demand: looks once for an opening-range break now. At most one live idea per
     * day per kind, and only while no live idea of that kind is still active. Returns what happened.
     */
    suspend fun findLive(): String {
        val now = clock()
        val t = now.toLocalTime()
        val today = now.toLocalDate()
        suspend fun liveCount() = db.signals().all().count { it.source == SignalSource.LIVE.name }
        return when {
            !tradingDay(today) -> "The market is closed today."
            !t.isAfter(LIVE_FROM) || !t.isBefore(LIVE_TO) -> "Live ideas can be looked for between 09:31 and 14:30."
            else -> {
                val before = liveCount()
                issueLive(now)
                score()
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
        if (!dailyIsCurrent(daily, minute, today)) return
        val plan = PreMarketPlan.build(0, contract, daily, prior(MarketKeys.SPOT), now.toInstant(), rules)
        val r = `in`.smkt.vimana.core.signals.LiveRule.find(contract, minute, today, plan.bias, plan.regime, strikes, 0, rules)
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
        if (ideas.isEmpty()) return "No trade today. " + b.reasons.last()
        val late = !t.isBefore(PRE_MARKET_END)
        val inp = currentInputs()
        val added = ideas.count { db.signals().insert(it.withInputs(inp).toEntity(today, late)) != -1L }
        if (added == 0) return "No new idea: today's was already stored."
        return "$ISSUED at ${t.withSecond(0).withNano(0)}" + if (late) " (after the pre-market window, so marked late)." else "."
    }

    /**
     * Post-market ideas (v3.1): after 15:40 on a trading day, the day's bars give levels for the next
     * session. Saved and tracked like the others, tagged Post-market; scoring starts from the next session.
     */
    private suspend fun issuePost() {
        val now = clock()
        val today = now.toLocalDate()
        val due = tradingDay(today) && !now.toLocalTime().isBefore(POST_FROM)
        val lot = if (due) db.market().latestLotSize(MarketKeys.UNDERLYING) else null
        val contract = lot?.let { nearestContract(db.market().allQuoteKeys(), today, it) } ?: return
        val strikes = db.derivatives().latestStrikes(MarketKeys.UNDERLYING, contract.expiry!!.toEpochDay()).map(::Paise)
        val post = `in`.smkt.vimana.core.signals.SessionBriefings.postMarket(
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
        plan: `in`.smkt.vimana.core.ai.AiPlan, kind: `in`.smkt.vimana.core.ai.BriefingKind, option: Boolean, reason: String,
    ): Pair<Long?, String> {
        val today = clock().toLocalDate()
        val contract = db.market().latestLotSize(MarketKeys.UNDERLYING)?.let { nearestContract(db.market().allQuoteKeys(), today, it) }
            ?: return null to "No HAL future is stored. Refresh on the Analysis tab first."
        val at = clock().toInstant()
        val send = if (option) {
            val strikes = db.derivatives().latestStrikes(MarketKeys.UNDERLYING, contract.expiry!!.toEpochDay()).map(::Paise)
            `in`.smkt.vimana.core.ai.AiTracker.option(plan, kind, contract, strikes, at, rules, reason)
        } else {
            `in`.smkt.vimana.core.ai.AiTracker.futures(plan, kind, contract, at, rules, reason)
        }
        return when (send) {
            is `in`.smkt.vimana.core.ai.AiSend.Refused -> null to send.reason
            is `in`.smkt.vimana.core.ai.AiSend.Ready -> {
                val id = db.signals().insert(send.signal.withInputs(currentInputs()).toEntity(today, late = false))
                if (id == -1L) null to "An AI ${if (option) "options" else "futures"} idea like this was already sent today. One per day per kind is tracked."
                else id to "Added to the tracker as AI: ${send.signal.instrument.label}."
            }
        }
    }

    private suspend fun score() {
        val rows = db.signals().all()
        val open = rows.filter { it.lockedAtMillis == null }
        if (open.isEmpty()) return
        val c = cost()
        val flat = CostModel.flat(Paise(c))
        val nse = nseCosts()
        val keys = open.flatMap { listOfNotNull(it.instrumentKey(), it.toSignal().levelsOn?.key) }.distinct()
        val bars = keys.associateWith { k -> db.market().candles(k, "1m").map { it.toCore() } }
        val locked = rows.filter { it.lockedAtMillis != null }.associate { it.id to it.toOutcome() }
        val resolved = SignalLedger.resolve(rows.map { it.toSignal() }, locked) { s ->
            val levels = s.levelsOn ?: s.instrument
            SignalScorer.score(s, bars[levels.key].orEmpty(), optionBars = if (s.isOption) bars[s.instrument.key].orEmpty() else emptyList(),
                costModel = if (s.rules.costs == CostRule.CHARGES_AND_SLIPPAGE) nse else flat)
        }
        val now = System.currentTimeMillis()
        val byId = rows.associateBy { it.id }
        for (r in resolved) {
            val row = byId.getValue(r.signal.id)
            if (row.lockedAtMillis != null) continue
            persist(row.id, r.outcome, now)
        }
    }

    private suspend fun persist(id: Long, outcome: Outcome, now: Long) {
        when (val o = outcome) {
            Outcome.Waiting -> db.signals().progress(id, "WAITING", null, null)
            is Outcome.Live -> {
                db.signals().details(id, o.t1HitAt?.toEpochMilli(), o.excursion?.mfe?.value, o.excursion?.mae?.value, null, null)
                db.signals().progress(id, "LIVE", o.entryTime.toEpochMilli(), o.entryPrice?.value)
            }
            is Outcome.Closed -> {
                db.signals().details(id, o.t1HitAt?.toEpochMilli(), o.excursion?.mfe?.value, o.excursion?.mae?.value,
                    o.costs.fees.value, o.costs.slippage.value)
                db.signals().lock(id, "CLOSED", o.entryTime.toEpochMilli(), o.entryPrice.value, o.exitTime.toEpochMilli(),
                    o.exitPrice.value, o.reason.name, o.gross.value, o.net.value, o.costs.total.value, o.r, o.completeness, null, now)
            }
            is Outcome.Ambiguous -> db.signals().lock(id, "AMBIGUOUS", o.entryTime.toEpochMilli(), o.entryPrice.value, o.time.toEpochMilli(),
                null, null, null, null, null, null, o.completeness, "Stop and Target 2 in the same minute: result unknown", now)
            Outcome.Expired -> lockPlain(id, "EXPIRED", "Entry zone not reached in time", now)
            is Outcome.Invalidated -> lockPlain(id, "INVALIDATED", "Opened beyond the stop before entry", now)
            is Outcome.Unscored -> db.signals().lock(id, "UNSCORED", null, null, null, null, null, null, null, null, null, o.completeness,
                "Only ${(o.completeness * PERCENT).toInt()}% of 1-minute bars present", now)
            is Outcome.NotTaken -> lockPlain(id, "NOT_TAKEN", o.why, now)
        }
    }

    private suspend fun lockPlain(id: Long, status: String, note: String, now: Long) =
        db.signals().lock(id, status, null, null, null, null, null, null, null, null, null, null, note, now)

    companion object {
        private val ISSUE_FROM: LocalTime = `in`.smkt.vimana.core.market.BriefingWindow.PRE_MARKET.from
        private val PRE_MARKET_END: LocalTime = `in`.smkt.vimana.core.market.BriefingWindow.PRE_MARKET.to
        private val POST_FROM: LocalTime = `in`.smkt.vimana.core.market.BriefingWindow.POST_MARKET.from
        private const val EVENT_NEWS_LIMIT = 500
        private const val ISSUED = "Today's idea was issued"
        private val LIVE_FROM: LocalTime = LocalTime.of(9, 30)
        private val LIVE_TO: LocalTime = LocalTime.of(14, 31)

        /**
         * False when one-minute bars show a session after the last stored daily bar (and before today):
         * the daily data is behind, so levels would come from the wrong day. No signal is issued then.
         */
        private const val MAX_ERRORS = 5

        fun dailyIsCurrent(daily: List<`in`.smkt.vimana.core.market.Candle>, minute: List<`in`.smkt.vimana.core.market.Candle>, today: LocalDate): Boolean {
            val lastDaily = daily.maxOfOrNull { date(it.time) } ?: return false
            return minute.none { val d = date(it.time); d > lastDaily && d < today }
        }

        /** ATM implied volatility now minus the first snapshot today, in volatility points; null if either is missing. */
        fun atmIvChange(rows: List<`in`.smkt.vimana.data.db.OptionChainRowEntity>): Double? {
            val snaps = rows.groupBy { it.asOfMillis }.toSortedMap().values.mapNotNull { snap ->
                val atm = snap.minByOrNull { kotlin.math.abs(it.strikePaise - it.underlyingPaise) } ?: return@mapNotNull null
                listOfNotNull(atm.callIv, atm.putIv).takeIf { it.isNotEmpty() }?.average()
            }
            return if (snaps.size < 2) null else (snaps.last() - snaps.first()) * PERCENT
        }
        private const val PERCENT = 100

        private fun date(t: Instant): LocalDate = t.atZone(IST).toLocalDate()

        /** Nearest monthly HAL future that has not expired, with the lot size from the latest option chain. */
        fun nearestContract(keys: Collection<String>, today: LocalDate, lotSize: Int): Instrument? =
            MarketKeys.nearestFuture(keys.distinct(), today) { it }?.let { k ->
                Instrument(MarketKeys.UNDERLYING, InstrumentType.FUTURE, MarketKeys.futureExpiry(k), lotSize = lotSize)
            }
    }
}

internal fun SignalEntity.instrumentKey(): String = instrument().key

internal fun SignalEntity.instrument() = Instrument(underlying, InstrumentType.valueOf(instrumentType), expiryEpochDay?.let(LocalDate::ofEpochDay),
    strikePaise?.let(::Paise), lotSize)

internal fun SignalEntity.toSignal() = Signal(
    id, instrument(), Direction.valueOf(side), Paise(entryLowPaise), Paise(entryHighPaise), Paise(stopPaise), Paise(target1Paise), Paise(target2Paise),
    Validity.valueOf(validity), SignalSource.valueOf(source), Instant.ofEpochMilli(issuedAtMillis),
    RuleVersion.byId(ruleVersion), regime, reason,
    levelsOn = levelSide?.let { Instrument(underlying, InstrumentType.FUTURE, expiryEpochDay?.let(LocalDate::ofEpochDay), lotSize = lotSize) },
    levelSide = levelSide?.let(Direction::valueOf) ?: Direction.valueOf(side),
)

private fun SignalEntity.excursion() = if (mfePaise != null && maePaise != null) Excursion(Paise(mfePaise), Paise(maePaise)) else null

/** Rows locked before v7 have only the total; it is shown as fees. */
private fun SignalEntity.storedCosts() = when {
    feesPaise != null -> TradeCosts(Paise(feesPaise), Paise(slippagePaise ?: 0))
    else -> TradeCosts(Paise(costPaise ?: ((grossPaise ?: 0) - (netPaise ?: 0))), Paise.ZERO)
}

internal fun SignalEntity.toOutcome(): Outcome = when (status) {
    "LIVE" -> Outcome.Live(Instant.ofEpochMilli(entryTimeMillis!!), entryPaise?.let(::Paise), t1HitAtMillis?.let(Instant::ofEpochMilli), excursion())
    "CLOSED" -> Outcome.Closed(Instant.ofEpochMilli(entryTimeMillis!!), Paise(entryPaise!!), Instant.ofEpochMilli(exitTimeMillis!!), Paise(exitPaise!!),
        `in`.smkt.vimana.core.signals.ExitReason.valueOf(exitReason!!), Paise(grossPaise!!), Paise(netPaise!!), r ?: 0.0, completeness ?: 0.0,
        t1HitAtMillis?.let(Instant::ofEpochMilli), excursion(), storedCosts())
    "AMBIGUOUS" -> Outcome.Ambiguous(Instant.ofEpochMilli(entryTimeMillis!!), Paise(entryPaise!!), Instant.ofEpochMilli(exitTimeMillis!!), completeness ?: 0.0)
    "EXPIRED" -> Outcome.Expired
    "INVALIDATED" -> Outcome.Invalidated(Instant.ofEpochMilli(issuedAtMillis))
    "UNSCORED" -> Outcome.Unscored(completeness ?: 0.0)
    "NOT_TAKEN" -> Outcome.NotTaken(note ?: "")
    else -> Outcome.Waiting
}

private fun Signal.toEntity(day: LocalDate, late: Boolean) = SignalEntity(
    ruleVersion = rules.id, source = source.name, validity = validity.name, underlying = instrument.underlying,
    instrumentType = instrument.type.name, expiryEpochDay = instrument.expiry?.toEpochDay(), strikePaise = instrument.strike?.value,
    lotSize = instrument.lotSize, side = side.name, entryLowPaise = entryLow.value, entryHighPaise = entryHigh.value, stopPaise = stop.value,
    target1Paise = target1.value, target2Paise = target2.value, issuedAtMillis = issuedAt.toEpochMilli(), tradeEpochDay = day.toEpochDay(),
    levelSide = if (isOption) levelSide.name else null,
    regime = regime, reason = if (late) "Issued after 08:55 (app was not refreshed in the pre-market window). $reason" else reason,
)

private fun SignalTakeEntity.toCore() = `in`.smkt.vimana.core.signals.YourTrade(
    signalId, Instant.ofEpochMilli(entryTimeMillis), Paise(entryPaise), quantity,
    exitTimeMillis?.let(Instant::ofEpochMilli), exitPaise?.let(::Paise), Paise(chargesPaise),
)


/** Briefing inputs from stored data only. Sample trades are not counted as open positions. */
internal fun buildInputs(
    quotes: List<`in`.smkt.vimana.data.db.QuoteEntity>,
    spotDaily: List<`in`.smkt.vimana.data.db.CandleEntity>,
    chainRows: List<`in`.smkt.vimana.data.db.OptionChainRowEntity>,
    txns: List<`in`.smkt.vimana.data.db.TransactionEntity>,
): `in`.smkt.vimana.core.signals.BriefingInputs {
    val q = quotes.associateBy { it.instrumentKey }
    fun change(k: String) = q[k]?.let { e -> e.previousClosePaise?.takeIf { it != 0L }?.let { (e.lastPaise - it) * PCT / it } }
    val spot = q[MarketKeys.SPOT]
    val fut = MarketKeys.nearestFuture(quotes, LocalDate.now(IST)) { it.instrumentKey }
    val deriv = chainRows.toChain()?.let {
        `in`.smkt.vimana.core.analysis.DerivativesSummary.of(it, spot?.let { s -> Paise(s.lastPaise) }, fut?.let { f -> Paise(f.lastPaise) },
            fut?.previousClosePaise?.let(::Paise), fut?.openInterest, fut?.previousOpenInterest)
    }
    val peerQuotes = MarketKeys.PEERS.associateWith { change(MarketKeys.peerKey(it)) }
    val peerAsOf = MarketKeys.PEERS.mapNotNull { q[MarketKeys.peerKey(it)]?.asOfMillis }.maxOrNull()?.let(Instant::ofEpochMilli)
    val open = txns.filter { !it.voided && it.source != "SAMPLE" }.groupBy { it.instrumentKey }.mapNotNull { (k, rows) ->
        rows.sumOf { if (it.side == "BUY") it.quantity else -it.quantity }.takeIf { it != 0 }?.let { "$k ${if (it > 0) "+" else ""}$it" }
    }
    return `in`.smkt.vimana.core.signals.BriefingInputs.build(
        spotDaily.map { it.toCore() }, spot?.asOfMillis?.let(Instant::ofEpochMilli),
        change(MarketKeys.NIFTY_50), q[MarketKeys.NIFTY_50]?.asOfMillis?.let(Instant::ofEpochMilli),
        peerQuotes, peerAsOf, deriv, open,
    )
}

private const val PCT = 100.0
