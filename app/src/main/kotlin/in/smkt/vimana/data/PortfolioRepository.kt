package `in`.smkt.vimana.data

import `in`.smkt.vimana.core.accounting.LossRecovery
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import `in`.smkt.vimana.core.accounting.AccountingEngine
import `in`.smkt.vimana.core.accounting.PortfolioSummary
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.CsvImport
import `in`.smkt.vimana.core.risk.HedgeAnalysis
import `in`.smkt.vimana.core.risk.HedgeFinder
import `in`.smkt.vimana.core.risk.Leg
import `in`.smkt.vimana.core.risk.StressTest
import `in`.smkt.vimana.core.risk.recoveryPrices
import `in`.smkt.vimana.data.db.AuditEntryEntity
import `in`.smkt.vimana.data.db.RealisedAdjustmentEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toChain
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.db.toEntity
import `in`.smkt.vimana.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.portfolio.DailyMtm
import `in`.smkt.vimana.core.portfolio.LegAlert
import `in`.smkt.vimana.core.portfolio.LegAlerts
import `in`.smkt.vimana.core.portfolio.LegView
import `in`.smkt.vimana.core.portfolio.MtmHistory
import `in`.smkt.vimana.core.portfolio.RealisedLedger
import `in`.smkt.vimana.core.risk.PayoffCurve
import `in`.smkt.vimana.core.portfolio.RealisedRow
import `in`.smkt.vimana.data.db.DailyMtmEntity
import `in`.smkt.vimana.data.db.OptionChainRowEntity
import `in`.smkt.vimana.data.db.PriceAlertEntity

val IST: ZoneId = ZoneId.of("Asia/Kolkata")

/**
 * Today's date in IST, emitted now and again just after each midnight, so screens left open overnight move to the
 * new day (date-bound queries such as the latest option chain and the 30-day P&L window are re-run).
 */
fun istDates(now: () -> ZonedDateTime = { ZonedDateTime.now(IST) }): Flow<LocalDate> = flow {
    while (true) {
        val t = now()
        emit(t.toLocalDate())
        val next = t.toLocalDate().plusDays(1).atStartOfDay(IST)
        kotlinx.coroutines.delay(java.time.Duration.between(t, next).toMillis() + MIDNIGHT_SLACK_MS)
    }
}.distinctUntilChanged()

private const val MIDNIGHT_SLACK_MS = 1_000L

/** Everything the Portfolio screen shows, all derived from the core engines. */
data class PortfolioState(
    val summary: PortfolioSummary,
    val transactions: List<TransactionEntity>,
    /** Price used for hedge and stress calculations (nearest HAL future, else spot); null if none. */
    val underlyingPrice: Paise?,
    val underlyingLabel: String?,
    /** HAL spot, the price futures and options settle against; null until one is stored. */
    val spotPrice: Paise? = null,
    val hedge: HedgeAnalysis?,
    val stress: StressTest.Result?,
    /** HAL book payoff (expiry and before) around [underlyingPrice]; null with no open HAL legs or no price. */
    val payoff: PayoffCurve? = null,
    val finder: HedgeFinder.Result?,
    val recovery: List<Paise>,
    /** Progress towards zero lifetime loss. */
    val lossRecovery: LossRecovery,
    /** Active manual P&L adjustments, newest first, so they can be corrected. */
    val adjustments: List<RealisedAdjustmentEntity> = emptyList(),
    val expiredOpen: List<Position>,
    val rollovers: List<Rollover>,
    val today: LocalDate,
    /** The session [PortfolioSummary.todayPnl] is from: before [today] until its first prices arrive, and on closed days. Null when nothing is held. */
    val pnlDay: LocalDate? = null,
    /** Open legs with mark, MTM, delta and source. */
    val legs: List<LegView> = emptyList(),
    /** Sum of leg deltas in HAL units; null if any leg's delta is unavailable. */
    val netDelta: Double? = null,
    /** Net gamma, theta (₹/day) and vega (₹ per vol point) of HAL legs; null if any leg's value is unavailable. */
    val netGamma: Double? = null,
    val netTheta: Double? = null,
    val netVega: Double? = null,
    /** Open futures at entry price (notional), HAL only. */
    val futuresNotional: Paise = Paise.ZERO,
    /** HAL futures expiries with a quote, nearest first (choices for a rollover). */
    val futureExpiries: List<LocalDate> = emptyList(),
    /** Daily P&L snapshots of the last 30 days, oldest first. */
    val mtmHistory: List<DailyMtm> = emptyList(),
    val realised: List<RealisedRow> = emptyList(),
    /** Active price alerts (including flagged ones). */
    val alerts: List<PriceAlertEntity> = emptyList(),
    /** SAMPLE rows: shown apart, never in any total above. */
    val samples: List<TransactionEntity> = emptyList(),
    /** Why an alert no longer matches its leg: the stored flag, or found now from the current trades. */
    val alertIssues: Map<Long, String> = emptyMap(),
)

/**
 * Rolling an open near-month futures position to the far month (December to February). [spread] is far minus
 * near futures price per unit; [cost] is what the roll adds for a long (spread × qty), negative when it earns.
 * Null prices mean the far-month quote is not available, so nothing is estimated.
 */
data class Rollover(
    val position: Position, val daysToExpiry: Long, val farExpiry: LocalDate?, val nearPrice: Paise?, val farPrice: Paise?,
    val nearAtMillis: Long? = null, val farAtMillis: Long? = null,
) {
    /** The two prices are from clearly different times, so part of [spread] may only be HAL moving in between. */
    val timesDiffer: Boolean
        get() = nearAtMillis != null && farAtMillis != null && kotlin.math.abs(nearAtMillis - farAtMillis) > ROLL_TIME_GAP_MS

    val spread: Paise? get() = if (nearPrice != null && farPrice != null) farPrice - nearPrice else null
    val cost: Paise? get() = spread?.let { if (position.isLong) it * kotlin.math.abs(position.netQty) else -(it * kotlin.math.abs(position.netQty)) }
}

/** The trades a position removal would void, and those among them that booked realised P&L. */
data class RemovalPlan(
    val instrumentKey: String,
    val trades: List<TransactionEntity>,
    val realising: List<TransactionEntity>,
    /** Earlier trades on the same contract that are kept (completed cycles). */
    val keptEarlier: Int,
)

/** [matchedRemoved]: rows identical to trades imported before and later removed; they are not added back. */
data class ImportOutcome(val added: Int, val duplicates: Int, val errors: List<CsvImport.Error>, val matchedRemoved: Int = 0)

/**
 * Single source of portfolio numbers: every screen observes [state], which is produced by the
 * core engines from stored transactions and cached market data.
 */
class PortfolioRepository(
    private val db: VimanaDatabase,
    private val settings: SettingsRepository,
    private val dates: Flow<LocalDate> = istDates(),
) {

    private fun today() = LocalDate.now(IST)

    /** The date-bound inputs, re-queried when the date changes. */
    private data class Dated(val today: LocalDate, val chains: List<OptionChainRowEntity>, val mtm: List<DailyMtmEntity>)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val dated: Flow<Dated> = dates.flatMapLatest { d ->
        combine(db.derivatives().observeLatestChains(MarketKeys.UNDERLYING, d.toEpochDay()),
            db.dailyMtm().observeSince(d.minusDays(MTM_DAYS).toEpochDay())) { c, m -> Dated(d, c, m) }
    }

    val state: Flow<PortfolioState> = combine(
        combine(db.transactions().observeActive(), db.priceAlerts().observeActive()) { t, a -> t to a },
        db.adjustments().observeActive(),
        db.market().observeQuotes(),
        dated,
        settings.settings,
    ) { (allTxns, alerts), adjs, quotes, (today, allChains, mtmRows), s ->
        // Sample data never mixes with real positions or totals.
        val (samples, txnRows) = allTxns.partition { it.source == SAMPLE }
        val prices = quotes.associate { it.instrumentKey to Paise(it.lastPaise) }
        val summary = PortfolioSummary.compute(
            transactions = txnRows.map { it.toCore() },
            adjustments = adjs.map { it.toCore() },
            method = s.costMethod,
            prices = prices,
            previousCloses = quotes.mapNotNull { q -> q.previousClosePaise?.let { q.instrumentKey to Paise(it) } }.toMap(),
            today = today,
        )
        val open = summary.valuations.map { it.position }
        val expired = open.filter { p -> p.instrument.expiry?.isBefore(today) == true }
        val halOpen = open.filter { it.instrument.underlying == MarketKeys.UNDERLYING && it !in expired }
        val halLegs = halOpen.map { Leg.from(it) }
        val fut = MarketKeys.nearestFuture(quotes, today) { it.instrumentKey }
        val spot = quotes.firstOrNull { it.instrumentKey == MarketKeys.SPOT }
        val under = (fut ?: spot)?.let { Paise(it.lastPaise) }
        // Hedges are looked for in the expiry that lasts as long as the futures, not simply the nearest one.
        val exposure = halLegs.filter { it.instrument.type == InstrumentType.FUTURE || it.instrument.type == InstrumentType.EQUITY }
        val hedgeExpiry = HedgeFinder.expiryFor(exposure, allChains.map { LocalDate.ofEpochDay(it.expiryEpochDay) }.toSet())
        PortfolioState(
            summary = summary,
            transactions = txnRows.sortedWith(compareByDescending<TransactionEntity> { it.tradeEpochDay }.thenByDescending { it.id }),
            underlyingPrice = under,
            underlyingLabel = when { fut != null -> "HAL futures"; spot != null -> "HAL spot"; else -> null },
            spotPrice = spot?.let { Paise(it.lastPaise) },
            hedge = halLegs.takeIf { it.isNotEmpty() }?.let { HedgeAnalysis.of(it, prices) },
            stress = if (halLegs.isNotEmpty() && under != null) StressTest.run(halLegs, under, prices, today) else null,
            payoff = PayoffCurve.of(halLegs, under, prices, today, Paise(halOpen.sumOf { it.openCharges.value })),
            finder = if (halLegs.isEmpty()) null
                else HedgeFinder.suggest(exposure, allChains.filter { it.expiryEpochDay == hedgeExpiry?.toEpochDay() }.toChain()),
            recovery = if (halLegs.isNotEmpty() && summary.lifetimeRealised.value < 0) recoveryPrices(halLegs, summary.lifetimeRealised) else emptyList(),
            lossRecovery = LossRecovery.compute(summary, today),
            adjustments = adjs.sortedByDescending { it.epochDay },
            expiredOpen = expired,
            rollovers = open.filter { it.instrument.type == InstrumentType.FUTURE && it !in expired }.mapNotNull { pos ->
                val exp = pos.instrument.expiry!!
                val days = java.time.temporal.ChronoUnit.DAYS.between(today, exp)
                if (days > 10) return@mapNotNull null
                // Within 10 days of expiry the held contract is the near month; the far month is the second one after it.
                val far = quotes.filter { it.instrumentKey.startsWith("${pos.instrument.underlying}:FUTURE:") && it.instrumentKey > pos.instrument.key }
                    .sortedBy { it.instrumentKey }.getOrNull(1)
                Rollover(pos, days, far?.let { LocalDate.parse(it.instrumentKey.substringAfterLast(':')) }, prices[pos.instrument.key],
                    far?.let { Paise(it.lastPaise) }, quotes.firstOrNull { it.instrumentKey == pos.instrument.key }?.asOfMillis, far?.asOfMillis)
            },
            today = today,
            pnlDay = pnlDay(txnRows, open - expired.toSet(), quotes, today, s.holidays),
        ).withLegs(txnRows, prices, allChains, s.costMethod, today,
            earlier = quotes.filter { java.time.Instant.ofEpochMilli(it.asOfMillis).isBefore(today.atStartOfDay(IST).toInstant()) }
                .map { it.instrumentKey }.toSet()).copy(
            alerts = alerts, samples = samples, alertIssues = alertIssues(alerts, txnRows),
            futureExpiries = quotes.mapNotNull { q ->
                q.instrumentKey.takeIf { it.startsWith("${MarketKeys.UNDERLYING}:FUTURE:") }?.substringAfterLast(':')
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            }.filter { !it.isBefore(today) }.sorted(),
            mtmHistory = MtmHistory.last30(mtmRows.map {
                DailyMtm(LocalDate.ofEpochDay(it.epochDay), Paise(it.dayPnlPaise), it.lifetimeNetPaise?.let(::Paise))
            }, today),
        )
    }.flowOn(Dispatchers.Default)

    /** The latest session among the prices of [open] legs; [today] as soon as a trade is dated today. */
    private fun pnlDay(
        txns: List<TransactionEntity>, open: List<Position>, quotes: List<QuoteEntity>, today: LocalDate, holidays: Map<LocalDate, String>?,
    ): LocalDate? {
        if (txns.any { it.tradeEpochDay == today.toEpochDay() }) return today
        val keys = open.map { it.instrument.key }.toSet()
        return quotes.filter { it.instrumentKey in keys }.maxOfOrNull { it.asOfMillis }
            ?.let { MarketCalendar.sessionOf(java.time.Instant.ofEpochMilli(it).atZone(IST), holidays) }
    }

    private fun netOf(legs: List<LegView>, f: (LegView) -> Double?): Double? =
        if (legs.isNotEmpty() && legs.all { f(it) != null }) legs.sumOf { f(it)!! } else null

    /**
     * Rolls an open position to [nextExpiry]: closes it and opens the same quantity and direction in the later
     * expiry, in one database transaction, each trade audited. Returns validation errors (nothing saved), or empty.
     */
    suspend fun rollover(p: Position, date: String, nextExpiry: LocalDate?, closePrice: String, openPrice: String, closeCharges: String,
        openCharges: String): List<String> =
        when (val r = `in`.smkt.vimana.core.portfolio.Rollover.plan(p, date, nextExpiry, closePrice, openPrice, closeCharges, openCharges,
            nextLotSize = nextExpiry?.let { db.derivatives().lotSizeFor(p.instrument.underlying, it.toEpochDay()) })) {
            is `in`.smkt.vimana.core.portfolio.Rollover.Result.Invalid -> r.errors
            is `in`.smkt.vimana.core.portfolio.Rollover.Result.Ok -> {
                val now = now()
                db.transactions().insertAllWithAudit(listOf(r.close.toEntity("MANUAL", null, now), r.open.toEntity("MANUAL", null, now)), now, "rollover")
                emptyList()
            }
        }

    /**
     * Stores today's P&L snapshot (overwrites earlier snapshots of the same day). Skipped when today's P&L is unknown,
     * or when the price of any open position still trading is not from today's session (before 09:15, or a failed refresh left old prices),
     * so yesterday's move is never saved under today's date. Returns true when a snapshot was saved.
     */
    suspend fun recordDailyMtm(nowMillis: Long = now()): Boolean {
        val s = state.first()
        val stamps = db.market().observeQuotes().first().associate { it.instrumentKey to java.time.Instant.ofEpochMilli(it.asOfMillis) }
        val fresh = MtmHistory.canRecord((s.summary.valuations.map { it.position } - s.expiredOpen.toSet()).map { stamps[it.instrument.key] }, s.today, IST)
        val day = s.summary.todayPnl?.takeIf { fresh } ?: return false
        db.dailyMtm().upsert(DailyMtmEntity(s.today.toEpochDay(), day.value, s.summary.lifetimeNet?.value, nowMillis))
        return true
    }

    private fun PortfolioState.withLegs(
        txnRows: List<TransactionEntity>, prices: Map<String, Paise>, chainRows: List<OptionChainRowEntity>,
        method: CostMethod, today: LocalDate, earlier: Set<String> = emptySet(),
    ): PortfolioState {
        val sources = txnRows.groupBy { it.instrumentKey }.mapValues { (_, r) -> r.map { it.source }.toSet() }
        val legs = summary.valuations.map { v ->
            val i = v.position.instrument
            val row = chainRows.firstOrNull { it.expiryEpochDay == i.expiry?.toEpochDay() && it.strikePaise == i.strike?.value }
            val iv = when (i.type) { InstrumentType.CALL -> row?.callIv; InstrumentType.PUT -> row?.putIv; else -> null }
            val forward = i.expiry?.let { prices["${i.underlying}:FUTURE:$it"] }
            LegView.of(v.position, v.price, sources[i.key].orEmpty(), forward, iv, today)
                .copy(markFromEarlierDay = v.price != null && i.key in earlier)
        }
        val hal = legs.filter { it.position.instrument.underlying == MarketKeys.UNDERLYING && it.position.instrument.expiry?.isBefore(today) != true }
        return copy(
            legs = legs,
            // Expired legs waiting for settlement have no volatility figure and move no more, so they must not blank the book's delta.
            netDelta = if (hal.isNotEmpty() && hal.all { it.delta != null }) hal.sumOf { it.delta!! } else null,
            netGamma = netOf(hal) { it.gamma },
            netTheta = netOf(hal) { it.theta },
            netVega = netOf(hal) { it.vega },
            futuresNotional = Paise(hal.filter { it.position.instrument.type == InstrumentType.FUTURE }.sumOf { it.position.openCost.value }),
            realised = summary.ledger?.let { RealisedLedger.of(txnRows.map { t -> t.toCore() }, it) } ?: RealisedLedger.of(txnRows.map { it.toCore() }, method),
        )
    }

    private fun alertIssues(alerts: List<PriceAlertEntity>, txns: List<TransactionEntity>): Map<Long, String> {
        val open = txns.groupBy { it.instrumentKey }.mapValues { (_, r) -> r.sumOf { if (it.side == "BUY") it.quantity else -it.quantity } }
        val now = LegAlerts.orphans(alerts.filter { it.orphanedAtMillis == null }.map {
            LegAlert(it.id, it.legKey, it.watchKey, it.direction == "ABOVE", Paise(it.levelPaise), it.legQuantityAtCreate)
        }, open)
        return alerts.mapNotNull { a -> (a.orphanReason ?: now[a.id])?.let { a.id to it } }.toMap()
    }

    /** Adds a spot price alert linked to an open leg (audited). Throws IllegalArgumentException if the leg is not open. */
    suspend fun addAlert(legKey: String, above: Boolean, level: Paise, note: String): Long {
        require(level.value > 0) { "Enter a price above zero" }
        val qty = openQuantities()[legKey] ?: 0
        require(qty != 0) { "Alerts must be linked to an open position" }
        val underlying = legKey.substringBefore(':')
        return db.priceAlerts().save(PriceAlertEntity(legKey = legKey, underlying = underlying,
            watchKey = Instrument(underlying, InstrumentType.EQUITY).key, direction = if (above) "ABOVE" else "BELOW",
            levelPaise = level.value, note = note.trim(), legQuantityAtCreate = qty, createdAtMillis = 0), replacing = null, now = now())
    }

    suspend fun removeAlert(id: Long) = db.priceAlerts().remove(id, now())

    /** Net open quantity of each instrument from real (non-sample) trades. */
    suspend fun openQuantities(): Map<String, Int> = db.transactions().all().filter { !it.voided && it.source != SAMPLE }
        .groupBy { it.instrumentKey }.mapValues { (_, r) -> r.sumOf { if (it.side == "BUY") it.quantity else -it.quantity } }.filterValues { it != 0 }

    suspend fun add(t: Transaction): Long = db.transactions().insertWithAudit(t.toEntity("MANUAL", null, now()), now())

    suspend fun void(id: Long, reason: String): Boolean = db.transactions().voidWithAudit(id, reason, now())

    /** Corrects a trade by voiding it and recording the corrected copy, keeping its place in the day (audited). */
    suspend fun edit(oldId: Long, t: Transaction, reason: String): Long {
        val old = checkNotNull(db.transactions().byId(oldId)) { "Trade not found" }
        val e = t.toEntity(old.source, null, now()).copy(tradePlanId = old.tradePlanId)
        return db.transactions().replaceWithAudit(oldId, e, reason, now())
    }

    /** What removing a position would void: only its current open cycle. Earlier completed cycles are never touched. */
    suspend fun removalPlan(instrumentKey: String): RemovalPlan {
        val rows = db.transactions().activeFor(instrumentKey).filter { it.source != SAMPLE }
        val cycle = AccountingEngine.currentCycle(rows.map { it.toCore() })
        val byId = rows.associateBy { it.id }
        return RemovalPlan(instrumentKey, cycle.tradeIds.mapNotNull(byId::get), cycle.realising.mapNotNull(byId::get), rows.size - cycle.tradeIds.size)
    }

    /**
     * Removes the current open cycle of a position (audited, atomic). If the cycle contains trades
     * that booked realised P&L, [confirmRealising] must be true, because voiding them changes realised figures.
     */
    /** Voids every SAMPLE transaction (audited). Real MANUAL, CSV and BROKER rows are never touched. Returns how many. */
    suspend fun clearSamples(): Int = db.transactions().clearSamples(System.currentTimeMillis())

    suspend fun removePosition(plan: RemovalPlan, reason: String, confirmRealising: Boolean): Int {
        require(plan.realising.isEmpty() || confirmRealising) { "Confirm removal of trades that booked P&L" }
        return db.transactions().voidTradesWithAudit(plan.trades.map { it.id }, reason, now())
    }

    /**
     * Sets the carried-forward lifetime loss. An earlier figure is voided and the new one recorded
     * in one database transaction; both steps are audited.
     */
    suspend fun setCarriedForwardLoss(date: LocalDate, loss: Paise, note: String) {
        require(loss.value > 0) { "Enter the loss as a positive amount" }
        db.withTransaction {
            db.adjustments().activeOnce().filter { LossRecovery.isCarriedForward(it.note) }
                .forEach { voidAdjustment(it.id, "Replaced by new carried-forward loss") }
            addAdjustment(date, -loss, LossRecovery.CARRIED_FORWARD + if (note.isBlank()) "" else ": $note")
        }
    }

    suspend fun voidAdjustment(id: Long, reason: String): Boolean = db.adjustments().voidWithAudit(id, reason, now())

    suspend fun import(text: String): ImportOutcome {
        val parsed = CsvImport.parse(text)
        val rows = parsed.rows.map { it.transaction.toEntity("CSV", it.ref, now()) }
        val added = if (rows.isEmpty()) 0 else db.transactions().importWithAudit(rows, now())
        // A row matching a trade you removed is not added back; it is counted apart so the message says so.
        val removed = if (added == rows.size) 0 else rows.mapNotNull { it.externalRef }.chunked(SQL_IN_LIMIT)
            .sumOf { db.transactions().voidedRefs("CSV", it).size }
        return ImportOutcome(added, rows.size - added - removed, parsed.errors, matchedRemoved = removed)
    }

    /** Closes an expired position at its settlement value. Recorded as a new transaction; nothing is edited. */
    suspend fun settleExpiry(position: Position, underlyingSettlement: Paise, charges: Paise = Paise.ZERO): Long =
        add(AccountingEngine.expirySettlement(position, underlyingSettlement, 0).copy(charges = charges))

    /** The entry and its audit record are written in one transaction (audit M10). */
    suspend fun addAdjustment(date: LocalDate, amount: Paise, note: String): Long = db.withTransaction {
        val id = db.adjustments().insert(RealisedAdjustmentEntity(epochDay = date.toEpochDay(), amountPaise = amount.value, note = note, createdAtMillis = now()))
        db.transactions().audit(AuditEntryEntity(atMillis = now(), entity = "adjustment", entityId = id, action = "CREATE", detail = "$amount: $note"))
        id
    }

    private fun now() = System.currentTimeMillis()
}

/** Transaction source for demo rows. */
const val SAMPLE = "SAMPLE"
private const val MTM_DAYS = 30L
private const val ROLL_TIME_GAP_MS = 2 * 60_000L
private const val SQL_IN_LIMIT = 500
