package `in`.smkt.vimana.core.analysis

import kotlin.math.abs

/** How far HAL's close has moved over a number of sessions, from overlapping windows of stored history. */
data class WindowMoves(
    val sessions: Int,
    /** Absolute close-to-close moves in percent, one per window, sorted ascending. */
    val sortedAbsPct: List<Double>,
) {
    val samples: Int get() = sortedAbsPct.size
    val medianPct: Double? get() = MoveRanges.percentile(sortedAbsPct, MEDIAN)
    val p90Pct: Double? get() = MoveRanges.percentile(sortedAbsPct, P90)

    /** Share (0–1) of windows whose move, either way, was at least [pct]; null with no windows. */
    fun shareAtLeast(pct: Double): Double? =
        if (sortedAbsPct.isEmpty()) null else sortedAbsPct.count { it >= pct }.toDouble() / sortedAbsPct.size

    private companion object {
        const val MEDIAN = 50.0
        const val P90 = 90.0
    }
}

/** Typical size of HAL's moves, for checking whether a recovery pace asks for more than HAL usually gives. */
data class MoveRanges(
    val lastClose: Double,
    /** Simple 14-session average of the true range, in rupees; null with fewer than 15 sessions. */
    val atr14: Double?,
    /** The worst 5% of daily changes start here (negative percent). */
    val var95Pct: Double?,
    val day: WindowMoves,
    val month: WindowMoves,
) {
    companion object {
        const val ATR_PERIOD = 14
        const val SESSIONS_PER_MONTH = 21
        private const val VAR_PERCENTILE = 5.0

        fun of(h: PriceHistory): MoveRanges = of(h.bars)

        fun of(bars: List<DayBar>): MoveRanges {
            val closes = bars.map { it.close }
            val changes = PriceHistory.dailyChanges(bars).map { it.second }
            return MoveRanges(
                lastClose = closes.last(),
                atr14 = atr(bars, ATR_PERIOD),
                var95Pct = percentile(changes.sorted(), VAR_PERCENTILE),
                day = windows(closes, 1),
                month = windows(closes, SESSIONS_PER_MONTH),
            )
        }

        /** Simple average of the last [period] true ranges (high − low, widened to the previous close). */
        fun atr(bars: List<DayBar>, period: Int): Double? {
            if (bars.size < period + 1) return null
            val tr = bars.zipWithNext { p, b -> maxOf(b.high - b.low, abs(b.high - p.close), abs(b.low - p.close)) }
            return tr.takeLast(period).average()
        }

        fun windows(closes: List<Double>, sessions: Int): WindowMoves {
            val moves = (sessions until closes.size).map { i -> abs(closes[i] / closes[i - sessions] - 1) * 100 }
            return WindowMoves(sessions, moves.sorted())
        }

        /** Linear-interpolated percentile (0–100) of ascending [sorted] values, as numpy's default; null when empty. */
        fun percentile(sorted: List<Double>, p: Double): Double? {
            if (sorted.isEmpty()) return null
            val pos = p / 100 * (sorted.size - 1)
            val lo = pos.toInt()
            val hi = minOf(lo + 1, sorted.lastIndex)
            return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo)
        }
    }
}
