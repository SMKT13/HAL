package `in`.smkt.vimana.core.analysis

import `in`.smkt.vimana.core.market.Candle
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PriceHistoryTest {
    private val ist = ZoneId.of("Asia/Kolkata")

    private fun bar(d: LocalDate, c: Double, o: Double = c, v: Long = 100) = DayBar(d, o, maxOf(o, c), minOf(o, c), c, v)

    /** Weekdays from [start], one close each. */
    private fun series(start: LocalDate, closes: List<Double>): List<DayBar> {
        val days = generateSequence(start) { it.plusDays(1) }.filter { it.dayOfWeek.value <= 5 }.take(closes.size).toList()
        return days.zip(closes) { d, c -> bar(d, c) }
    }

    private val d0 = LocalDate.of(2024, 1, 1)

    @Test fun fallEndsOnFirstCloseBackAtTheHighAndCountsSessionsFromTheBottom() {
        // high 100, down to 80 (−20%), back to 100 two sessions after the bottom
        val bars = series(d0, listOf(90.0, 100.0, 95.0, 80.0, 90.0, 100.0, 105.0))
        val f = PriceHistory.falls(bars, 15.0).single()
        assertEquals(bars[1].date, f.peakDate)
        assertEquals(bars[3].date, f.troughDate)
        assertEquals(-20.0, f.depthPct, 1e-9)
        assertEquals(bars[5].date, f.recoveredOn)
        assertEquals(2, f.sessionsToRecover)
    }

    @Test fun shallowFallsAreLeftOutAndAnOpenFallHasNoRecovery() {
        val bars = series(d0, listOf(100.0, 90.0, 101.0, 70.0, 75.0))
        val f = PriceHistory.falls(bars, 15.0).single() // the −10.9% dip is left out
        assertEquals(101.0, f.peakClose)
        assertEquals(70.0, f.troughClose)
        assertNull(f.recoveredOn)
        assertNull(f.sessionsToRecover)
    }

    @Test fun worstFallIsFromTheRunningHigh() {
        assertEquals(-50.0, PriceHistory.worstFall(listOf(100.0, 200.0, 150.0, 100.0, 300.0)), 1e-9)
        assertEquals(0.0, PriceHistory.worstFall(listOf(1.0, 2.0, 3.0)), 1e-9)
    }

    @Test fun yearReturnUsesThePreviousYearsLastClose() {
        val bars = listOf(
            bar(LocalDate.of(2023, 12, 28), 100.0), bar(LocalDate.of(2023, 12, 29), 110.0),
            bar(LocalDate.of(2024, 1, 1), 99.0), bar(LocalDate.of(2024, 12, 31), 132.0),
        )
        val y = PriceHistory.fromBars(bars, false).years
        assertEquals(listOf(2023, 2024), y.map { it.year })
        assertEquals(10.0, y[0].returnPct, 1e-9) // first year: against its first close
        assertEquals(20.0, y[1].returnPct, 1e-9) // 132 / 110
        // 2024 changes: 99/110 − 1 = −10%, 132/99 − 1 = +33.3%; one of two up
        assertEquals(50.0, y[1].upDaysPct!!, 1e-9)
        val ch = listOf(-10.0, (132.0 / 99 - 1) * 100)
        val mean = ch.average()
        val sd = sqrt(ch.sumOf { (it - mean) * (it - mean) } / 1)
        assertEquals(sd * sqrt(252.0), y[1].volatilityPct!!, 1e-9)
        assertEquals(0.0, y[1].worstFallPct, 1e-9) // within 2024 alone the close only rose
        assertEquals(-10.0, PriceHistory.fromBars(bars, false).deepestFallPct, 1e-9) // across years it fell 110 → 99
    }

    @Test fun monthReturnsChainMonthEndCloses() {
        val bars = listOf(
            bar(LocalDate.of(2024, 1, 10), 100.0), bar(LocalDate.of(2024, 1, 31), 110.0),
            bar(LocalDate.of(2024, 2, 29), 99.0), bar(LocalDate.of(2024, 3, 5), 99.0),
        )
        val m = PriceHistory.fromBars(bars, false).months
        // January starts mid-month (10 Jan), so it has no month-end before it and is left out, not shown as +10%.
        assertEquals(listOf(YearMonth.of(2024, 2), YearMonth.of(2024, 3)), m.map { it.month })
        assertEquals(-10.0, m[0].returnPct, 1e-9)
        assertEquals(0.0, m[1].returnPct, 1e-9)
    }

    @Test fun unadjustedSplitIsHalvedBeforeTheExDate() {
        val ex = LocalDate.of(2023, 9, 28)
        val bars = listOf(
            DayBar(LocalDate.of(2023, 9, 26), 4000.0, 4100.0, 3950.0, 4080.0, 1_000),
            DayBar(LocalDate.of(2023, 9, 27), 4080.0, 4120.0, 4000.0, 4100.0, 1_000),
            DayBar(ex, 2060.0, 2100.0, 2040.0, 2090.0, 2_500),
        )
        val (adj, changed) = PriceHistory.adjustForSplits(bars, PriceHistory.HAL_SPLITS)
        assertTrue(changed)
        assertEquals(2050.0, adj[1].close, 1e-9)
        assertEquals(2060.0, adj[1].high, 1e-9)
        assertEquals(2_000, adj[1].volume)
        assertEquals(bars[2], adj[2]) // on and after the ex-date: unchanged
    }

    @Test fun alreadyAdjustedOrUncoveredDataIsLeftAlone() {
        val ex = LocalDate.of(2023, 9, 28)
        val adjusted = listOf(bar(LocalDate.of(2023, 9, 27), 2050.0), bar(ex, 2090.0, o = 2060.0))
        assertEquals(adjusted to false, PriceHistory.adjustForSplits(adjusted, PriceHistory.HAL_SPLITS))
        val after = listOf(bar(LocalDate.of(2024, 1, 2), 2800.0), bar(LocalDate.of(2024, 1, 3), 2850.0))
        assertEquals(after to false, PriceHistory.adjustForSplits(after, PriceHistory.HAL_SPLITS))
    }

    @Test fun ofNeedsAboutAYearAndDedupesDatesKeepingTheLaterCandle() {
        fun candle(d: LocalDate, c: Double) = Candle(d.atStartOfDay(ist).toInstant(), c, c, c, c, 10)
        val days = generateSequence(d0) { it.plusDays(1) }.filter { it.dayOfWeek.value <= 5 }
        assertNull(PriceHistory.of(days.take(PriceHistory.MIN_SESSIONS - 1).map { candle(it, 100.0) }.toList(), ist))
        val list = days.take(PriceHistory.MIN_SESSIONS).map { candle(it, 100.0) }.toList()
        val h = assertNotNull(PriceHistory.of(list.reversed() + candle(list.last().time.atZone(ist).toLocalDate(), 90.0), ist))
        assertEquals(PriceHistory.MIN_SESSIONS, h.bars.size)
        assertEquals(90.0, h.bars.last().close)
        assertEquals(-10.0, h.fromHighPct, 1e-9)
        assertFalse(h.splitAdjusted)
    }

    @Test fun closingHighIsTheFirstDayAtTheHighestClose() {
        val bars = series(d0, listOf(100.0, 120.0, 110.0, 120.0, 115.0))
        val h = PriceHistory.fromBars(bars, false)
        assertEquals(bars[1].date, h.closingHighDate)
        assertEquals(120.0, h.closingHigh)
    }

    /** 1.12.1: the trend signal needs 51 closes, not the year that [PriceHistory.of] asks for, but the same split adjustment. */
    @Test fun adjustedBarsHaveNoMinimumAndAdjustTheSplit() {
        val ex = LocalDate.of(2023, 9, 28)
        fun candle(d: LocalDate, c: Double) = `in`.smkt.vimana.core.market.Candle(d.atStartOfDay(ist).toInstant(), c, c, c, c, 10)
        val days = generateSequence(ex.minusDays(40)) { it.plusDays(1) }.take(60).toList()
        // Unadjusted: about 4,000 before the ex-date, about 2,000 from it.
        val raw = days.map { candle(it, if (it.isBefore(ex)) 4000.0 else 2000.0) }
        assertNull(PriceHistory.of(raw, ist), "a year is still needed for the history card")
        val bars = `in`.smkt.vimana.core.analysis.splitAdjustedBars(raw, ist)
        assertEquals(60, bars.size)
        assertEquals(2000.0, bars.first().close, 1e-9)
        assertNotNull(`in`.smkt.vimana.core.strategy.TrendSignal.of(bars, `in`.smkt.vimana.core.strategy.TrendSignal.Exposure.FLAT))
    }
}
