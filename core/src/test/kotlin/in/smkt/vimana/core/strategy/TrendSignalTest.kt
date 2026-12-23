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

    private val px: (Double) -> String = { String.format(java.util.Locale.ROOT, "%.0f", it) }

    @Test fun alertsFireForExitsFreshReEntryAndTheWarningLineOnly() {
        val down = rising(100) + List(60) { 199.0 - 2 * it }
        val exitLong = TrendAlerts.of(TrendSignal.of(bars(down), Exposure.LONG)!!, px)!!
        assertTrue(exitLong.key.endsWith(":EXIT_LONG"))
        assertTrue(exitLong.key.contains(TrendSignal.of(bars(down), Exposure.LONG)!!.since.toString()))
        assertNull(TrendAlerts.of(TrendSignal.of(bars(down), Exposure.FLAT)!!, px), "waiting is not news")
        assertNull(TrendAlerts.of(TrendSignal.of(bars(down), Exposure.SHORT)!!, px), "a short in a downtrend holds")
        assertTrue(TrendAlerts.of(TrendSignal.of(bars(rising(120)), Exposure.SHORT)!!, px)!!.key.endsWith(":EXIT_SHORT"))
        // A steady rise has no cross at all, so a flat book gets no re-entry alert (it is not fresh).
        assertNull(TrendAlerts.of(TrendSignal.of(bars(rising(120)), Exposure.FLAT)!!, px))
        assertNull(TrendAlerts.of(TrendSignal.of(bars(rising(120)), Exposure.LONG)!!, px))
        val dip = rising(150) + listOf(240.0, 235.0, 230.0)
        assertTrue(TrendAlerts.of(TrendSignal.of(bars(dip), Exposure.LONG)!!, px)!!.key.endsWith(":WARNING"))
    }

    @Test fun reEntryAlertsOnlyWithinDaysOfTheCross() {
        // Down, then up: find the bar where the 20-day first closes back above the 50-day.
        val base = rising(100) + List(80) { 199.0 - it } + List(80) { 120.0 + 2 * it }
        val f = Indicators.ema(base, TrendSignal.FAST)
        val sl = Indicators.ema(base, TrendSignal.SLOW)
        val cross = (181 until base.size).first { f[it]!! > sl[it]!! }
        val atCross = TrendAlerts.of(TrendSignal.of(bars(base.take(cross + 1)), Exposure.FLAT)!!, px)
        assertTrue(atCross!!.key.endsWith(":RE_ENTER"))
        assertNull(TrendAlerts.of(TrendSignal.of(bars(base.take(cross + 7)), Exposure.FLAT)!!, px))
    }

    @Test fun riskSizeRoundsDownToStayInsideTheBudget() {
        // Close 219, warning line 213 (ATR 2), so 6 rupees a share to the line.
        val s = TrendSignal.of(bars(rising(120)), Exposure.FLAT)!!
        val r = RiskSize.of(s, capital = 100_000.0, riskPct = 1.0, lotSize = 150)!!
        assertEquals(1_000.0, r.budget, 1e-9)
        assertEquals(6.0, r.distance, 1e-9)
        assertEquals(166, r.shares) // 1000 / 6 = 166.7
        assertEquals(1L, r.lots)
        assertEquals(900.0, r.perLot!!, 1e-9)
        assertEquals(0.9, r.oneLotPct!!, 1e-9)
        assertEquals(0L, RiskSize.of(s, 10_000.0, 1.0, 150)!!.lots, "a lot is over budget on small capital")
        assertNull(RiskSize.of(s, 100_000.0, 1.0, null)!!.lots)
        assertNull(RiskSize.of(s, 0.0, 1.0, 150))
    }

    @Test fun noSizeWhileTheTrendIsDown() {
        val down = rising(100) + List(60) { 199.0 - 2 * it }
        assertNull(RiskSize.of(TrendSignal.of(bars(down), Exposure.FLAT)!!, 100_000.0, 1.0, 150))
        // Below the warning line there is no distance left to size against.
        val dip = rising(150) + listOf(240.0, 235.0, 230.0)
        assertNull(RiskSize.of(TrendSignal.of(bars(dip), Exposure.LONG)!!, 100_000.0, 1.0, 150))
    }

    /** A close just above the warning line: 249 at the top, then 243.2 against a line of about 242.5. */
    private val nearLine = rising(150) + listOf(246.0, 243.2)

    @Test fun sizeDoesNotGrowAsTheCloseNearsTheWarningLine() {
        // Stress test 2026-12-23: on 4 Nov 2025 the gap was Rs 1.50 and the size came out at 45 lots per Rs 10 lakh.
        val s = TrendSignal.of(bars(nearLine), Exposure.FLAT)!!
        assertTrue(s.close - s.warningLine!! in 0.0..1.0, "close ${s.close}, line ${s.warningLine}")
        val r = RiskSize.of(s, capital = 1_000_000.0, riskPct = 1.0, lotSize = 150)!!
        assertEquals((10_000 / (3 * s.atr!!)).toLong(), r.shares)
        assertEquals(3 * s.atr!! * 150, r.perLot!!, 1e-6)
    }

    @Test fun sizeIsNeverWorthMoreThanTheCapital() {
        val s = TrendSignal.of(bars(nearLine), Exposure.FLAT)!!
        val r = RiskSize.of(s, capital = 1_000_000.0, riskPct = 5.0, lotSize = 150)!!
        assertEquals((1_000_000 / 243.2).toLong(), r.shares)
    }

    @Test fun outOfDatePricesGiveNoSizeAndNoAlert() {
        val down = rising(100) + List(60) { 199.0 - 2 * it }
        assertNotNull(TrendAlerts.of(TrendSignal.of(bars(down), Exposure.LONG)!!, px))
        assertNull(TrendAlerts.of(TrendSignal.of(bars(down), Exposure.LONG, stale = true)!!, px))
        assertNotNull(RiskSize.of(TrendSignal.of(bars(rising(120)), Exposure.FLAT)!!, 100_000.0, 1.0, 150))
        assertNull(RiskSize.of(TrendSignal.of(bars(rising(120)), Exposure.FLAT, stale = true)!!, 100_000.0, 1.0, 150))
    }

    @Test fun anUnknownDirectionAsksForACheckOnAFreshCrossOnly() {
        val closes = rising(100) + List(60) { 199.0 - 2 * it }
        val f = Indicators.ema(closes, TrendSignal.FAST)
        val sl = Indicators.ema(closes, TrendSignal.SLOW)
        val cross = closes.indices.first { it >= TrendSignal.SLOW && f[it]!! < sl[it]!! }
        val fresh = TrendSignal.of(bars(closes.take(cross + 1)), Exposure.UNKNOWN)!!
        assertEquals(Action.CHECK, fresh.action)
        val alert = TrendAlerts.of(fresh, px)!!
        assertTrue(alert.key.endsWith(":CHECK"))
        assertTrue(alert.title.contains("turned down"))
        assertNull(TrendAlerts.of(TrendSignal.of(bars(closes.take(cross + 8)), Exposure.UNKNOWN)!!, px))
    }

    @Test fun sizeSaysWhenTheCapitalLimitDecidedIt() {
        val s = TrendSignal.of(bars(nearLine), Exposure.FLAT)!!
        assertFalse(RiskSize.of(s, 1_000_000.0, 1.0, 150)!!.capped)
        assertTrue(RiskSize.of(s, 1_000_000.0, 5.0, 150)!!.capped)
    }
}
