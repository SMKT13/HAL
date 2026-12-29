package `in`.smkt.vimana.core.market

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class MarketCalendarTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private fun at(d: LocalDate, h: Int, m: Int) = d.atTime(LocalTime.of(h, m)).atZone(ist)
    private val thu = LocalDate.of(2026, 12, 10)
    private val holidays = mapOf(LocalDate.of(2026, 12, 25) to "Christmas")

    @Test fun windowsAndCautions() {
        assertEquals(BriefingWindow.PRE_MARKET, MarketCalendar.view(at(thu, 8, 20), holidays).window)
        assertEquals(Caution.WHIPSAW, MarketCalendar.view(at(thu, 9, 20), holidays).caution)
        assertEquals(BriefingWindow.LIVE_OPEN, MarketCalendar.view(at(thu, 9, 30), holidays).window)
        assertNull(MarketCalendar.view(at(thu, 9, 45), holidays).window) // windows end exclusive
        assertEquals(Caution.CHOP, MarketCalendar.view(at(thu, 12, 30), holidays).caution)
        assertEquals(BriefingWindow.LIVE_MIDDAY, MarketCalendar.view(at(thu, 14, 0), holidays).window)
        assertEquals(BriefingWindow.POST_MARKET, MarketCalendar.view(at(thu, 16, 0), holidays).window)
    }

    @Test fun statusByTime() {
        assertEquals(DayStatus.CLOSED, MarketCalendar.view(at(thu, 8, 59), holidays).status)
        assertEquals(DayStatus.PRE_OPEN, MarketCalendar.view(at(thu, 9, 5), holidays).status)
        // HAL futures and options trade until 15:45 since 7 December 2026 (15:30 before August 2026).
        assertEquals(DayStatus.OPEN, MarketCalendar.view(at(thu, 15, 44), holidays).status)
        assertEquals(DayStatus.CLOSED, MarketCalendar.view(at(thu, 15, 45), holidays).status)
    }

    /** Review 2026-12-29: the briefing was written at 15:40, with futures still trading and the share's close not yet set. */
    @Test fun thePostMarketWindowStartsOnceTheClosingPriceIsKnown() {
        assertNull(MarketCalendar.view(at(thu, 15, 49), holidays).window)
        assertEquals(BriefingWindow.POST_MARKET, MarketCalendar.view(at(thu, 15, 50), holidays).window)
    }

    @Test fun holidayHasNoWindowsAndNextWindowSkipsIt() {
        val xmas = LocalDate.of(2026, 12, 25) // Friday
        val v = MarketCalendar.view(at(xmas, 9, 35), holidays)
        assertEquals(DayStatus.HOLIDAY, v.status); assertEquals("Christmas", v.holidayName); assertNull(v.window)
        // Thursday evening: Friday is a holiday, Sat/Sun weekend, so next is Monday's pre-market.
        val n = MarketCalendar.view(at(LocalDate.of(2026, 12, 24), 17, 0), holidays)
        assertEquals(BriefingWindow.PRE_MARKET, n.nextWindow); assertEquals(at(LocalDate.of(2026, 12, 28), 8, 15), n.nextWindowAt)
    }

    @Test fun withoutHolidayListOnlyWeekendsAreKnown() {
        val v = MarketCalendar.view(at(LocalDate.of(2026, 12, 25), 10, 0), null)
        assertEquals(DayStatus.OPEN, v.status); assertFalse(v.holidaysKnown)
        assertEquals(DayStatus.WEEKEND, MarketCalendar.view(at(LocalDate.of(2026, 12, 12), 10, 0), null).status)
    }

    /** Review 2026-12-26: Upstox lists one year at a time, so last year's list says nothing about this year. */
    @Test fun lastYearsHolidayListIsNotTakenAsKnowingThisYears() {
        val republicDay = LocalDate.of(2027, 1, 26)
        assertFalse(MarketCalendar.holidaysKnown(republicDay, holidays))
        assertFalse(MarketCalendar.holidaysKnown(republicDay, null))
        assertEquals(true, MarketCalendar.holidaysKnown(republicDay, mapOf(republicDay to "Republic Day")))
        assertFalse(MarketCalendar.view(at(republicDay, 10, 0), holidays).holidaysKnown)
        // Monday's close is still current on Wednesday: Tuesday may have been a holiday. Two missing days are not excused.
        val monday = LocalDate.of(2027, 1, 25)
        assertFalse(MarketCalendar.dailyIsStale(monday, LocalDate.of(2027, 1, 27), holidays))
        assertEquals(true, MarketCalendar.dailyIsStale(monday, LocalDate.of(2027, 1, 28), holidays))
    }

    @Test fun nextWindowLaterToday() {
        val n = MarketCalendar.view(at(thu, 10, 0), holidays)
        assertEquals(BriefingWindow.LIVE_MIDDAY, n.nextWindow); assertEquals(at(thu, 13, 30), n.nextWindowAt)
        assertEquals(LocalDate.of(2026, 12, 28), MarketCalendar.nextTradingDay(LocalDate.of(2026, 12, 24), holidays))
    }

    @Test fun dailyPricesAreStaleOnceAFinishedSessionIsMissing() {
        val fri = LocalDate.of(2026, 12, 11)
        val mon = LocalDate.of(2026, 12, 14)
        assertFalse(MarketCalendar.dailyIsStale(fri, mon, holidays), "Friday is the last finished session on Monday")
        assertFalse(MarketCalendar.dailyIsStale(fri, LocalDate.of(2026, 12, 13), holidays))
        assertFalse(MarketCalendar.dailyIsStale(mon, mon, holidays))
        assertEquals(true, MarketCalendar.dailyIsStale(thu, mon, holidays))
        // 25 December is a holiday, so Thursday's close is still current on Monday 28.
        val eve = LocalDate.of(2026, 12, 24)
        assertFalse(MarketCalendar.dailyIsStale(eve, LocalDate.of(2026, 12, 28), holidays))
        // Without the holiday list one missing weekday may be a holiday; two are not excused.
        assertFalse(MarketCalendar.dailyIsStale(eve, LocalDate.of(2026, 12, 28), null))
        assertEquals(true, MarketCalendar.dailyIsStale(eve, LocalDate.of(2026, 12, 29), null))
    }

    /** Review 2026-12-24: on closed days the last session's move was called today's. */
    @Test fun aPriceBelongsToTheSessionItTradedIn() {
        val ist = java.time.ZoneId.of("Asia/Kolkata")
        val h = mapOf(LocalDate.parse("2026-12-25") to "Christmas")
        fun of(t: String) = MarketCalendar.sessionOf(java.time.LocalDateTime.parse(t).atZone(ist), h).toString()
        assertEquals("2026-12-24", of("2026-12-24T15:29"))
        assertEquals("2026-12-24", of("2026-12-25T11:00"), "holiday")
        assertEquals("2026-12-24", of("2026-12-27T11:00"), "Sunday after a holiday")
        assertEquals("2026-12-24", of("2026-12-28T09:10"), "before the open")
        assertEquals("2026-12-28", of("2026-12-28T09:15"))
        assertEquals("on 24 Dec", MarketCalendar.dayWord(LocalDate.parse("2026-12-24"), LocalDate.parse("2026-12-27")))
        assertEquals("today", MarketCalendar.dayWord(LocalDate.parse("2026-12-24"), LocalDate.parse("2026-12-24")))
    }
}
