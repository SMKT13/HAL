package `in`.smkt.vimana.core.analysis

import java.time.LocalDate

/** What followed one kind of day in HAL's stored history. */
data class EventOutcome(
    /** Days of this kind that have [sessionsAhead] sessions after them. */
    val count: Int,
    val sessionsAhead: Int,
    /** Average close-to-close change [sessionsAhead] sessions later; null with no days. */
    val avgPct: Double?,
    /** Share (0–100) of those days that were higher [sessionsAhead] sessions later; null with no days. */
    val higherPct: Double?,
    /** Dates of the days, oldest first. */
    val dates: List<LocalDate>,
)

/**
 * Two simple event studies on HAL's daily bars, the same as the bhavcopy study: heavy-volume days (volume over
 * [SPIKE_RATIO] × its 50-day average) and closes above the prior 52-week high. Background for an idea, not a rule:
 * small samples from one stock's past.
 */
data class EventStudy(
    val asOf: LocalDate,
    val spikes: EventOutcome,
    val breakouts: EventOutcome,
    /** Last stored day's volume over its 50-day average; null with under 50 days. */
    val lastVolumeRatio: Double?,
    /** Whether the last stored close is above the prior 52-week high. Null with under a year of bars. */
    val lastIsBreakout: Boolean?,
) {
    val lastIsSpike: Boolean get() = (lastVolumeRatio ?: 0.0) > SPIKE_RATIO

    companion object {
        const val SPIKE_RATIO = 2.5
        const val VOLUME_AVG = 50
        const val SPIKE_AHEAD = 10
        const val YEAR = 252
        const val BREAKOUT_AHEAD = 20

        fun of(h: PriceHistory): EventStudy = of(h.bars)

        fun of(bars: List<DayBar>): EventStudy {
            val ratio = volumeRatios(bars)
            val prevHigh = priorHighs(bars)
            val spikeDays = bars.indices.filter { (ratio[it] ?: 0.0) > SPIKE_RATIO }
            val breakoutDays = bars.indices.filter { i -> prevHigh[i]?.let { bars[i].close > it } == true }
            return EventStudy(
                asOf = bars.last().date,
                spikes = outcome(bars, spikeDays, SPIKE_AHEAD),
                breakouts = outcome(bars, breakoutDays, BREAKOUT_AHEAD),
                lastVolumeRatio = ratio.last(),
                lastIsBreakout = prevHigh.last()?.let { bars.last().close > it },
            )
        }

        /** Volume over the average of the [VOLUME_AVG] sessions ending that day (the day included). */
        internal fun volumeRatios(bars: List<DayBar>): List<Double?> = bars.indices.map { i ->
            if (i < VOLUME_AVG - 1) {
                null
            } else {
                val avg = (i - VOLUME_AVG + 1..i).sumOf { bars[it].volume }.toDouble() / VOLUME_AVG
                if (avg > 0) bars[i].volume / avg else null
            }
        }

        /** Highest high of the [YEAR] sessions before each day (the day excluded). */
        internal fun priorHighs(bars: List<DayBar>): List<Double?> = bars.indices.map { i ->
            if (i < YEAR) null else (i - YEAR until i).maxOf { bars[it].high }
        }

        private fun outcome(bars: List<DayBar>, days: List<Int>, ahead: Int): EventOutcome {
            val usable = days.filter { it + ahead < bars.size }
            val moves = usable.map { PriceHistory.pctChange(bars[it + ahead].close, bars[it].close) }
            return EventOutcome(
                count = usable.size, sessionsAhead = ahead,
                avgPct = if (moves.isEmpty()) null else moves.average(),
                higherPct = if (moves.isEmpty()) null else moves.count { it > 0 } * PCT / moves.size,
                dates = usable.map { bars[it].date },
            )
        }

        private const val PCT = 100.0
    }
}
