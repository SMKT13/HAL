package `in`.smkt.vimana.core.market

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.*

class MarketClockTest {
    private fun at(s: String) = LocalDateTime.parse(s).atZone(ZoneId.of("Asia/Kolkata"))
    @Test fun sessions() {
        assertEquals(MarketClock.Session.CLOSED, MarketClock.session(at("2026-12-11T08:59"), null))
        assertEquals(MarketClock.Session.PRE_OPEN, MarketClock.session(at("2026-12-11T09:05"), null))
        assertEquals(MarketClock.Session.OPEN, MarketClock.session(at("2026-12-11T09:15"), null))
        assertEquals(MarketClock.Session.CLOSING, MarketClock.session(at("2026-12-11T15:30"), null))
        assertEquals(MarketClock.Session.CLOSED, MarketClock.session(at("2026-12-11T16:00"), null))
        assertEquals(MarketClock.Session.CLOSED, MarketClock.session(at("2026-12-12T11:00"), null), "Saturday")
    }

    /** Review 2026-12-24: Christmas read as an open market. */
    @Test fun anExchangeHolidayIsClosedAllDay() {
        val holidays = mapOf(java.time.LocalDate.parse("2026-12-25") to "Christmas")
        assertEquals(MarketClock.Session.CLOSED, MarketClock.session(at("2026-12-25T11:00"), holidays))
        assertEquals(MarketClock.Session.OPEN, MarketClock.session(at("2026-12-24T11:00"), holidays))
    }
}
