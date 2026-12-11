package `in`.smkt.vimana.core.accounting

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.money.sumOfPaise
import java.time.LocalDate

/**
 * An open lot. [cost] is the exact amount paid (long) or received (short) for [qty] units,
 * excluding charges; [charges] are the opening charges not yet realised.
 */
data class Lot(
    val openTxnId: Long,
    val openDate: LocalDate,
    val qty: Int,
    val isLong: Boolean,
    val cost: Paise,
    val charges: Paise,
) {
    val avgPriceRupees: Double get() = cost.value / 100.0 / qty
}

/** Audit record: [qty] units of lot [openTxnId] closed by transaction [closeTxnId]. */
data class ClosingMatch(
    val closeTxnId: Long,
    val openTxnId: Long,
    val instrumentKey: String,
    val date: LocalDate,
    val qty: Int,
    val wasLong: Boolean,
    val openCost: Paise,
    val closeValue: Paise,
    val grossPnl: Paise,
    val charges: Paise,
) {
    val netPnl: Paise get() = grossPnl - charges
}

data class Position(
    val instrument: Instrument,
    val lots: List<Lot>,
    val realisedGross: Paise,
    val realisedCharges: Paise,
    val firstTradeDate: LocalDate,
) {
    val netQty: Int get() = lots.sumOf { if (it.isLong) it.qty else -it.qty }
    val isOpen: Boolean get() = lots.isNotEmpty()
    val isLong: Boolean get() = netQty > 0
    /** Cost of open lots, positive for longs (paid) and for shorts (received). */
    val openCost: Paise get() = lots.sumOfPaise { it.cost }
    val openCharges: Paise get() = lots.sumOfPaise { it.charges }
    val avgPriceRupees: Double? get() = if (netQty == 0) null else openCost.value / 100.0 / kotlin.math.abs(netQty)
    val realisedNet: Paise get() = realisedGross - realisedCharges

    /** Gross unrealised P&L at [price] (before charges). */
    fun unrealisedGross(price: Paise): Paise {
        val mv = price * kotlin.math.abs(netQty)
        return if (isLong) mv - openCost else openCost - mv
    }

    /** Unrealised P&L after the opening charges already paid on the open lots. */
    fun unrealisedNet(price: Paise): Paise = unrealisedGross(price) - openCharges
}

data class LedgerIssue(val txnId: Long?, val message: String)

/**
 * Result of replaying every transaction. Deterministic: the same inputs always give the same ledger.
 */
data class Ledger(
    val method: CostMethod,
    val positions: Map<String, Position>,
    val matches: List<ClosingMatch>,
    val adjustments: List<RealisedAdjustment>,
    val issues: List<LedgerIssue>,
    private val cashFlow: Paise,
) {
    val openPositions: List<Position> get() = positions.values.filter { it.isOpen }
    val tradeRealisedNet: Paise get() = positions.values.sumOfPaise { it.realisedNet }
    val adjustmentsTotal: Paise get() = adjustments.sumOfPaise { it.amount }
    /** Lifetime realised P&L, net of all charges, including historical adjustments. */
    val lifetimeRealised: Paise get() = tradeRealisedNet + adjustmentsTotal

    /**
     * Reconciliation: net cash flow of all trades must equal realised P&L minus the capital still
     * tied up in open positions. Returns the difference, which must be zero.
     */
    fun reconciliationDifference(): Paise {
        val openCapital = positions.values.flatMap { it.lots }.sumOfPaise { lot ->
            (if (lot.isLong) -lot.cost else lot.cost) - lot.charges
        }
        return cashFlow - (tradeRealisedNet + openCapital)
    }
}

/**
 * Portfolio accounting engine. Replays transactions in (date, id) order, matching closes to
 * open lots by FIFO or weighted-average cost. Supports partial closes, multiple entries/exits,
 * position reversals (a sell larger than the long position opens a short) and expiry settlement.
 */
class AccountingEngine(private val method: CostMethod = CostMethod.FIFO) {

    private class MutablePosition(val instrument: Instrument, val firstDate: LocalDate) {
        val lots = ArrayDeque<Lot>()
        var realisedGross = Paise.ZERO
        var realisedCharges = Paise.ZERO
        var expired = false
    }

    fun process(transactions: List<Transaction>, adjustments: List<RealisedAdjustment> = emptyList()): Ledger {
        val issues = mutableListOf<LedgerIssue>()
        val ids = HashSet<Long>()
        transactions.forEach { if (!ids.add(it.id)) issues += LedgerIssue(it.id, "Duplicate transaction id") }

        val positions = LinkedHashMap<String, MutablePosition>()
        val matches = mutableListOf<ClosingMatch>()
        var cash = Paise.ZERO

        for (t in transactions.sortedWith(REPLAY_ORDER)) {
            val p = positions.getOrPut(t.instrument.key) { MutablePosition(t.instrument, t.date) }
            val expiry = t.instrument.expiry
            if (expiry != null && t.date.isAfter(expiry) && t.kind == TxnKind.TRADE) {
                issues += LedgerIssue(t.id, "Trade dated after instrument expiry $expiry")
            }
            if (p.expired && t.kind == TxnKind.TRADE) issues += LedgerIssue(t.id, "Trade after expiry settlement")
            if (t.kind == TxnKind.EXPIRY_SETTLEMENT) p.expired = true

            cash += if (t.side == Side.BUY) -t.value else t.value
            cash -= t.charges
            apply(p, t, matches)
            if (t.kind == TxnKind.EXPIRY_SETTLEMENT && p.lots.isNotEmpty()) {
                issues += LedgerIssue(t.id, "Expiry settlement did not close the whole position")
            }
        }

        return Ledger(
            method = method,
            positions = positions.mapValues { (_, m) ->
                Position(m.instrument, m.lots.toList(), m.realisedGross, m.realisedCharges, m.firstDate)
            },
            matches = matches,
            adjustments = adjustments.sortedWith(compareBy({ it.date }, { it.id })),
            issues = issues,
            cashFlow = cash,
        )
    }

    private fun apply(p: MutablePosition, t: Transaction, matches: MutableList<ClosingMatch>) {
        val buying = t.side == Side.BUY
        var remaining = t.quantity
        var chargesLeft = t.charges

        // Close opposite-direction lots first.
        while (remaining > 0 && p.lots.isNotEmpty() && p.lots.first().isLong == !buying) {
            val lot = p.lots.removeFirst()
            val q = minOf(remaining, lot.qty)
            val full = q == lot.qty
            val lotCost = if (full) lot.cost else Paise.prorate(lot.cost, q, lot.qty)
            val lotCharges = if (full) lot.charges else Paise.prorate(lot.charges, q, lot.qty)
            // Last unit of this transaction takes the charge remainder so totals reconcile exactly.
            val closeCharges = if (q == remaining) chargesLeft else Paise.prorate(t.charges, q, t.quantity)
            chargesLeft -= closeCharges
            val closeValue = t.price * q
            val gross = if (lot.isLong) closeValue - lotCost else lotCost - closeValue
            val charges = lotCharges + closeCharges
            p.realisedGross += gross
            p.realisedCharges += charges
            matches += ClosingMatch(t.id, lot.openTxnId, t.instrument.key, t.date, q, lot.isLong, lotCost, closeValue, gross, charges)
            if (!full) p.lots.addFirst(lot.copy(qty = lot.qty - q, cost = lot.cost - lotCost, charges = lot.charges - lotCharges))
            remaining -= q
        }

        // Whatever is left opens (or adds to) a position in the transaction's direction.
        if (remaining > 0) {
            val newLot = Lot(t.id, t.date, remaining, buying, t.price * remaining, chargesLeft)
            if (method == CostMethod.WEIGHTED_AVERAGE && p.lots.isNotEmpty()) {
                val merged = p.lots.fold(newLot) { acc, l ->
                    acc.copy(qty = acc.qty + l.qty, cost = acc.cost + l.cost, charges = acc.charges + l.charges,
                        openTxnId = minOf(acc.openTxnId, l.openTxnId), openDate = minOf(acc.openDate, l.openDate))
                }
                p.lots.clear()
                p.lots.addLast(merged)
            } else {
                p.lots.addLast(newLot)
            }
        }
    }

    companion object {
        /** The order transactions are replayed in: date, then entry sequence, then id. */
        val REPLAY_ORDER: Comparator<Transaction> = compareBy({ it.date }, { it.sequence }, { it.id })

        /**
         * The trades of the current open cycle of one contract: everything since it was last flat.
         * A trade that crosses through zero (long to short) starts the new cycle. [realising] are
         * the cycle's trades that closed lots and so booked realised P&L; removing those changes
         * realised figures, so the owner must confirm them explicitly.
         */
        fun currentCycle(trades: List<Transaction>): Cycle {
            val ordered = trades.sortedWith(REPLAY_ORDER)
            var net = 0L
            var start = 0
            val realisingAt = BooleanArray(ordered.size)
            ordered.forEachIndexed { i, t ->
                val before = net
                net += t.signedQty
                realisingAt[i] = before != 0L && (before > 0) != (t.signedQty > 0)
                when {
                    net == 0L -> start = i + 1
                    before != 0L && (before > 0) != (net > 0) -> start = i
                }
            }
            val cycle = ordered.drop(start)
            return Cycle(cycle.map { it.id }, cycle.filterIndexed { k, _ -> realisingAt[start + k] }.map { it.id }, net)
        }

        /**
         * Builds the closing transaction that settles an open position at expiry.
         * Options settle at intrinsic value; futures at the final settlement price.
         */
        fun expirySettlement(position: Position, underlyingSettlement: Paise, id: Long): Transaction {
            val inst = position.instrument
            val expiry = requireNotNull(inst.expiry) { "Instrument has no expiry" }
            require(position.netQty != 0) { "Position is already flat" }
            return Transaction(
                id = id,
                instrument = inst,
                side = if (position.isLong) Side.SELL else Side.BUY,
                quantity = kotlin.math.abs(position.netQty),
                price = inst.intrinsicAt(underlyingSettlement),
                date = expiry,
                kind = TxnKind.EXPIRY_SETTLEMENT,
                notes = "Expiry settlement at underlying ${underlyingSettlement}",
            )
        }
    }
}

/** See [AccountingEngine.currentCycle]. */
data class Cycle(val tradeIds: List<Long>, val realising: List<Long>, val netQty: Long)
