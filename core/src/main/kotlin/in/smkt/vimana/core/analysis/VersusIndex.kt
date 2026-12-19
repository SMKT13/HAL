package `in`.smkt.vimana.core.analysis

import java.time.LocalDate
import kotlin.math.sqrt

/** HAL against an index over a set of shared sessions. */
data class Comparison(
    val from: LocalDate,
    val to: LocalDate,
    /** Daily changes used (shared sessions − 1). */
    val days: Int,
    val stockPct: Double,
    val indexPct: Double,
    /** Covariance of daily changes over the index's variance: HAL's typical % move for a 1% index move. Null when the index never moved. */
    val beta: Double?,
    /** Pearson correlation of daily changes, −1 to 1; null when either never moved. */
    val correlation: Double?,
    /** Index days that fell more than [VersusIndex.DOWN_DAY_PCT]. */
    val indexDownDays: Int,
    /** HAL's average change on those days; null with none. */
    val stockOnDownDaysPct: Double?,
    /** Share (0–100) of those days on which HAL also fell; null with none. */
    val stockFellOnDownDaysPct: Double?,
)

/** HAL against Nifty 50 for the whole stored period and the last year. Same method as the bhavcopy study. */
data class VersusIndex(val all: Comparison, val lastYear: Comparison?) {
    companion object {
        const val DOWN_DAY_PCT = 1.0
        const val YEAR_SESSIONS = 250

        /** Needs this many shared sessions, so a fresh install's 60 days of Nifty bars show nothing rather than a shaky beta. */
        const val MIN_SHARED = 120

        /** Joins [stock] and [index] on date (sessions both have) and compares them; null with too few shared sessions. */
        fun of(stock: List<DayBar>, index: List<DayBar>): VersusIndex? {
            val idx = index.associateBy { it.date }
            val pairs = stock.mapNotNull { s -> idx[s.date]?.let { Triple(s.date, s.close, it.close) } }
            if (pairs.size < MIN_SHARED) return null
            val all = compare(pairs)
            val year = if (pairs.size > YEAR_SESSIONS) compare(pairs.takeLast(YEAR_SESSIONS + 1)) else null
            return VersusIndex(all, year)
        }

        private fun compare(p: List<Triple<LocalDate, Double, Double>>): Comparison {
            val s = p.zipWithNext { a, b -> PriceHistory.pctChange(b.second, a.second) }
            val i = p.zipWithNext { a, b -> PriceHistory.pctChange(b.third, a.third) }
            val ms = s.average()
            val mi = i.average()
            val cov = s.indices.sumOf { (s[it] - ms) * (i[it] - mi) } / (s.size - 1)
            val varI = i.sumOf { (it - mi) * (it - mi) } / (i.size - 1)
            val varS = s.sumOf { (it - ms) * (it - ms) } / (s.size - 1)
            val down = i.indices.filter { i[it] < -DOWN_DAY_PCT }
            return Comparison(
                from = p.first().first, to = p.last().first, days = s.size,
                stockPct = PriceHistory.pctChange(p.last().second, p.first().second),
                indexPct = PriceHistory.pctChange(p.last().third, p.first().third),
                beta = if (varI > 0) cov / varI else null,
                correlation = if (varI > 0 && varS > 0) cov / sqrt(varI * varS) else null,
                indexDownDays = down.size,
                stockOnDownDaysPct = if (down.isEmpty()) null else down.map { s[it] }.average(),
                stockFellOnDownDaysPct = if (down.isEmpty()) null else down.count { s[it] < 0 } * PCT / down.size,
            )
        }

        private const val PCT = 100.0
    }
}
