package `in`.smkt.vimana.core.analysis

import `in`.smkt.vimana.core.market.Candle
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Where a price sits between a low and a high. */
data class RangePosition(val low: Double, val high: Double, val at: Double) {
    /** Share of the way from low to high, 0 to 1; null when the range has no width. */
    val fraction: Double? get() = if (high > low) ((at - low) / (high - low)).coerceIn(0.0, 1.0) else null
}

/**
 * Today's session and the last 52 weeks for the Market hero. Every value is null when the stored data can't support it,
 * never estimated: no bars from today means no day range; less than a year of daily bars means no 52-week range.
 */
data class SessionRanges(
    /** Open of today's first bar, only when that bar starts at 09:15 IST (the first bar of the session). */
    val open: Double?,
    val day: RangePosition?,
    val week52: RangePosition?,
)

object PriceRanges {
    private val SESSION_OPEN: LocalTime = LocalTime.of(9, 15)

    /** Slack for holidays and weekends at the start of the 52-week window when deciding the history is long enough. */
    private const val START_SLACK_DAYS = 7L
    private const val WEEK52_DAYS = 364L

    /**
     * @param intraday spot bars (any minute interval), oldest first; only bars dated [today] in [zone] count.
     * @param daily spot daily bars, oldest first; a bar's date is its time in [zone].
     * @param last latest price and when it was quoted; it widens today's range only if quoted on [today].
     */
    fun of(intraday: List<Candle>, daily: List<Candle>, last: Double?, lastAt: Instant?, today: LocalDate, zone: ZoneId): SessionRanges {
        val todays = intraday.filter { it.time.atZone(zone).toLocalDate() == today }
        val lastToday = last?.takeIf { lastAt != null && lastAt.atZone(zone).toLocalDate() == today }
        val open = todays.firstOrNull()?.takeIf { it.time.atZone(zone).toLocalTime() == SESSION_OPEN }?.open

        val dayHigh = (todays.map { it.high } + listOfNotNull(lastToday)).maxOrNull()
        val dayLow = (todays.map { it.low } + listOfNotNull(lastToday)).minOrNull()
        val now = lastToday ?: todays.lastOrNull()?.close
        val day = if (dayHigh != null && dayLow != null && now != null) RangePosition(dayLow, dayHigh, now) else null

        val start = today.minusDays(WEEK52_DAYS)
        val fullYear = daily.firstOrNull()?.let { !it.time.atZone(zone).toLocalDate().isAfter(start.plusDays(START_SLACK_DAYS)) } == true
        val window = daily.filter { !it.time.atZone(zone).toLocalDate().isBefore(start) }
        val week52 = if (!fullYear || window.isEmpty()) {
            null
        } else {
            val hi = (window.map { it.high } + listOfNotNull(dayHigh)).max()
            val lo = (window.map { it.low } + listOfNotNull(dayLow)).min()
            RangePosition(lo, hi, now ?: window.last().close)
        }
        return SessionRanges(open, day, week52)
    }

    /** The last daily bar dated before [today]: the completed session that floor pivots are taken from. */
    fun previousSession(daily: List<Candle>, today: LocalDate, zone: ZoneId): Candle? =
        daily.lastOrNull { it.time.atZone(zone).toLocalDate().isBefore(today) }
}
