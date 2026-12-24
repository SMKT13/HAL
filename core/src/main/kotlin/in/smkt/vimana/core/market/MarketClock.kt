package `in`.smkt.vimana.core.market

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** NSE cash-market session by the clock (IST) and the broker's holiday list. */
object MarketClock {
    enum class Session(val label: String) {
        PRE_OPEN("Pre-open"), OPEN("Open"), CLOSING("Closing session"), CLOSED("Closed")
    }

    /** [holidays] null means the list is not loaded yet: only weekends are then known to be closed. */
    fun session(t: ZonedDateTime, holidays: Map<LocalDate, String>?): Session {
        if (!MarketCalendar.isTradingDay(t.toLocalDate(), holidays)) return Session.CLOSED
        val x = t.toLocalTime()
        return when {
            x < LocalTime.of(9, 0) -> Session.CLOSED
            x < LocalTime.of(9, 15) -> Session.PRE_OPEN
            x < LocalTime.of(15, 30) -> Session.OPEN
            x < LocalTime.of(16, 0) -> Session.CLOSING
            else -> Session.CLOSED
        }
    }

    /** Label for an Upstox MarketStatus value. */
    fun fromFeed(status: String): String = when (status) {
        "PRE_OPEN_START" -> "Pre-open"
        "PRE_OPEN_END", "NORMAL_OPEN" -> "Open"
        "CLOSING_START" -> "Closing session"
        "NORMAL_CLOSE", "CLOSING_END" -> "Closed"
        else -> status
    }
}
