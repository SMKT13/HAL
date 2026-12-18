package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate

/** One day's snapshot: the day's P&L (realised + change in open) and lifetime net at the last refresh that day. */
data class DailyMtm(val day: LocalDate, val dayPnl: Paise, val lifetimeNet: Paise?)

object MtmHistory {
    private const val WINDOW_DAYS = 30L

    /** NSE normal session start; prices stamped earlier are the previous session's. */
    val SESSION_OPEN: java.time.LocalTime = java.time.LocalTime.of(9, 15)

    /**
     * True when a day's P&L may be saved for [today]: every open position has a price stamped on [today] at or after
     * the 09:15 open (in [zone]). Before the open, or after a refresh that failed and left yesterday's prices, the
     * figure would be yesterday's move saved under today's date, so it is not saved. [priceTimes] holds one entry per
     * open position, null when it has no price.
     */
    fun canRecord(priceTimes: List<java.time.Instant?>, today: LocalDate, zone: java.time.ZoneId): Boolean {
        val open = today.atTime(SESSION_OPEN).atZone(zone).toInstant()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant()
        return priceTimes.all { it != null && !it.isBefore(open) && it.isBefore(end) }
    }

    /** Snapshots from the last 30 calendar days (today included), oldest first. Days without a snapshot are left out, never invented. */
    fun last30(rows: List<DailyMtm>, today: LocalDate): List<DailyMtm> {
        val from = today.minusDays(WINDOW_DAYS - 1)
        return rows.filter { !it.day.isBefore(from) && !it.day.isAfter(today) }.sortedBy { it.day }
    }

    /** Sum, best and worst of the days shown. */
    fun stats(rows: List<DailyMtm>): Triple<Paise, Paise?, Paise?> =
        Triple(Paise(rows.sumOf { it.dayPnl.value }), rows.maxByOrNull { it.dayPnl.value }?.dayPnl, rows.minByOrNull { it.dayPnl.value }?.dayPnl)

    /** Running total of the days shown, oldest first: what the recorded days added up to by each day. */
    fun running(rows: List<DailyMtm>): List<Paise> {
        var sum = 0L
        return rows.map { sum += it.dayPnl.value; Paise(sum) }
    }

    /** Days that ended up (green) and down (red); flat days count in neither. */
    fun greenRedDays(rows: List<DailyMtm>): Pair<Int, Int> = rows.count { it.dayPnl.value > 0 } to rows.count { it.dayPnl.value < 0 }

    /**
     * The time to store with an option price from the chain. The chain gives no last-trade time, only today's
     * volume. With volume today the price is from today's trading, stamped [now]. Without it the price is an
     * older last trade: it keeps the time already stored when the price has not changed, otherwise it is stamped
     * just before today's midnight (IST), so it never looks like a price from today.
     */
    fun optionPriceTime(
        volumeToday: Long?, price: Long, stored: Pair<Long, java.time.Instant>?, now: java.time.Instant, zone: java.time.ZoneId,
    ): java.time.Instant = when {
        (volumeToday ?: 0L) > 0L -> now
        stored != null && stored.first == price -> minOf(stored.second, beforeToday(now, zone))
        else -> beforeToday(now, zone)
    }

    private fun beforeToday(now: java.time.Instant, zone: java.time.ZoneId): java.time.Instant =
        now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().minusMillis(1)
}
