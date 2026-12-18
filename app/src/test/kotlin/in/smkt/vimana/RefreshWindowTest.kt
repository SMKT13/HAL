package `in`.smkt.vimana

import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.upstox.RefreshWorker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

/** 0.31.1: background refresh skips NSE trading holidays as well as weekends. */
class RefreshWindowTest {
    private fun at(date: String, time: String) = ZonedDateTime.of(LocalDate.parse(date), java.time.LocalTime.parse(time), IST)
    private val holidays = mapOf(LocalDate.parse("2026-12-25") to "Christmas")

    @Test fun tradingDayInsideWindowRuns() = assertTrue(RefreshWorker.isWorkWindow(at("2026-12-24", "10:00"), holidays))

    @Test fun holidaySkipped() = assertFalse(RefreshWorker.isWorkWindow(at("2026-12-25", "10:00"), holidays))

    @Test fun weekendSkippedEvenWithoutHolidayList() = assertFalse(RefreshWorker.isWorkWindow(at("2026-12-26", "10:00"), null))

    @Test fun unknownHolidaysFallBackToWeekdays() = assertTrue(RefreshWorker.isWorkWindow(at("2026-12-25", "10:00"), null))

    @Test fun windowEdges() {
        assertTrue(RefreshWorker.isWorkWindow(at("2026-12-24", "08:15"), holidays))
        assertTrue(RefreshWorker.isWorkWindow(at("2026-12-24", "16:30"), holidays))
        assertFalse(RefreshWorker.isWorkWindow(at("2026-12-24", "08:14"), holidays))
        assertFalse(RefreshWorker.isWorkWindow(at("2026-12-24", "16:31"), holidays))
    }

    @Test fun liveFeedSkipsHolidaysAndKeepsItsHours() {
        assertTrue(RefreshWorker.isMarketWindow(at("2026-12-24", "09:00"), holidays))
        assertTrue(RefreshWorker.isMarketWindow(at("2026-12-24", "15:45"), holidays))
        assertFalse(RefreshWorker.isMarketWindow(at("2026-12-24", "15:46"), holidays))
        assertFalse(RefreshWorker.isMarketWindow(at("2026-12-25", "11:00"), holidays))
        assertFalse(RefreshWorker.isMarketWindow(at("2026-12-26", "11:00"), null))
    }

    @Test fun settingsTextStatesTheRealSchedule() {
        // Review 2026-12-18: Settings said "weekdays, 9:00 to 15:45" while the worker ran 08:15 to 16:30 on trading days.
        val t = RefreshWorker.scheduleText
        assertTrue(t, "08:15 to 16:30 IST on NSE trading days" in t)
        assertTrue(t, "09:00 to 15:45" in t)
    }
}
