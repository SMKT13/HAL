package `in`.smkt.vimana.core.analysis

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class VersusIndexTest {
    private val days = generateSequence(LocalDate.of(2024, 1, 1)) { it.plusDays(1) }.filter { it.dayOfWeek.value <= 5 }

    private fun bars(closes: List<Double>, start: Int = 0) =
        days.drop(start).take(closes.size).toList().zip(closes) { d, c -> DayBar(d, c, c, c, c, 1) }

    /** Index alternates +2% and −1.5%; the stock moves [k] times as much each day. */
    private fun pair(n: Int, k: Double): Pair<List<Double>, List<Double>> {
        val idx = mutableListOf(100.0)
        val stk = mutableListOf(100.0)
        repeat(n - 1) { i ->
            val r = if (i % 2 == 0) 2.0 else -1.5
            idx += idx.last() * (1 + r / 100)
            stk += stk.last() * (1 + k * r / 100)
        }
        return stk to idx
    }

    @Test fun stockThatMovesTwiceTheIndexHasBetaTwoAndFullCorrelation() {
        val (s, i) = pair(300, 2.0)
        val v = assertNotNull(VersusIndex.of(bars(s), bars(i)))
        assertEquals(2.0, v.all.beta!!, 1e-9)
        assertEquals(1.0, v.all.correlation!!, 1e-9)
        assertEquals(299, v.all.days)
        // Index down days are the −1.5% ones; the stock fell 3% on each.
        assertEquals(149, v.all.indexDownDays)
        assertEquals(-3.0, v.all.stockOnDownDaysPct!!, 1e-9)
        assertEquals(100.0, v.all.stockFellOnDownDaysPct!!, 1e-9)
        val y = assertNotNull(v.lastYear)
        assertEquals(VersusIndex.YEAR_SESSIONS, y.days)
    }

    @Test fun onlySharedDatesCountAndTooFewGiveNothing() {
        val (s, i) = pair(200, 1.0)
        // Index starts 100 sessions later: only 100 shared, under the minimum.
        assertNull(VersusIndex.of(bars(s), bars(i.drop(100), start = 100)))
        val v = assertNotNull(VersusIndex.of(bars(s), bars(i.take(150))))
        assertEquals(149, v.all.days)
        assertNull(v.lastYear)
    }

    @Test fun flatIndexHasNoBeta() {
        val s = (0 until 130).map { 100.0 + it }
        val v = assertNotNull(VersusIndex.of(bars(s), bars(List(130) { 100.0 })))
        assertNull(v.all.beta)
        assertNull(v.all.correlation)
        assertEquals(0, v.all.indexDownDays)
        assertNull(v.all.stockOnDownDaysPct)
    }
}
