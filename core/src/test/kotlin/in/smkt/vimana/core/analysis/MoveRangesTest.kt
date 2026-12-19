package `in`.smkt.vimana.core.analysis

import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.PaceFit
import `in`.smkt.vimana.core.planning.PaceReality
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MoveRangesTest {
    @Test fun percentileMatchesNumpyLinear() {
        val xs = listOf(1.0, 2.0, 3.0, 4.0)
        assertEquals(1.15, MoveRanges.percentile(xs, 5.0)!!, 1e-9) // numpy.percentile([1,2,3,4], 5)
        assertEquals(2.5, MoveRanges.percentile(xs, 50.0)!!, 1e-9)
        assertEquals(4.0, MoveRanges.percentile(xs, 100.0)!!, 1e-9)
        assertNull(MoveRanges.percentile(emptyList(), 50.0))
    }

    @Test fun atrIsASimpleAverageOfTrueRangesWidenedToThePreviousClose() {
        val d = LocalDate.of(2026, 1, 1)
        val bars = listOf(
            DayBar(d, 100.0, 100.0, 100.0, 100.0, 1),
            DayBar(d.plusDays(1), 104.0, 106.0, 103.0, 105.0, 1), // gap up: TR = 106 − 100 = 6
            DayBar(d.plusDays(2), 105.0, 107.0, 103.0, 104.0, 1), // TR = 4
        )
        assertEquals(5.0, MoveRanges.atr(bars, 2)!!, 1e-9)
        assertNull(MoveRanges.atr(bars, 3))
    }

    @Test fun windowsMeasureMovesEitherWay() {
        val w = MoveRanges.windows(listOf(100.0, 110.0, 99.0, 99.0), 1)
        assertEquals(3, w.samples)
        assertEquals(listOf(0.0, 10.0, 10.0), w.sortedAbsPct.map { Math.round(it * 1e6) / 1e6 })
        assertEquals(2.0 / 3, w.shareAtLeast(10.0 - 1e-9)!!, 1e-9)
        val two = MoveRanges.windows(listOf(100.0, 110.0, 120.0), 2)
        assertEquals(listOf(20.0), two.sortedAbsPct.map { Math.round(it * 1e6) / 1e6 })
    }

    private fun moves(dayAbs: List<Double>, monthAbs: List<Double>, close: Double = 5000.0) =
        MoveRanges(close, null, null, WindowMoves(1, dayAbs.sorted()), WindowMoves(21, monthAbs.sorted()))

    @Test fun paceTurnsRupeesIntoPointsAndPercentForTheQuantity() {
        // ₹15,000 a day with 150 shares = 100 points = 2% of ₹5,000; ₹3,15,000 a month = 2,100 points = 42%
        val p = assertNotNull(PaceReality.of(Paise.ofRupees(15_000L), Paise.ofRupees(315_000L), 150,
            moves(listOf(0.5, 1.0, 1.5, 2.0, 3.0), listOf(5.0, 10.0, 20.0, 45.0))))
        assertEquals(100.0, p.day.points, 1e-9)
        assertEquals(2.0, p.day.pct, 1e-9)
        assertEquals(0.4, p.day.shareOfWindows, 1e-9) // 2.0 and 3.0 of five days
        assertEquals(PaceFit.STRETCH, p.day.fit)
        assertEquals(2100.0, p.month.points, 1e-9)
        assertEquals(42.0, p.month.pct, 1e-9)
        assertEquals(0.25, p.month.shareOfWindows, 1e-9)
    }

    @Test fun fitBands() {
        assertEquals(PaceFit.COMMON, PaceFit.of(0.5))
        assertEquals(PaceFit.STRETCH, PaceFit.of(0.2))
        assertEquals(PaceFit.RARE, PaceFit.of(0.05))
        assertEquals(PaceFit.EXTREME, PaceFit.of(0.049))
    }

    @Test fun noCheckWithoutAPaceAQuantityOrHistory() {
        val m = moves(listOf(1.0), listOf(5.0))
        assertNull(PaceReality.of(null, null, 150, m))
        assertNull(PaceReality.of(Paise.ofRupees(100L), Paise.ofRupees(2_100L), null, m))
        assertNull(PaceReality.of(Paise.ofRupees(100L), Paise.ofRupees(2_100L), 0, m))
        assertNull(PaceReality.of(Paise.ofRupees(100L), Paise.ofRupees(2_100L), 150, null))
        assertNull(PaceReality.of(Paise.ofRupees(100L), Paise.ofRupees(2_100L), 150, moves(emptyList(), listOf(5.0))))
    }
}
