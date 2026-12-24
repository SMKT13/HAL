package `in`.smkt.vimana.core.accounting

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.money.sumOfPaise
import java.time.LocalDate

data class PositionValuation(
    val position: Position,
    /** Null when no market price is available: the position is then shown as unvalued, never guessed. */
    val price: Paise?,
) {
    val unrealisedGross: Paise? get() = price?.let { position.unrealisedGross(it) }
    val unrealisedNet: Paise? get() = price?.let { position.unrealisedNet(it) }
}

/**
 * The only place portfolio totals are computed. Screens and Ask Vimana read these values;
 * they never recompute P&L themselves.
 */
data class PortfolioSummary(
    val valuations: List<PositionValuation>,
    /** Sum of gross open P&L; null if any open position has no price. */
    val openPnl: Paise?,
    val openCharges: Paise,
    val todayPnl: Paise?,
    val lifetimeRealised: Paise,
    /** Realised (net of charges, incl. adjustments) + open P&L net of opening charges. */
    val lifetimeNet: Paise?,
    /** Premium paid for currently open long options. */
    val investedPremium: Paise,
    val unpricedInstruments: List<String>,
    val issues: List<LedgerIssue>,
    /** Every realised amount with its date: closed trades (net of charges) and adjustments. */
    val realisedEvents: List<RealisedEvent> = emptyList(),
    /** The ledger these totals came from, so other views (realised list) reuse it instead of replaying again. */
    val ledger: Ledger? = null,
) {
    /**
     * Gross open P&L of the positions that do have a price. Only for display next to the count of
     * unpriced positions when [openPnl] is null; never used in totals, lifetime figures or Ask.
     */
    val pricedOpenPnl: Paise get() = valuations.mapNotNull { it.unrealisedGross }.fold(Paise.ZERO) { a, b -> a + b }
    val pricedCount: Int get() = valuations.count { it.price != null }

    companion object {
        fun compute(
            transactions: List<Transaction>,
            adjustments: List<RealisedAdjustment>,
            method: CostMethod,
            prices: Map<String, Paise>,
            previousCloses: Map<String, Paise> = emptyMap(),
            today: LocalDate? = null,
        ): PortfolioSummary {
            val engine = AccountingEngine(method)
            val ledger = engine.process(transactions, adjustments)
            val vals = ledger.openPositions.map { PositionValuation(it, prices[it.instrument.key]) }
            val unpriced = vals.filter { it.price == null }.map { it.position.instrument.key }
            val openPnl = if (unpriced.isEmpty()) vals.sumOfPaise { it.unrealisedGross!! } else null
            val openCharges = ledger.openPositions.sumOfPaise { it.openCharges }
            val lifetimeNet = openPnl?.let { ledger.lifetimeRealised + it - openCharges }
            val premium = ledger.openPositions.filter { it.instrument.type.isOption && it.isLong }.sumOfPaise { it.openCost }

            val todayPnl = today?.let {
                // An expired contract waiting for settlement has no new price: its last day's move must not count again each day.
                fun previous(i: Instrument) = if (i.expiry?.isBefore(today) == true) prices[i.key] else previousCloses[i.key]
                val now = totalPnl(ledger) { i -> prices[i.key] }
                // With nothing dated today the ledger before today is the same ledger: no second replay.
                val before = if (transactions.all { t -> t.date.isBefore(today) }) ledger
                    else engine.process(transactions.filter { t -> t.date.isBefore(today) })
                val prev = totalPnl(before, ::previous)
                if (now != null && prev != null) now - prev else null
            }
            val events = ledger.matches.map { RealisedEvent(it.date, it.netPnl, null) } +
                ledger.adjustments.map { RealisedEvent(it.date, it.amount, it.note) }
            return PortfolioSummary(vals, openPnl, openCharges, todayPnl, ledger.lifetimeRealised, lifetimeNet, premium, unpriced,
                ledger.issues, events, ledger)
        }

        /** Trade realised P&L (net) + unrealised net; null if a needed price is missing. */
        private fun totalPnl(ledger: Ledger, price: (Instrument) -> Paise?): Paise? {
            var total = ledger.tradeRealisedNet
            for (p in ledger.openPositions) {
                val px = price(p.instrument) ?: return null
                total += p.unrealisedNet(px)
            }
            return total
        }
    }
}
