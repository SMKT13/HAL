package `in`.smkt.vimana.data

import androidx.room.withTransaction
import `in`.smkt.vimana.core.accounting.AccountingEngine
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.ActualExit
import `in`.smkt.vimana.core.strategy.ClosedTrade
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.core.strategy.Evaluation
import `in`.smkt.vimana.core.strategy.PerformanceReport
import `in`.smkt.vimana.core.strategy.StrategyEvaluator
import `in`.smkt.vimana.core.strategy.StrategyVersion
import `in`.smkt.vimana.core.strategy.TradePlan
import `in`.smkt.vimana.data.db.JournalEntryEntity
import `in`.smkt.vimana.data.db.TradePlanEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.db.toEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import `in`.smkt.vimana.core.market.InstrumentType

/** The strategy version applied to newly created plans. Older plans keep their own version. */
val CURRENT_STRATEGY = StrategyVersion.ORIGINAL_V1

data class PlanView(
    val entity: TradePlanEntity,
    val plan: TradePlan,
    val instrument: Instrument,
    val openQty: Int,
    /** Net realised P&L of closes linked to this plan; null until something is closed. */
    val realised: Paise?,
    val evaluation: Evaluation,
    val journal: List<JournalEntryEntity>,
)

data class PlansState(val plans: List<PlanView>, val report: PerformanceReport)

class TradePlanRepository(
    private val db: VimanaDatabase,
    /** The owner's cost method, so plan P&L matches the Portfolio figures. */
    private val costMethod: Flow<CostMethod> = kotlinx.coroutines.flow.flowOf(CostMethod.FIFO),
) {

    val state: Flow<PlansState> = combine(
        db.tradePlans().observeAll(),
        db.transactions().observeActive(),
        db.market().observeAllCandles("1d"),
        db.journal().observeAll(),
        costMethod,
    ) { plans, allRows, candles, notes, method ->
        // Sample rows never enter real accounting (they would share FIFO lots with real trades).
        val txns = allRows.filter { it.source != SAMPLE }.map { it.toCore() }
        val ledger = AccountingEngine(method).process(txns)
        val byKey = candles.groupBy { it.instrumentKey }
        val open = openQuantities(plans, txns)
        val planTrades = txns.filter { it.tradePlanId != null }.map { it.id }.toSet()
        val byId = txns.associateBy { it.id }
        val views = plans.map { e ->
            val plan = e.toCore()
            val linked = txns.filter { it.tradePlanId == e.id }
            val ids = linked.map { it.id }.toSet()
            val inst = linked.firstOrNull()?.instrument ?: instrumentFromKey(e.instrumentKey)
            val entrySide = if (plan.direction == Direction.LONG) Side.BUY else Side.SELL
            val openQty = open.getValue(e.id)
            // Closes recorded outside the plan (Close position, rollover, expiry settlement) belong to it by the lot they closed.
            // Weighted average merges lots, so there the lot's plan is unknown and the P&L is left blank, not guessed.
            val outside = if (method != CostMethod.FIFO || openQty == linkedOpen(plan.direction, linked)) emptyList()
                else ledger.matches.filter { it.openTxnId in ids && it.closeTxnId !in planTrades }
            val closes = ledger.matches.filter { it.closeTxnId in ids } + outside
            val realised = if (closes.isEmpty()) null else closes.fold(Paise.ZERO) { a, m -> a + m.netPnl }
            val exitTxn = (linked.filter { it.side != entrySide } + outside.mapNotNull { byId[it.closeTxnId] }).maxByOrNull { it.date }
            val exit = if (openQty <= 0 && exitTxn != null) ActualExit(exitTxn.price, endOfDay(exitTxn.date)) else null
            val path = byKey[e.instrumentKey].orEmpty().map { it.toCore() }
            PlanView(e, plan, inst, openQty, realised, StrategyEvaluator.evaluate(plan, path, exit), notes.filter { it.tradePlanId == e.id })
        }
        val closed = views.filter { it.openQty <= 0 && it.realised != null }.map { ClosedTrade(it.plan, it.realised!!, it.evaluation) }
        PlansState(views, PerformanceReport.of(closed))
    }.flowOn(Dispatchers.Default)

    /** Creates the plan and its linked entry transaction together. Plan values are never edited afterwards. */
    suspend fun create(plan: TradePlan, instrument: Instrument, entryDate: LocalDate, qty: Int, charges: Paise, notes: String): Long {
        val now = System.currentTimeMillis()
        // Plan and entry trade are written together or not at all.
        return db.withTransaction { createIn(plan, instrument, entryDate, qty, charges, notes, now) }
    }

    private suspend fun createIn(plan: TradePlan, instrument: Instrument, entryDate: LocalDate, qty: Int, charges: Paise, notes: String, now: Long): Long {
        val id = db.tradePlans().insert(
            TradePlanEntity(
                strategyVersion = plan.strategy.name, setup = plan.setup, direction = plan.direction.name,
                instrumentKey = instrument.key, entryPaise = plan.entry.value, stopLossPaise = plan.stopLoss?.value,
                target1Paise = plan.target1?.value, target2Paise = plan.target2?.value,
                entryTimeMillis = startOfDay(entryDate).toEpochMilli(), notes = notes, createdAtMillis = now,
            )
        )
        val t = Transaction(0, instrument, if (plan.direction == Direction.LONG) Side.BUY else Side.SELL, qty, plan.entry, entryDate, charges, notes = "Plan #$id entry", tradePlanId = id)
        db.transactions().insertWithAudit(t.toEntity("MANUAL", null, now), now)
        return id
    }

    suspend fun recordExit(view: PlanView, date: LocalDate, price: Paise, qty: Int, charges: Paise): Long {
        val now = System.currentTimeMillis()
        val side = if (view.plan.direction == Direction.LONG) Side.SELL else Side.BUY
        val t = Transaction(0, view.instrument, side, qty, price, date, charges, notes = "Plan #${view.entity.id} exit", tradePlanId = view.entity.id)
        return db.transactions().insertWithAudit(t.toEntity("MANUAL", null, now), now)
    }

    suspend fun addNote(planId: Long, text: String) =
        db.journal().insert(JournalEntryEntity(tradePlanId = planId, atMillis = System.currentTimeMillis(), text = text))

    companion object {
        private fun linkedOpen(d: Direction, linked: List<Transaction>): Int {
            val entry = if (d == Direction.LONG) Side.BUY else Side.SELL
            return linked.sumOf { if (it.side == entry) it.quantity else -it.quantity }
        }

        /**
         * What is still open under each plan: its own entries less its own exits, but never more than the position really
         * held. A position closed from its card, rolled over or settled at expiry has no exit linked to the plan, and the
         * plan used to stay open and keep alerting. What is held goes to the newest plans first (the oldest closed first).
         */
        internal fun openQuantities(plans: List<TradePlanEntity>, txns: List<Transaction>): Map<Long, Int> {
            val held = txns.groupBy { it.instrument.key }.mapValues { (_, t) -> t.sumOf { it.signedQty.toLong() } }.toMutableMap()
            val linked = txns.groupBy { it.tradePlanId }
            return plans.sortedByDescending { it.id }.associate { e ->
                val direction = Direction.valueOf(e.direction)
                val own = linkedOpen(direction, linked[e.id].orEmpty())
                val net = held[e.instrumentKey] ?: 0L
                val sign = if (direction == Direction.LONG) 1 else -1
                val open = if (own <= 0) own else minOf(own.toLong(), (net * sign).coerceAtLeast(0)).toInt()
                if (open > 0) held[e.instrumentKey] = net - open * sign
                e.id to open
            }
        }

        /** Plans store dates only; entries are treated as at the open and exits at the close (IST). */
        fun startOfDay(d: LocalDate): Instant = d.atTime(LocalTime.of(9, 15)).atZone(IST).toInstant()
        fun endOfDay(d: LocalDate): Instant = d.atTime(LocalTime.of(15, 30)).atZone(IST).toInstant()

        fun instrumentFromKey(key: String): Instrument {
            val p = key.split(':')
            val type = InstrumentType.valueOf(p[1])
            return Instrument(p[0], type, p.getOrNull(2)?.let(LocalDate::parse), p.getOrNull(3)?.toLong()?.let(::Paise))
        }
    }
}

fun TradePlanEntity.toCore() = TradePlan(
    id = id,
    strategy = StrategyVersion.valueOf(strategyVersion),
    setup = setup,
    direction = Direction.valueOf(direction),
    entry = Paise(entryPaise),
    stopLoss = stopLossPaise?.let(::Paise),
    target1 = target1Paise?.let(::Paise),
    target2 = target2Paise?.let(::Paise),
    entryTime = Instant.ofEpochMilli(entryTimeMillis),
)
