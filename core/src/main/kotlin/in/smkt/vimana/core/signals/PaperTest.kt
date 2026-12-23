package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.money.Paise
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * The paper test behind "paper only until 60 ideas": one pre-market idea per trading day, so the future and the option of
 * one setup, and its post-market copy, are not counted as separate bets. The future is used when it closed, else the option.
 */
data class PaperTest(
    val days: Int,
    val net: Paise,
    /** Average net result per counted idea; null with none. */
    val average: Paise?,
    /** 95% range (Student t) for the true average; null below [MIN_FOR_RANGE] ideas. */
    val averageLow: Paise?,
    val averageHigh: Paise?,
) {
    companion object {
        const val MIN_FOR_RANGE = 10
        private const val Z = 1.96

        fun of(items: List<ScoredSignal>): PaperTest {
            val nets = items.filter { it.signal.source == SignalSource.PRE_MARKET && it.outcome is Outcome.Closed }
                .groupBy { it.signal.issuedAt.atZone(SignalScorer.IST).toLocalDate() }
                .values.map { day -> (day.minBy { it.signal.instrument.type.isOption }.outcome as Outcome.Closed).net.value }
            val n = nets.size
            if (n == 0) return PaperTest(0, Paise.ZERO, null, null, null)
            val mean = nets.average()
            val half = if (n < MIN_FOR_RANGE) null else t95(n - 1) * sqrt(nets.sumOf { (it - mean) * (it - mean) } / (n - 1) / n)
            fun paise(x: Double) = Paise(x.roundToLong())
            return PaperTest(n, Paise(nets.sum()), paise(mean), half?.let { paise(mean - it) }, half?.let { paise(mean + it) })
        }

        /** Two-sided 95% Student t value by the Cornish-Fisher expansion; within 0.01 of the tables from 9 degrees of freedom. */
        @Suppress("MagicNumber")
        internal fun t95(df: Int): Double {
            val z3 = Z * Z * Z
            return Z + (z3 + Z) / (4 * df) + (5 * z3 * Z * Z + 16 * z3 + 3 * Z) / (96.0 * df * df)
        }
    }
}
