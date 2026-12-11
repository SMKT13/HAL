package `in`.smkt.vimana.core.market

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

/** NSE cash-market session by the clock (IST). Exchange holidays are not known to it. */
object MarketClock {
    enum class Session(val label: String) {
        PRE_OPEN("Pre-open"), OPEN("Open"), CLOSING("Closing session"), CLOSED("Closed")
    }

    fun session(t: ZonedDateTime): Session {
        if (t.dayOfWeek == DayOfWeek.SATURDAY || t.dayOfWeek == DayOfWeek.SUNDAY) return Session.CLOSED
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
