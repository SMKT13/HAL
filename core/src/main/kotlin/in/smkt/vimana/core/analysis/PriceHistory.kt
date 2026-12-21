package `in`.smkt.vimana.core.analysis

import `in`.smkt.vimana.core.market.Candle
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.sqrt

/** One trading session of daily prices, dated in the exchange's time zone. */
data class DayBar(val date: LocalDate, val open: Double, val high: Double, val low: Double, val close: Double, val volume: Long)

/** A face-value split: prices before [exDate] are divided by [ratio] (2.0 for ₹10 → ₹5) and volumes multiplied by it. */
data class Split(val exDate: LocalDate, val ratio: Double)

/** A fall of more than the threshold from a closing high, and when the close got back to that high. */
data class Fall(
    val peakDate: LocalDate,
    val peakClose: Double,
    val troughDate: LocalDate,
    val troughClose: Double,
    /** Negative percentage, e.g. −45.1. */
    val depthPct: Double,
    /** First close at or above the peak; null while it has not recovered. */
    val recoveredOn: LocalDate?,
    /** Sessions after the trough up to and including [recoveredOn]; null while it has not recovered. */
    val sessionsToRecover: Int?,
)

/** One calendar year (or the part of it in the data). */
data class YearStats(
    val year: Int,
    val from: LocalDate,
    val to: LocalDate,
    /** Close-to-close: last close of the year against the previous year's last close (the first close for the first year). */
    val returnPct: Double,
    val high: Double,
    val low: Double,
    /** Deepest fall from a closing high reached within the year, negative or zero. */
    val worstFallPct: Double,
    /** Annualised (√252) sample deviation of daily close-to-close changes; null with fewer than two changes. */
    val volatilityPct: Double?,
    /** Share of sessions that closed above the previous close, 0–100; null with no changes. */
    val upDaysPct: Double?,
)

/** Close-to-close return of one month: its last close against the previous month's (the first close for the first month). */
data class MonthReturn(val month: YearMonth, val returnPct: Double)

/**
 * HAL's longer price history from the stored daily bars: falls from closing highs, years and months.
 * Same definitions as the "HAL bhavcopy study 2021–2026" (closing prices, split-adjusted, dividends not included),
 * so the two can be compared. Everything is arithmetic on stored prices; nothing is forecast.
 */
data class PriceHistory(
    val bars: List<DayBar>,
    val closingHigh: Double,
    val closingHighDate: LocalDate,
    /** Last close against the highest close so far, negative or zero. */
    val fromHighPct: Double,
    /** Falls deeper than [FALL_THRESHOLD_PCT], oldest first; the last may still be open. */
    val falls: List<Fall>,
    /** Deepest fall from a closing high in the whole period (may be shallower than the threshold). */
    val deepestFallPct: Double,
    val years: List<YearStats>,
    val months: List<MonthReturn>,
    /** True when a split was found unadjusted in the data and adjusted here. */
    val splitAdjusted: Boolean,
) {
    val from: LocalDate get() = bars.first().date
    val to: LocalDate get() = bars.last().date

    companion object {
        const val FALL_THRESHOLD_PCT = 15.0
        private const val TRADING_DAYS = 252.0

        /** Needs at least this many sessions, so a fresh install with a few weeks of bars shows nothing rather than a misleading table. */
        const val MIN_SESSIONS = 250

        /** HAL's face-value split from ₹10 to ₹5, ex-date 28 Sep 2023 (NSE corporate action). */
        val HAL_SPLITS = listOf(Split(LocalDate.of(2023, 9, 28), 2.0))

        /**
         * @param daily daily candles in any order; a candle's date is its time in [zone]. A later duplicate of a date wins.
         * @return null with fewer than [MIN_SESSIONS] sessions.
         */
        fun of(daily: List<Candle>, zone: ZoneId, splits: List<Split> = HAL_SPLITS): PriceHistory? {
            val raw = dayBars(daily, zone)
            if (raw.size < MIN_SESSIONS) return null
            val (bars, adjusted) = adjustForSplits(raw, splits)
            return fromBars(bars, adjusted)
        }

        /** Candles as one bar per date in [zone], oldest first; a later duplicate of a date wins. */
        fun dayBars(daily: List<Candle>, zone: ZoneId): List<DayBar> =
            daily.map { DayBar(it.time.atZone(zone).toLocalDate(), it.open, it.high, it.low, it.close, it.volume) }
                .associateBy { it.date }.values.sortedBy { it.date }

        /**
         * Adjusts for each split only when the data shows it unadjusted: the last close before the ex-date divided by the
         * first open on or after it is close to the ratio (within a third either way). Data a source has already adjusted,
         * or data that doesn't span the ex-date, is left alone.
         */
        fun adjustForSplits(bars: List<DayBar>, splits: List<Split>): Pair<List<DayBar>, Boolean> {
            var out = bars
            var any = false
            for (s in splits.filter { unadjusted(out, it) }) {
                out = out.map {
                    if (it.date.isBefore(s.exDate)) {
                        it.copy(open = it.open / s.ratio, high = it.high / s.ratio, low = it.low / s.ratio, close = it.close / s.ratio,
                            volume = Math.round(it.volume * s.ratio))
                    } else {
                        it
                    }
                }
                any = true
            }
            return out to any
        }

        private fun unadjusted(bars: List<DayBar>, s: Split): Boolean {
            val before = bars.lastOrNull { it.date.isBefore(s.exDate) }
            val after = bars.firstOrNull { !it.date.isBefore(s.exDate) }
            if (before == null || after == null || after.open <= 0.0) return false
            val jump = before.close / after.open
            return jump >= s.ratio * SPLIT_LOW && jump <= s.ratio * SPLIT_HIGH
        }

        private const val PCT = 100.0

        /** Change from [from] to [to] in percent. */
        fun pctChange(to: Double, from: Double): Double = (to / from - 1) * PCT

        private const val SPLIT_LOW = 0.75
        private const val SPLIT_HIGH = 1.33

        internal fun fromBars(bars: List<DayBar>, splitAdjusted: Boolean): PriceHistory {
            val closes = bars.map { it.close }
            var hiIdx = 0
            closes.forEachIndexed { i, c -> if (c > closes[hiIdx]) hiIdx = i }
            return PriceHistory(
                bars = bars,
                closingHigh = closes[hiIdx],
                closingHighDate = bars[hiIdx].date,
                fromHighPct = pctChange(closes.last(), closes.max()),
                falls = falls(bars, FALL_THRESHOLD_PCT),
                deepestFallPct = worstFall(closes),
                years = years(bars),
                months = months(bars),
                splitAdjusted = splitAdjusted,
            )
        }

        /**
         * Episodes below a running closing high that went deeper than [thresholdPct]. An episode starts on the first close
         * below the high and ends on the first close at or above it.
         */
        fun falls(bars: List<DayBar>, thresholdPct: Double): List<Fall> {
            val out = mutableListOf<Fall>()
            var peak = bars.first()
            var trough: DayBar? = null
            var troughIdx = 0
            bars.forEachIndexed { i, b ->
                if (b.close >= peak.close) {
                    trough?.let { t ->
                        val depth = pctChange(t.close, peak.close)
                        if (depth < -thresholdPct) out += Fall(peak.date, peak.close, t.date, t.close, depth, b.date, i - troughIdx)
                    }
                    peak = b
                    trough = null
                } else if (trough == null || b.close < trough!!.close) {
                    trough = b
                    troughIdx = i
                }
            }
            trough?.let { t ->
                val depth = pctChange(t.close, peak.close)
                if (depth < -thresholdPct) out += Fall(peak.date, peak.close, t.date, t.close, depth, null, null)
            }
            return out
        }

        /** Deepest fall of [closes] from their running high, as a negative percentage (0 when it never fell). */
        fun worstFall(closes: List<Double>): Double {
            var peak = closes.first()
            var worst = 0.0
            for (c in closes) {
                peak = maxOf(peak, c)
                worst = minOf(worst, pctChange(c, peak))
            }
            return worst
        }

        /** Daily close-to-close changes in percent, paired with the date of the later close. */
        fun dailyChanges(bars: List<DayBar>): List<Pair<LocalDate, Double>> =
            bars.zipWithNext { a, b -> b.date to pctChange(b.close, a.close) }

        private fun years(bars: List<DayBar>): List<YearStats> {
            val changes = dailyChanges(bars)
            return bars.groupBy { it.date.year }.toSortedMap().map { (y, list) ->
                val base = bars.lastOrNull { it.date.year < y }?.close ?: list.first().close
                val ch = changes.filter { it.first.year == y }.map { it.second }
                YearStats(
                    year = y, from = list.first().date, to = list.last().date,
                    returnPct = pctChange(list.last().close, base),
                    high = list.maxOf { it.high }, low = list.minOf { it.low },
                    worstFallPct = worstFall(list.map { it.close }),
                    volatilityPct = sampleStdDev(ch)?.let { it * sqrt(TRADING_DAYS) },
                    upDaysPct = if (ch.isEmpty()) null else ch.count { it > 0 } * PCT / ch.size,
                )
            }
        }

        /**
         * Month-end close against the previous month-end close. The first stored month has no month-end before it, so it
         * is left out rather than shown as a part month measured from whatever day the data starts.
         */
        private fun months(bars: List<DayBar>): List<MonthReturn> {
            val ends = bars.groupBy { YearMonth.from(it.date) }.toSortedMap().map { (m, list) -> m to list.last().close }
            return ends.zipWithNext { (_, prev), (m, close) -> MonthReturn(m, pctChange(close, prev)) }
        }
    }
}

/** Sample (n − 1) standard deviation; null with fewer than two values. */
internal fun sampleStdDev(xs: List<Double>): Double? {
    if (xs.size < 2) return null
    val mean = xs.average()
    return sqrt(xs.sumOf { (it - mean) * (it - mean) } / (xs.size - 1))
}

/**
 * One split-adjusted bar per date, with no minimum length: for rules that need far less than [PriceHistory.MIN_SESSIONS],
 * such as the 20/50-day trend signal (51 bars). [PriceHistory.of] uses the same adjustment.
 */
fun splitAdjustedBars(daily: List<Candle>, zone: ZoneId, splits: List<Split> = PriceHistory.HAL_SPLITS): List<DayBar> =
    PriceHistory.adjustForSplits(PriceHistory.dayBars(daily, zone), splits).first
