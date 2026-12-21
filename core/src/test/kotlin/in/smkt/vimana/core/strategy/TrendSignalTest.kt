package `in`.smkt.vimana.core.strategy

import `in`.smkt.vimana.core.analysis.DayBar
import `in`.smkt.vimana.core.indicators.Indicators
import `in`.smkt.vimana.core.strategy.TrendSignal.Action
import `in`.smkt.vimana.core.strategy.TrendSignal.Exposure
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrendSignalTest {
    private val d0 = LocalDate.of(2026, 1, 1)

    /** Bars with a fixed 2-rupee range around each close, so ATR is easy to know. */
    private fun bars(closes: List<Double>) = closes.mapIndexed { i, c -> DayBar(d0.plusDays(i.toLong()), c, c + 1, c - 1, c, 1) }

    private fun rising(n: Int) = List(n) { 100.0 + it }

    @Test fun tooFewBarsGivesNothing() {
        assertNull(TrendSignal.of(bars(rising(TrendSignal.SLOW)), Exposure.LONG))
        assertNotNull(TrendSignal.of(bars(rising(TrendSignal.SLOW + 1)), Exposure.LONG))
    }

    @Test fun exposureComesFromNetDelta() {
        assertEquals(Exposure.LONG, TrendSignal.exposureOf(150.0))
        assertEquals(Exposure.SHORT, TrendSignal.exposureOf(-75.0))
        assertEquals(Exposure.FLAT, TrendSignal.exposureOf(0.2))
        assertNull(TrendSignal.exposureOf(null))
    }

    @Test fun uptrendHoldsALongAndAllowsReEntryWhenFlat() {
        val s = TrendSignal.of(bars(rising(120)), Exposure.LONG)!!
        assertTrue(s.trendUp)
        assertEquals(Action.HOLD, s.action)
        assertTrue(s.gapPct > 0)
        assertEquals(Action.RE_ENTER, TrendSignal.of(bars(rising(120)), Exposure.FLAT)!!.action)
        assertEquals(Action.EXIT, TrendSignal.of(bars(rising(120)), Exposure.SHORT)!!.action)
    }

    @Test fun warningLineIsThreeAtrUnderTheHighestCloseSinceTheTrendStarted() {
        // Every true range is 2 (high − low = 2, and each close is 1 above the last, inside the next bar's range).
        val s = TrendSignal.of(bars(rising(120)), Exposure.LONG)!!
        assertEquals(2.0, s.atr!!, 1e-9)
        assertEquals(219.0 - 3 * 2.0, s.warningLine!!, 1e-9)
        assertFalse(s.belowWarning)
    }

    @Test fun aTurnDownSaysExitALongAndWaitWhenFlat() {
        val closes = rising(100) + List(60) { 199.0 - 2 * it }
        val s = TrendSignal.of(bars(closes), Exposure.LONG)!!
        assertFalse(s.trendUp)
        assertEquals(Action.EXIT, s.action)
        assertNull(s.warningLine)
        assertEquals(Action.WAIT, TrendSignal.of(bars(closes), Exposure.FLAT)!!.action)
        assertEquals(Action.HOLD, TrendSignal.of(bars(closes), Exposure.SHORT)!!.action)
        // The cross date is the first day the 20-day EMA closed under the 50-day.
        val f = Indicators.ema(closes, TrendSignal.FAST)
        val sl = Indicators.ema(closes, TrendSignal.SLOW)
        val first = closes.indices.first { it >= TrendSignal.SLOW && f[it]!! < sl[it]!! }
        assertEquals(d0.plusDays(first.toLong()), s.since)
        assertEquals(closes[first], s.sinceClose)
    }

    @Test fun aCloseUnderTheWarningLineIsFlaggedButDoesNotChangeTheSignal() {
        // Long rise, then a sharp three-day drop that is too short to flip the averages.
        val closes = rising(150) + listOf(240.0, 235.0, 230.0)
        val s = TrendSignal.of(bars(closes), Exposure.LONG)!!
        assertTrue(s.trendUp)
        assertTrue(s.belowWarning)
        assertEquals(Action.HOLD, s.action)
    }

    @Test fun replayCountsEachRoundTripAfterChargesAndComparesWithHolding() {
        // Up, down, then up again: two long trades (the second closed at the last bar).
        val closes = rising(100) + List(80) { 199.0 - it } + List(80) { 120.0 + 2 * it }
        val h = TrendSignal.of(bars(closes), Exposure.FLAT)!!.history!!
        assertEquals(2, h.trades)
        val start = TrendSignal.SLOW - 1
        assertEquals((closes.last() / closes[start] - 1) * 100, h.holdPct, 1e-9)
        assertTrue(h.ruleWorstPct >= h.holdWorstPct, "the rule steps aside in the fall")
        assertEquals(d0.plusDays(start.toLong()), h.from)
    }

    @Test fun bookMoveUsesNetDelta() {
        assertEquals(-150.0 * 400, TrendSignal.bookMove(150.0, 5760.0, 5360.0), 1e-9)
        assertEquals(10.0, TrendSignal.pctAway(100.0, 90.0), 1e-9)
    }
}
