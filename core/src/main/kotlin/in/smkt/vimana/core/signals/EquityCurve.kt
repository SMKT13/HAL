package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.money.Paise
import java.time.Instant

/** One closed trade on the equity curve: running net P&L after it, and the fall from the running peak. */
data class EquityPoint(val time: Instant, val net: Paise, val cumulative: Paise, val drawdown: Paise)

object EquityCurve {
    /** Closed trades in exit order. Drawdown is peak − cumulative, with the peak starting at ₹0. */
    fun of(items: List<ScoredSignal>): List<EquityPoint> {
        var cum = 0L
        var peak = 0L
        return items.mapNotNull { it.outcome as? Outcome.Closed }.sortedBy { it.exitTime }.map { c ->
            cum += c.net.value
            peak = maxOf(peak, cum)
            EquityPoint(c.exitTime, c.net, Paise(cum), Paise(peak - cum))
        }
    }

    /**
     * Average net result per closed trade: (win rate × average win) − (loss rate × average loss),
     * which equals total net ÷ closed trades. Null with no closed trades.
     */
    fun expectancy(items: List<ScoredSignal>): Paise? {
        val closed = items.mapNotNull { it.outcome as? Outcome.Closed }
        return if (closed.isEmpty()) null else Paise(closed.sumOf { it.net.value } / closed.size)
    }
}
