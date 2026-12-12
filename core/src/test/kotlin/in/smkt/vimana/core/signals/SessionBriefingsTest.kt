package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionBriefingsTest {
    private val day = LocalDate.of(2026, 12, 10)
    private fun at(h: Int, m: Int): Instant = day.atTime(LocalTime.of(h, m)).atZone(SignalScorer.IST).toInstant()
    private fun bar(h: Int, m: Int, o: Double, hi: Double, lo: Double, c: Double, v: Long = 100) = Candle(at(h, m), o, hi, lo, c, v)
    private val levels = Levels(5000.0, 5050.0, 5100.0, 4950.0, 4900.0, 5060.0, 4940.0, 5010.0)

    @Test fun vwapOpeningRangeAndBreaks() {
        val bars = listOf(
            bar(9, 15, 5000.0, 5010.0, 4990.0, 5005.0, 100),
            bar(9, 29, 5005.0, 5020.0, 5000.0, 5015.0, 300),
            bar(10, 0, 5015.0, 5055.0, 5015.0, 5052.0, 100),
        )
        val b = assertNotNull(SessionBriefings.live(bars, day, levels, ivChange = -0.8, oiChange = 1200))
        assertEquals(5020.0, b.openingHigh); assertEquals(4990.0, b.openingLow); assertTrue(b.openingRangeDone)
        val expected = (100 * (5010 + 4990 + 5005) / 3.0 + 300 * (5020 + 5000 + 5015) / 3.0 + 100 * (5055 + 5015 + 5052) / 3.0) / 500
        assertEquals(expected, b.vwap!!, 1e-9)
        // Opened on the pivot, dipped below it at 09:15, crossed R1 at 10:00.
        assertEquals(listOf("Pivot" to false, "R1" to true), b.breaks.map { it.name to it.upward })
    }

    @Test fun openingRangeNotDoneBefore0930AndNoBarsMeansNoBriefing() {
        val b = assertNotNull(SessionBriefings.live(listOf(bar(9, 20, 5000.0, 5001.0, 4999.0, 5000.0)), day, null, null, null))
        assertFalse(b.openingRangeDone)
        assertNull(SessionBriefings.live(emptyList(), day, null, null, null))
    }

    @Test fun postMarketBuildsDayBarAndDraftWithSameRule() {
        val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
        val spot = (0 until 30).map { Candle(at(9, 15).minusSeconds(86400L * (30 - it)), 4500.0 + it * 10, 4510.0 + it * 10, 4490.0 + it * 10, 4505.0 + it * 10, 1) }
        val bars = listOf(bar(9, 15, 4950.0, 5000.0, 4900.0, 4990.0), bar(15, 29, 4990.0, 5100.0, 4980.0, 5080.0))
        val p = assertNotNull(SessionBriefings.postMarket(bars, day, fut, spot, emptyList(), at(16, 0)))
        assertEquals(5100.0, p.high); assertEquals(4900.0, p.low); assertEquals(5080.0, p.close)
        assertEquals(Bias.LONG, p.draft.bias)
        assertEquals(PreMarketPlan.build(0, fut, listOf(Candle(at(9, 15), 4950.0, 5100.0, 4900.0, 5080.0, 200)), spot, at(16, 0)).signal?.stop, p.draft.signal?.stop)
    }
}
