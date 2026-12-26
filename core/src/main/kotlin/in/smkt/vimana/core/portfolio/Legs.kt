package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.accounting.AccountingEngine
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.Ledger
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.Black76
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * One open leg as shown in F&O Positions. Every computed value carries its formula. Null values are
 * unavailable (no price, no IV), never estimated from nothing.
 */
data class LegView(
    val position: Position,
    val sources: Set<String>,
    val entry: Paise?,
    val mark: Paise?,
    val mtm: Paise?,
    /** MTM as % of the open cost. */
    val mtmPct: Double?,
    /** Delta per unit (futures 1, options from Black-76). */
    val unitDelta: Double?,
    /** unitDelta × signed quantity: underlying units this leg behaves like. */
    val delta: Double?,
    val deltaFormula: String,
    /** Position gamma, theta (₹ per day) and vega (₹ per volatility point): per-unit values × signed quantity. */
    val gamma: Double? = null,
    val theta: Double? = null,
    val vega: Double? = null,
    val greeksFormula: String = "",
    /** The mark is an older last trade (no trade today), so MTM uses a price from an earlier day. */
    val markFromEarlierDay: Boolean = false,
) {
    companion object {
        private const val DAYS_PER_YEAR = 365.0
        private const val PCT = 100.0

        /**
         * [forward] is the futures price of the leg's expiry (Black-76 forward); [iv] the option's implied
         * volatility as a fraction from the chain. Rate is taken as 0, which moves delta by well under 1%
         * for a monthly contract.
         */
        @Suppress("LongParameterList")
        fun of(p: Position, mark: Paise?, sources: Set<String>, forward: Paise?, iv: Double?, today: LocalDate): LegView {
            val qty = p.netQty
            val entry = p.avgPriceRupees?.let { Paise.ofRupees(it) }
            val mtm = mark?.let { p.unrealisedGross(it) }
            val mtmPct = mtm?.takeIf { p.openCost.value != 0L }?.let { it.value * PCT / p.openCost.value }
            val (unit, formula) = when (p.instrument.type) {
                InstrumentType.FUTURE, InstrumentType.EQUITY -> 1.0 to "Futures: delta 1 per unit × $qty"
                InstrumentType.CALL, InstrumentType.PUT -> optionDelta(p, forward, iv, today)
            }
            val s = when (p.instrument.type) {
                InstrumentType.FUTURE, InstrumentType.EQUITY -> Black76.Sensitivities(0.0, 0.0, 0.0)
                InstrumentType.CALL, InstrumentType.PUT -> optionSensitivities(p, forward, iv, today)
            }
            val gFormula = if (s == null) "Unavailable: needs the futures price and the option's IV from the chain"
                else if (!p.instrument.type.isOption) "Futures: gamma, theta and vega are 0"
                else String.format(Locale.ROOT, "Black-76 per unit: gamma %.5f, theta ₹%.2f/day, vega ₹%.2f per vol point; × %d",
                    s.gamma, s.thetaPerDay, s.vegaPerPoint, qty)
            return LegView(p, sources, entry, mark, mtm, mtmPct, unit, unit?.let { it * qty }, formula,
                s?.gamma?.times(qty), s?.thetaPerDay?.times(qty), s?.vegaPerPoint?.times(qty), gFormula)
        }

        private fun optionSensitivities(p: Position, forward: Paise?, iv: Double?, today: LocalDate): Black76.Sensitivities? {
            val exp = p.instrument.expiry
            val strike = p.instrument.strike
            if (listOf(forward, iv, exp, strike).any { it == null }) return null
            val years = maxOf(ChronoUnit.DAYS.between(today, exp!!), 0) / DAYS_PER_YEAR
            return Black76.sensitivities(forward!!.rupees, strike!!.rupees, years, iv!!)
        }

        private fun optionDelta(p: Position, forward: Paise?, iv: Double?, today: LocalDate): Pair<Double?, String> {
            val exp = p.instrument.expiry
            val strike = p.instrument.strike
            val missing = listOf(forward, iv, exp, strike).any { it == null }
            if (missing) return null to "Unavailable: needs the futures price and the option's IV from the chain"
            val years = maxOf(ChronoUnit.DAYS.between(today, exp!!), 0) / DAYS_PER_YEAR
            val isCall = p.instrument.type == InstrumentType.CALL
            val d = Black76.greeks(isCall, forward!!.rupees, strike!!.rupees, years, iv!!, 0.0).delta
            return d to String.format(Locale.ROOT, "Black-76: F %.2f, K %.2f, %.3f yr, IV %.1f%%, rate 0 → %.3f per unit × %d",
                forward.rupees, strike.rupees, years, iv * PCT, d, p.netQty)
        }
    }
}

/** How a realised line came about. */
enum class RealisedKind(val label: String) { SQUARE_OFF("Square-off"), PARTIAL("Partial exit"), ROLLOVER("Rollover"), EXPIRY("Expiry settlement"),
    /** Closed the whole position and opened the other way in one trade (long to short or short to long). */
    REVERSAL("Reversal") }

data class RealisedRow(
    val date: LocalDate,
    val instrumentLabel: String,
    val qty: Int,
    val wasLong: Boolean,
    val gross: Paise,
    val charges: Paise,
    val kind: RealisedKind,
    /** The closing transaction's id, so a journal tag can point at this line. 0 when unknown. */
    val closeTxnId: Long = 0,
    val type: InstrumentType = InstrumentType.FUTURE,
) {
    val net: Paise get() = gross - charges
}

/** Realised ledger: every closing trade with its kind, gross, charges and net, from the accounting engine. */
object RealisedLedger {
    fun of(txns: List<Transaction>, method: CostMethod): List<RealisedRow> = of(txns, AccountingEngine(method).process(txns))

    /** Same, from a ledger already replayed from exactly [txns]. */
    fun of(txns: List<Transaction>, ledger: Ledger): List<RealisedRow> {
        val byId = txns.associateBy { it.id }
        val ordered = txns.sortedWith(compareBy({ it.date }, { it.sequence }, { it.id }))
        // Open quantity of each instrument right after each trade.
        val after = mutableMapOf<Long, Int>()
        val running = mutableMapOf<String, Int>()
        ordered.forEach { t ->
            val k = t.instrument.key
            running[k] = (running[k] ?: 0) + if (t.side == `in`.smkt.vimana.core.accounting.Side.BUY) t.quantity else -t.quantity
            after[t.id] = running.getValue(k)
        }
        return ledger.matches.groupBy { it.closeTxnId }.mapNotNull { (closeId, ms) ->
            val close = byId[closeId] ?: return@mapNotNull null
            val kind = when {
                close.kind == `in`.smkt.vimana.core.accounting.TxnKind.EXPIRY_SETTLEMENT -> RealisedKind.EXPIRY
                isRoll(close, ordered) -> RealisedKind.ROLLOVER
                (after[closeId] ?: 0).let { a -> a != 0 && (a > 0) == (a - close.signedQty < 0) } -> RealisedKind.REVERSAL
                (after[closeId] ?: 0) != 0 -> RealisedKind.PARTIAL
                else -> RealisedKind.SQUARE_OFF
            }
            RealisedRow(close.date, close.instrument.label, ms.sumOf { it.qty }, ms.first().wasLong,
                Paise(ms.sumOf { it.grossPnl.value }), Paise(ms.sumOf { it.charges.value }), kind, closeId, close.instrument.type)
        }.sortedByDescending { it.date }
    }

    /** A futures close with a same-day opening trade in a later expiry of the same underlying, same direction. */
    private fun isRoll(close: Transaction, all: List<Transaction>): Boolean {
        val i = close.instrument
        if (i.type != InstrumentType.FUTURE) return false
        return all.any { o ->
            o.id != close.id && o.date == close.date && o.instrument.type == InstrumentType.FUTURE && o.instrument.underlying == i.underlying &&
                (o.instrument.expiry ?: LocalDate.MIN) > (i.expiry ?: LocalDate.MAX) && o.side != close.side
        }
    }
}

/** A spot price alert linked to a leg. */
data class LegAlert(val id: Long, val legKey: String, val watchKey: String, val above: Boolean, val level: Paise, val legQtyAtCreate: Int)

object LegAlerts {
    /** Alerts whose condition is met by the latest price of their watched instrument. */
    fun triggered(alerts: List<LegAlert>, prices: Map<String, Paise>): List<LegAlert> = alerts.filter { a ->
        val px = prices[a.watchKey] ?: return@filter false
        if (a.above) px >= a.level else px <= a.level
    }

    /**
     * Alerts that no longer match a position: the leg is closed, or its quantity changed since the alert
     * was set. Returns alert id to reason.
     */
    fun orphans(alerts: List<LegAlert>, openQty: Map<String, Int>): Map<Long, String> = alerts.mapNotNull { a ->
        val q = openQty[a.legKey] ?: 0
        when {
            q == 0 -> a.id to "Leg closed"
            q != a.legQtyAtCreate -> a.id to "Leg changed from ${a.legQtyAtCreate} to $q"
            else -> null
        }
    }.toMap()
}
