package `in`.smkt.vimana.core.analysis

import `in`.smkt.vimana.core.market.Candle
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PriceRangesTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 18)

    private fun bar(day: LocalDate, time: LocalTime, o: Double, h: Double, l: Double, c: Double) =
        Candle(day.atTime(time).atZone(ist).toInstant(), o, h, l, c, 100)

    private fun daily(from: LocalDate, to: LocalDate, high: (LocalDate) -> Double = { 5_000.0 }, low: (LocalDate) -> Double = { 4_900.0 }) =
        generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }
            .filter { it.dayOfWeek.value <= 5 }
            .map { d -> bar(d, LocalTime.MIDNIGHT, low(d), high(d), low(d), low(d)) }.toList()

    private val intraday = listOf(
        bar(today.minusDays(1), LocalTime.of(15, 25), 5_000.0, 5_010.0, 4_990.0, 5_005.0), // yesterday: ignored
        bar(today, LocalTime.of(9, 15), 5_020.0, 5_060.0, 5_000.0, 5_050.0),
        bar(today, LocalTime.of(9, 20), 5_050.0, 5_080.0, 5_040.0, 5_070.0),
    )

    @Test fun dayRangeUsesOnlyTodaysBarsAndTheLivePrice() {
        val at = today.atTime(9, 22).atZone(ist).toInstant()
        val r = PriceRanges.of(intraday, emptyList(), 5_100.0, at, today, ist)
        assertEquals(5_020.0, r.open)
        val day = assertNotNull(r.day)
        assertEquals(5_000.0, day.low)
        assertEquals(5_100.0, day.high) // live price above the bars widens the high
        assertEquals(1.0, day.fraction)
    }

    @Test fun yesterdaysQuoteDoesNotWidenToday() {
        val at = today.minusDays(1).atTime(15, 29).atZone(ist).toInstant()
        val r = PriceRanges.of(intraday, emptyList(), 6_000.0, at, today, ist)
        val day = assertNotNull(r.day)
        assertEquals(5_080.0, day.high)
        assertEquals(5_070.0, day.at) // last bar's close, not the old quote
        assertEquals(0.875, day.fraction!!, 1e-9)
    }

    @Test fun noBarsTodayMeansNoDayRangeAndNoOpen() {
        val r = PriceRanges.of(intraday.take(1), emptyList(), null, null, today, ist)
        assertNull(r.day)
        assertNull(r.open)
    }

    @Test fun openNeedsTheFirstBarOfTheSession() {
        val late = intraday.drop(2) // first stored bar is 09:20: the open is unknown
        assertNull(PriceRanges.of(late, emptyList(), null, null, today, ist).open)
    }

    @Test fun week52CoversTheLastYearAndToday() {
        val bars = daily(today.minusDays(400), today.minusDays(1), high = { if (it == LocalDate.of(2025, 12, 1)) 9_999.0 else if (it == LocalDate.of(2026, 3, 2)) 6_000.0 else 5_000.0 })
        val r = PriceRanges.of(intraday, bars, 5_100.0, today.atTime(10, 0).atZone(ist).toInstant(), today, ist)
        val w = assertNotNull(r.week52)
        assertEquals(6_000.0, w.high) // 1 Dec 2025 is more than 52 weeks back, so its 9,999 high is left out
        assertEquals(4_900.0, w.low)
        assertEquals(5_100.0, w.at)
        assertEquals((5_100.0 - 4_900.0) / (6_000.0 - 4_900.0), w.fraction!!, 1e-9)
    }

    @Test fun lessThanAYearOfHistoryGivesNo52WeekRange() {
        val bars = daily(today.minusDays(200), today.minusDays(1))
        assertNull(PriceRanges.of(intraday, bars, null, null, today, ist).week52)
    }

    @Test fun flatRangeHasNoPosition() {
        assertNull(RangePosition(5_000.0, 5_000.0, 5_000.0).fraction)
    }

    @Test fun previousSessionSkipsTodaysBar() {
        val bars = daily(today.minusDays(5), today)
        assertEquals(today.minusDays(1), PriceRanges.previousSession(bars, today, ist)!!.time.atZone(ist).toLocalDate())
    }
}
