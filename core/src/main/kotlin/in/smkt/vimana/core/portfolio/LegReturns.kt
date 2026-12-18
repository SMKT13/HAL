package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.money.Paise

/** One open leg's unrealised P&L against what it cost to open (premium paid or received, or futures notional). */
data class LegReturn(val key: String, val pnl: Paise, val cost: Paise) {
    /** P&L as a percentage of the opening cost: +9.95% for a future up 9.95%, −140.96% for a short option that more than doubled. */
    val returnPct: Double get() = pnl.value.toDouble() / cost.value * PERCENT

    private companion object { const val PERCENT = 100.0 }
}

/**
 * Open legs ranked by return, best first, for "How your legs are doing". A leg without a price (or with no opening
 * cost to measure against) is left out of the ranking and counted in [unpriced], never guessed.
 */
data class LegReturns(val ranked: List<LegReturn>, val unpriced: Int) {
    val ahead: Int get() = ranked.count { it.pnl.value > 0 }
    val behind: Int get() = ranked.count { it.pnl.value < 0 }
    val total: Paise get() = Paise(ranked.sumOf { it.pnl.value })

    /** The best leg, only if it is making money. */
    val top: LegReturn? get() = ranked.firstOrNull()?.takeIf { it.pnl.value > 0 }

    /** The worst leg, only if it is losing money. */
    val weakest: LegReturn? get() = ranked.lastOrNull()?.takeIf { it.pnl.value < 0 }

    companion object {
        /** [legs]: key, unrealised P&L (null when unpriced) and opening cost of each open leg. */
        fun of(legs: List<Triple<String, Paise?, Paise>>): LegReturns {
            val priced = legs.mapNotNull { (key, pnl, cost) -> if (pnl == null || cost.value <= 0L) null else LegReturn(key, pnl, cost) }
            return LegReturns(priced.sortedByDescending { it.returnPct }, legs.size - priced.size)
        }
    }
}
