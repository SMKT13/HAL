package `in`.smkt.vimana.core.strategy

import `in`.smkt.vimana.core.analysis.DayBar
import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.indicators.Indicators
import java.time.LocalDate
import kotlin.math.abs

/**
 * When to exit and when to re-enter HAL, from daily closes only. The rule is the one that held up best on HAL's
 * 2019-2026 history: be long while the 20-day EMA is above the 50-day EMA, exit when it closes below, re-enter
 * when it crosses back above. A 3 × ATR(22) line under the highest close since the trend turned up is shown as an
 * early warning for leveraged positions; on HAL history a full exit there did worse than waiting for the flip, so
 * it never changes the signal. Analysis only: nothing here places or closes a trade.
 */
data class TrendSignal(
    val asOf: LocalDate,
    val close: Double,
    val trendUp: Boolean,
    /** Date and close of the last cross of the two averages; null if they have not crossed in the stored history. */
    val since: LocalDate?,
    val sinceClose: Double?,
    val emaFast: Double,
    val emaSlow: Double,
    /** Gap between the averages as % of the slow one; positive while the trend is up. */
    val gapPct: Double,
    val atr: Double?,
    /** Highest close since the trend turned up minus 3 × ATR; null while the trend is down or with no ATR. */
    val warningLine: Double?,
    val belowWarning: Boolean,
    val exposure: Exposure,
    val action: Action,
    val history: RuleHistory?,
    /** True when a finished session is missing from the daily prices, so nothing here should be acted on. */
    val stale: Boolean = false,
) {
    enum class Exposure(val label: String) {
        LONG("Long"), SHORT("Short"), FLAT("No HAL position"),
        /** There are open legs, but their direction cannot be worked out (options with no volatility figure). */
        UNKNOWN("Direction unknown"),
    }

    enum class Action(val label: String) {
        HOLD("Hold"),
        EXIT("Exit"),
        RE_ENTER("Re-entry allowed"),
        WAIT("Wait"),
        CHECK("Check your book"),
    }

    /** The same rule replayed on the stored bars, long only, after charges, against simply holding. */
    data class RuleHistory(
        val from: LocalDate,
        val to: LocalDate,
        val trades: Int,
        val wins: Int,
        val rulePct: Double,
        val holdPct: Double,
        val ruleWorstPct: Double,
        val holdWorstPct: Double,
    )

    companion object {
        const val FAST = 20
        const val SLOW = 50
        const val ATR_PERIOD = 22
        const val ATR_MULT = 3.0
        /** Per side: delivery STT, exchange and broker charges and slippage, as in the backtest. */
        const val COST_PER_SIDE = 0.0012
        /** Net delta (HAL units) within ±this counts as no position. */
        const val FLAT_DELTA = 0.5
        private const val PCT = 100.0

        /** Exposure from the book's net HAL delta; null delta (an option without IV) gives null. */
        fun exposureOf(netDelta: Double?): Exposure? = when {
            netDelta == null -> null
            netDelta > FLAT_DELTA -> Exposure.LONG
            netDelta < -FLAT_DELTA -> Exposure.SHORT
            else -> Exposure.FLAT
        }

        private fun actionFor(exposure: Exposure, up: Boolean): Action = when (exposure) {
            Exposure.LONG -> if (up) Action.HOLD else Action.EXIT
            Exposure.SHORT -> if (up) Action.EXIT else Action.HOLD
            Exposure.FLAT -> if (up) Action.RE_ENTER else Action.WAIT
            Exposure.UNKNOWN -> Action.CHECK
        }

        /** Null with too few bars for the slow average plus one cross check. */
        fun of(bars: List<DayBar>, exposure: Exposure, stale: Boolean = false): TrendSignal? {
            if (bars.size < SLOW + 1) return null
            val closes = bars.map { it.close }
            val fast = Indicators.ema(closes, FAST)
            val slow = Indicators.ema(closes, SLOW)
            val last = bars.lastIndex
            val up = fast[last]!! > slow[last]!!
            val crossAt = (last downTo SLOW).firstOrNull { i -> (fast[i]!! > slow[i]!!) != (fast[i - 1]!! > slow[i - 1]!!) }
            val atr = MoveRanges.atr(bars, ATR_PERIOD)
            val trendStart = crossAt ?: (SLOW - 1)
            val line = if (up && atr != null) closes.subList(trendStart, last + 1).max() - ATR_MULT * atr else null
            return TrendSignal(
                asOf = bars[last].date, close = closes[last], trendUp = up,
                since = crossAt?.let { bars[it].date }, sinceClose = crossAt?.let { closes[it] },
                emaFast = fast[last]!!, emaSlow = slow[last]!!, gapPct = (fast[last]!! / slow[last]!! - 1) * PCT,
                atr = atr, warningLine = line, belowWarning = line != null && closes[last] < line,
                exposure = exposure, action = actionFor(exposure, up), history = replay(bars, fast, slow), stale = stale,
            )
        }

        /** Long while fast > slow, from the first bar both exist; entries and exits at that day's close. */
        internal fun replay(bars: List<DayBar>, fast: List<Double?>, slow: List<Double?>): RuleHistory? {
            val start = SLOW - 1
            if (bars.size - start < 2) return null
            val c = bars.map { it.close }
            var equity = 1.0; var peak = 1.0; var worst = 0.0
            var entry: Double? = null
            var trades = 0; var wins = 0
            val keep = (1 - COST_PER_SIDE) * (1 - COST_PER_SIDE)
            for (i in start..bars.lastIndex) {
                val up = fast[i]!! > slow[i]!!
                if (entry == null && up && i < bars.lastIndex) entry = c[i]
                else if (entry != null && (!up || i == bars.lastIndex)) {
                    val r = c[i] / entry * keep
                    equity *= r; trades++; if (r > 1) wins++
                    entry = null
                }
                val mark = equity * (entry?.let { c[i] / it * keep } ?: 1.0)
                peak = maxOf(peak, mark); worst = minOf(worst, mark / peak - 1)
            }
            val held = c.subList(start, c.size)
            return RuleHistory(bars[start].date, bars.last().date, trades, wins, (equity - 1) * PCT,
                (held.last() / held.first() - 1) * PCT, worst * PCT, worstFall(held) * PCT)
        }

        private fun worstFall(xs: List<Double>): Double {
            var peak = xs.first(); var worst = 0.0
            xs.forEach { peak = maxOf(peak, it); worst = minOf(worst, it / peak - 1) }
            return worst
        }

        /** Rupees the book moves if HAL goes from [from] to [to], from net delta. Approximate for options. */
        fun bookMove(netDelta: Double, from: Double, to: Double): Double = netDelta * (to - from)

        fun pctAway(from: Double, to: Double): Double = abs(to / from - 1) * PCT
    }
}

/**
 * How much HAL to hold so that a fall of 3 × ATR costs about [riskPct]% of [capital]. That distance is fixed: sizing on the
 * gap to the warning line made the size explode as the close neared the line (review of 23 Dec 2026: 45 lots per ₹10 lakh).
 * Only while the trend is up and HAL is above the line (there is no long entry otherwise). Shares and lots are rounded
 * down, and the position is never worth more than the capital. The rule itself exits at the average cross, which can be
 * further away than [distance], so the loss can be larger: see [WORST_MULTIPLE].
 */
data class RiskSize(
    val capital: Double,
    val riskPct: Double,
    val budget: Double,
    val distance: Double,
    val shares: Long,
    /** True when the capital limit, not the risk, set [shares]. */
    val capped: Boolean,
    val lotSize: Int?,
    val lots: Long?,
    val perLot: Double?,
    val oneLotPct: Double?,
) {
    companion object {
        const val DEFAULT_RISK_PCT = 1.0
        /** Largest loss at the average cross as a multiple of the planned risk, HAL 2019 to Dec 2026, any entry day. */
        const val WORST_MULTIPLE = 2.6
        private const val PCT = 100.0

        fun of(s: TrendSignal, capital: Double, riskPct: Double, lotSize: Int?): RiskSize? {
            val entryOk = s.trendUp && !s.stale && s.warningLine != null && s.warningLine < s.close
            val distance = s.atr?.let { it * TrendSignal.ATR_MULT } ?: 0.0
            if (!entryOk || minOf(distance, capital, riskPct) <= 0) return null
            val budget = capital * riskPct / PCT
            val byRisk = kotlin.math.floor(budget / distance).toLong()
            val byCapital = kotlin.math.floor(capital / s.close).toLong()
            val shares = minOf(byRisk, byCapital)
            val lot = lotSize?.takeIf { it > 0 }
            val perLot = lot?.let { it * distance }
            return RiskSize(capital, riskPct, budget, distance, shares, byCapital < byRisk, lot, lot?.let { shares / it }, perLot,
                perLot?.let { it / capital * PCT })
        }
    }
}

/** One phone alert from a [TrendSignal]: [key] makes it fire once per trend change and position direction. */
data class TrendAlert(val key: String, val title: String, val body: String)

object TrendAlerts {
    /** A re-entry alert only for a fresh cross: an old one would fire the first time the app runs. */
    const val FRESH_DAYS = 5L

    /**
     * Exit when the open book is against the trend (once per cross and direction), re-entry when flat and the trend
     * turned up in the last [FRESH_DAYS] days, a warning when a long closes under the warning line (once per trend), and a
     * request to check the book on a fresh cross when its direction is unknown. Nothing fires from out-of-date prices.
     */
    @Suppress("CyclomaticComplexMethod") // one branch per alert
    fun of(s: TrendSignal, price: (Double) -> String): TrendAlert? {
        if (s.stale) return null
        val since = s.since?.toString() ?: "start"
        val fresh = s.since != null && !s.since.isBefore(s.asOf.minusDays(FRESH_DAYS))
        val avgs = "20-day average ${price(s.emaFast)}, 50-day ${price(s.emaSlow)}; close ${price(s.close)} on ${s.asOf}."
        return when {
            s.action == TrendSignal.Action.EXIT && s.exposure == TrendSignal.Exposure.LONG ->
                TrendAlert("trend:$since:EXIT_LONG", "HAL exit signal: trend turned down",
                    "Your HAL book is long and the 20-day average closed below the 50-day. $avgs Analysis only.")
            s.action == TrendSignal.Action.EXIT ->
                TrendAlert("trend:$since:EXIT_SHORT", "HAL exit signal: trend turned up against your short",
                    "Your HAL book is short and the 20-day average closed above the 50-day. $avgs Analysis only.")
            s.action == TrendSignal.Action.RE_ENTER && fresh ->
                TrendAlert("trend:$since:RE_ENTER", "HAL re-entry allowed: trend turned up",
                    "You have no HAL position and the 20-day average closed above the 50-day. $avgs Size to your risk. Analysis only.")
            s.action == TrendSignal.Action.CHECK && fresh ->
                TrendAlert("trend:$since:CHECK", "HAL trend turned ${if (s.trendUp) "up" else "down"}: check your book",
                    "You have open HAL options whose direction could not be worked out, so check them yourself. $avgs Analysis only.")
            s.exposure == TrendSignal.Exposure.LONG && s.belowWarning ->
                TrendAlert("trend:$since:WARNING", "HAL closed below the warning line",
                    "Close ${price(s.close)} is under ${price(s.warningLine!!)} (3 × ATR under the highest close since the trend turned up). " +
                        "Consider cutting futures size; the trend signal is still Hold. Analysis only.")
            else -> null
        }
    }
}
