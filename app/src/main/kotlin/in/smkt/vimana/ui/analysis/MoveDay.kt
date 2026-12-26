package `in`.smkt.vimana.ui.analysis

import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.data.IST
import java.time.Instant
import java.time.LocalDate

/** "Today · " only when the price is from today's session; for an earlier one the date beside it says so (1.15.2 always said Today). */
internal fun moveDay(asOfMillis: Long, today: LocalDate, holidays: Map<LocalDate, String>?): String =
    if (MarketCalendar.sessionOf(Instant.ofEpochMilli(asOfMillis).atZone(IST), holidays) == today) "Today · " else ""
