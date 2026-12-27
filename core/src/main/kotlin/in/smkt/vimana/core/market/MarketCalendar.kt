package `in`.smkt.vimana.core.market

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The owner's briefing windows (IST). */
enum class BriefingWindow(val label: String, val from: LocalTime, val to: LocalTime) {
    PRE_MARKET("Pre-market", LocalTime.parse("08:15"), LocalTime.parse("08:55")),
    LIVE_OPEN("Live (morning)", LocalTime.parse("09:30"), LocalTime.parse("09:45")),
    LIVE_MIDDAY("Live (afternoon)", LocalTime.parse("13:30"), LocalTime.parse("14:15")),
    POST_MARKET("Post-market", LocalTime.parse("15:40"), LocalTime.parse("16:30"));

    val isLive: Boolean get() = this == LIVE_OPEN || this == LIVE_MIDDAY
    fun contains(t: LocalTime) = !t.isBefore(from) && t.isBefore(to)
}

/** Times of day when new trades are risky. */
enum class Caution(val label: String, val from: LocalTime, val to: LocalTime) {
    WHIPSAW("Opening whipsaw: prices swing hard in the first minutes", LocalTime.parse("09:15"), LocalTime.parse("09:25")),
    CHOP("Midday chop: thin, directionless trade", LocalTime.parse("12:00"), LocalTime.parse("13:15"));

    fun contains(t: LocalTime) = !t.isBefore(from) && t.isBefore(to)
}

enum class DayStatus(val label: String) {
    PRE_OPEN("Pre-open"), OPEN("Market open"), CLOSED("Market closed"), WEEKEND("Weekend"), HOLIDAY("Exchange holiday")
}

data class CalendarView(
    val status: DayStatus,
    /** Holiday name when [status] is HOLIDAY. */
    val holidayName: String?,
    val window: BriefingWindow?,
    val caution: Caution?,
    /** Start of the next briefing window on a trading day, after now. */
    val nextWindow: BriefingWindow?,
    val nextWindowAt: ZonedDateTime?,
    /** False when this year's holiday list is not loaded: weekends are still known, holidays are not. */
    val holidaysKnown: Boolean,
)

/**
 * NSE F&O trading days and the owner's briefing windows. Holidays come from the broker's holiday list;
 * without it only weekends are known and the view says so (a holiday would then look like a trading day).
 */
object MarketCalendar {
    private val OPEN = LocalTime.parse("09:15")
    private val PRE_OPEN = LocalTime.parse("09:00")
    private val CLOSE = LocalTime.parse("15:30")
    private const val SEARCH_DAYS = 20L
    private val DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    fun isTradingDay(d: LocalDate, holidays: Map<LocalDate, String>?): Boolean =
        d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY && (holidays == null || d !in holidays)

    /**
     * Whether [holidays] says anything about [d]'s year. Upstox lists the current year only, so from 1 January until the
     * new list is loaded a weekday may be a holiday the app does not know of.
     */
    fun holidaysKnown(d: LocalDate, holidays: Map<LocalDate, String>?): Boolean =
        holidays != null && holidays.keys.any { it.year == d.year }

    fun view(now: ZonedDateTime, holidays: Map<LocalDate, String>?): CalendarView {
        val d = now.toLocalDate()
        val t = now.toLocalTime()
        val trading = isTradingDay(d, holidays)
        val status = when {
            d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY -> DayStatus.WEEKEND
            !trading -> DayStatus.HOLIDAY
            !t.isBefore(PRE_OPEN) && t.isBefore(OPEN) -> DayStatus.PRE_OPEN
            !t.isBefore(OPEN) && t.isBefore(CLOSE) -> DayStatus.OPEN
            else -> DayStatus.CLOSED
        }
        val next = nextWindow(now, holidays)
        return CalendarView(
            status = status,
            holidayName = holidays?.get(d)?.takeIf { status == DayStatus.HOLIDAY },
            window = if (trading) BriefingWindow.entries.firstOrNull { it.contains(t) } else null,
            caution = if (trading) Caution.entries.firstOrNull { it.contains(t) } else null,
            nextWindow = next?.first,
            nextWindowAt = next?.second,
            holidaysKnown = holidaysKnown(d, holidays),
        )
    }

    /** The next window that starts after [now] on a trading day. */
    fun nextWindow(now: ZonedDateTime, holidays: Map<LocalDate, String>?): Pair<BriefingWindow, ZonedDateTime>? {
        for (k in 0..SEARCH_DAYS) {
            val d = now.toLocalDate().plusDays(k)
            if (!isTradingDay(d, holidays)) continue
            BriefingWindow.entries.forEach { w ->
                val start = d.atTime(w.from).atZone(now.zone)
                if (start.isAfter(now)) return w to start
            }
        }
        return null
    }

    /** The trading day before [d]. */
    fun previousTradingDay(d: LocalDate, holidays: Map<LocalDate, String>?): LocalDate {
        var x = d.minusDays(1)
        while (!isTradingDay(x, holidays)) x = x.minusDays(1)
        return x
    }

    /**
     * True when daily prices ending [lastBar] miss a session finished before [today]. Without that year's holiday list one
     * missing weekday is allowed, because it may have been a holiday.
     */
    fun dailyIsStale(lastBar: LocalDate, today: LocalDate, holidays: Map<LocalDate, String>?): Boolean {
        val last = previousTradingDay(today, holidays)
        return lastBar.isBefore(if (holidaysKnown(last, holidays)) last else previousTradingDay(last, holidays))
    }

    /**
     * The trading day a price stamped [asOf] belongs to. A price fetched on a closed day, or before the 09:15 open, is
     * still the last session's.
     */
    fun sessionOf(asOf: ZonedDateTime, holidays: Map<LocalDate, String>?): LocalDate {
        val d = asOf.toLocalDate()
        return if (isTradingDay(d, holidays) && !asOf.toLocalTime().isBefore(OPEN)) d else previousTradingDay(d, holidays)
    }

    /** "today", or "on 24 Dec" for an earlier [day], so the last session's move is never called today's. */
    fun dayWord(day: LocalDate, today: LocalDate): String = if (day == today) "today" else "on " + DAY_MONTH.format(day)

    /** The trading day after [d]. */
    fun nextTradingDay(d: LocalDate, holidays: Map<LocalDate, String>?): LocalDate {
        var x = d.plusDays(1)
        while (!isTradingDay(x, holidays)) x = x.plusDays(1)
        return x
    }
}
