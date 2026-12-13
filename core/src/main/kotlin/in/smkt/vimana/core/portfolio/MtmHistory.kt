package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate

/** One day's snapshot: the day's P&L (realised + change in open) and lifetime net at the last refresh that day. */
data class DailyMtm(val day: LocalDate, val dayPnl: Paise, val lifetimeNet: Paise?)

object MtmHistory {
    private const val WINDOW_DAYS = 30L

    /** Snapshots from the last 30 calendar days (today included), oldest first. Days without a snapshot are left out, never invented. */
    fun last30(rows: List<DailyMtm>, today: LocalDate): List<DailyMtm> {
        val from = today.minusDays(WINDOW_DAYS - 1)
        return rows.filter { !it.day.isBefore(from) && !it.day.isAfter(today) }.sortedBy { it.day }
    }

    /** Sum, best and worst of the days shown. */
    fun stats(rows: List<DailyMtm>): Triple<Paise, Paise?, Paise?> =
        Triple(Paise(rows.sumOf { it.dayPnl.value }), rows.maxByOrNull { it.dayPnl.value }?.dayPnl, rows.minByOrNull { it.dayPnl.value }?.dayPnl)
}
