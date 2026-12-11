package `in`.smkt.vimana.core.market

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.*

class MarketClockTest {
    private fun at(s: String) = LocalDateTime.parse(s).atZone(ZoneId.of("Asia/Kolkata"))
    @Test fun sessions() {
        assertEquals(MarketClock.Session.CLOSED, MarketClock.session(at("2026-12-11T08:59")))
        assertEquals(MarketClock.Session.PRE_OPEN, MarketClock.session(at("2026-12-11T09:05")))
        assertEquals(MarketClock.Session.OPEN, MarketClock.session(at("2026-12-11T09:15")))
        assertEquals(MarketClock.Session.CLOSING, MarketClock.session(at("2026-12-11T15:30")))
        assertEquals(MarketClock.Session.CLOSED, MarketClock.session(at("2026-12-11T16:00")))
        assertEquals(MarketClock.Session.CLOSED, MarketClock.session(at("2026-12-12T11:00")), "Saturday")
    }
}
