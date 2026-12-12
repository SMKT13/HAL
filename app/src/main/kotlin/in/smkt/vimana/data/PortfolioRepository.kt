package `in`.smkt.vimana.data

import `in`.smkt.vimana.core.accounting.LossRecovery
import androidx.room.withTransaction
import kotlinx.coroutines.flow.first
import `in`.smkt.vimana.core.accounting.AccountingEngine
import `in`.smkt.vimana.core.accounting.PortfolioSummary
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.InstrumentType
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
import `in`.smkt.vimana.data.db.TransactionEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toChain
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.db.toEntity
import `in`.smkt.vimana.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.LocalDate
import java.time.ZoneId

val IST: ZoneId = ZoneId.of("Asia/Kolkata")

/** Everything the Portfolio screen shows, all derived from the core engines. */
data class PortfolioState(
    val summary: PortfolioSummary,
    val transactions: List<TransactionEntity>,
    /** Price used for hedge and stress calculations (nearest HAL future, else spot); null if none. */
    val underlyingPrice: Paise?,
    val underlyingLabel: String?,
    val hedge: HedgeAnalysis?,
    val stress: StressTest.Result?,
    val finder: HedgeFinder.Result?,
    val recovery: List<Paise>,
    /** Progress towards zero lifetime loss. */
    val lossRecovery: `in`.smkt.vimana.core.accounting.LossRecovery,
    /** Active manual P&L adjustments, newest first, so they can be corrected. */
    val adjustments: List<`in`.smkt.vimana.data.db.RealisedAdjustmentEntity> = emptyList(),
    val expiredOpen: List<Position>,
    val rollovers: List<Rollover>,
    val today: LocalDate,
)

/**
 * Rolling an open futures position to the next expiry. [spread] is next minus current futures price
 * per unit; [cost] is what the roll adds for a long (spread × qty), negative when it earns.
 * Null prices mean the next-month quote is not available, so nothing is estimated.
 */
data class Rollover(val position: Position, val daysToExpiry: Long, val nextKey: String?, val currentPrice: Paise?, val nextPrice: Paise?) {
    val spread: Paise? get() = if (currentPrice != null && nextPrice != null) nextPrice - currentPrice else null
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

data class ImportOutcome(val added: Int, val duplicates: Int, val errors: List<CsvImport.Error>)

/**
 * Single source of portfolio numbers: every screen observes [state], which is produced by the
 * core engines from stored transactions and cached market data.
 */
class PortfolioRepository(private val db: VimanaDatabase, private val settings: SettingsRepository) {

    private fun today() = LocalDate.now(IST)

    val state: Flow<PortfolioState> = combine(
        db.transactions().observeActive(),
        db.adjustments().observeActive(),
        db.market().observeQuotes(),
        db.derivatives().observeLatestChain(MarketKeys.UNDERLYING, today().toEpochDay()),
        settings.settings,
    ) { txnRows, adjs, quotes, chainRows, s ->
        val today = today()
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
        val halLegs = open.filter { it.instrument.underlying == MarketKeys.UNDERLYING && it !in expired }.map { Leg.from(it) }
        val fut = MarketKeys.nearestFuture(quotes, today) { it.instrumentKey }
        val spot = quotes.firstOrNull { it.instrumentKey == MarketKeys.SPOT }
        val under = (fut ?: spot)?.let { Paise(it.lastPaise) }
        val chain = chainRows.toChain()
        PortfolioState(
            summary = summary,
            transactions = txnRows.sortedWith(compareByDescending<TransactionEntity> { it.tradeEpochDay }.thenByDescending { it.id }),
            underlyingPrice = under,
            underlyingLabel = when { fut != null -> "HAL futures"; spot != null -> "HAL spot"; else -> null },
            hedge = halLegs.takeIf { it.isNotEmpty() }?.let { HedgeAnalysis.of(it, prices) },
            stress = if (halLegs.isNotEmpty() && under != null) StressTest.run(halLegs, under, prices, today) else null,
            finder = halLegs.takeIf { it.isNotEmpty() }?.let { legs ->
                HedgeFinder.suggest(legs.filter { it.instrument.type == InstrumentType.FUTURE || it.instrument.type == InstrumentType.EQUITY }, chain)
            },
            recovery = if (halLegs.isNotEmpty() && summary.lifetimeRealised.value < 0) recoveryPrices(halLegs, summary.lifetimeRealised) else emptyList(),
            lossRecovery = `in`.smkt.vimana.core.accounting.LossRecovery.compute(summary, today),
            adjustments = adjs.sortedByDescending { it.epochDay },
            expiredOpen = expired,
            rollovers = open.filter { it.instrument.type == InstrumentType.FUTURE && it !in expired }.mapNotNull { pos ->
                val exp = pos.instrument.expiry!!
                val days = java.time.temporal.ChronoUnit.DAYS.between(today, exp)
                if (days > 10) return@mapNotNull null
                val next = quotes.filter { it.instrumentKey.startsWith("${pos.instrument.underlying}:FUTURE:") && it.instrumentKey > pos.instrument.key }.minByOrNull { it.instrumentKey }
                Rollover(pos, days, next?.instrumentKey, prices[pos.instrument.key], next?.let { Paise(it.lastPaise) })
            },
            today = today,
        )
    }.flowOn(Dispatchers.Default)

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
        val rows = db.transactions().activeFor(instrumentKey)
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

    suspend fun voidAdjustment(id: Long, reason: String) {
        if (db.adjustments().markVoided(id) == 1)
            db.transactions().audit(AuditEntryEntity(atMillis = now(), entity = "adjustment", entityId = id, action = "VOID", detail = reason))
    }

    suspend fun import(text: String): ImportOutcome {
        val parsed = CsvImport.parse(text)
        val rows = parsed.rows.map { it.transaction.toEntity("CSV", it.ref, now()) }
        val added = if (rows.isEmpty()) 0 else db.transactions().importWithAudit(rows, now())
        return ImportOutcome(added, rows.size - added, parsed.errors)
    }

    /** Closes an expired position at its settlement value. Recorded as a new transaction; nothing is edited. */
    suspend fun settleExpiry(position: Position, underlyingSettlement: Paise): Long =
        add(AccountingEngine.expirySettlement(position, underlyingSettlement, 0))

    suspend fun addAdjustment(date: LocalDate, amount: Paise, note: String): Long {
        val id = db.adjustments().insert(RealisedAdjustmentEntity(epochDay = date.toEpochDay(), amountPaise = amount.value, note = note, createdAtMillis = now()))
        db.transactions().audit(AuditEntryEntity(atMillis = now(), entity = "adjustment", entityId = id, action = "CREATE", detail = "$amount: $note"))
        return id
    }

    private fun now() = System.currentTimeMillis()
}
