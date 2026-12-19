package `in`.smkt.vimana.core.analysis

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class EventStudyTest {
    private val days = generateSequence(LocalDate.of(2024, 1, 1)) { it.plusDays(1) }.filter { it.dayOfWeek.value <= 5 }

    private fun bars(n: Int, close: (Int) -> Double, high: (Int) -> Double = close, volume: (Int) -> Long = { 100 }) =
        days.take(n).toList().mapIndexed { i, d -> DayBar(d, close(i), high(i), close(i), close(i), volume(i)) }

    @Test fun volumeSpikeCountsOnlyDaysWithTenSessionsAfterAndMeasuresTheMove() {
        // Spikes on day 60 (higher 10 days later) and day 95 (too close to the end to count).
        val b = bars(100, close = { if (it >= 65) 110.0 else 100.0 }, volume = { if (it == 60 || it == 95) 1_000 else 100 })
        val e = EventStudy.of(b)
        assertEquals(1, e.spikes.count)
        assertEquals(listOf(b[60].date), e.spikes.dates)
        assertEquals(10.0, e.spikes.avgPct!!, 1e-9)
        assertEquals(100.0, e.spikes.higherPct!!, 1e-9)
    }

    @Test fun ratioIncludesTheDayInItsFiftyDayAverage() {
        val b = bars(50, close = { 100.0 }, volume = { if (it == 49) 1_000 else 100 })
        // average = (49 × 100 + 1000) / 50 = 118; 1000 / 118 = 8.47
        assertEquals(1000.0 / 118.0, EventStudy.volumeRatios(b).last()!!, 1e-9)
        assertNull(EventStudy.volumeRatios(b)[48])
    }

    @Test fun breakoutIsACloseAboveThePriorYearsHighestHigh() {
        // Flat at 100 with one high of 120 on day 10; days 300–319 close at 121, then 119.
        val close = { i: Int -> when { i in 300..319 -> 121.0; i >= 320 -> 119.0; else -> 100.0 } }
        val b = bars(340, close = close, high = { if (it == 10) 120.0 else close(it) })
        val pre = EventStudy.priorHighs(b)
        assertNull(pre[251])
        assertEquals(120.0, pre[252]!!) // days 0..251 include day 10
        val e = EventStudy.of(b)
        // Only day 300 breaks out: day 10 is outside its year (48–299), so the prior high is 100; later days meet 121.
        assertEquals(listOf(b[300].date), e.breakouts.dates)
        assertEquals(-1.65, e.breakouts.avgPct!!.let { Math.round(it * 100) / 100.0 }, 1e-9) // 121 → 119 twenty sessions later
        assertEquals(0.0, e.breakouts.higherPct!!, 1e-9)
        assertFalse(e.lastIsBreakout!!) // 119 is under the prior high of 121
        assertFalse(e.lastIsSpike)
    }
}
