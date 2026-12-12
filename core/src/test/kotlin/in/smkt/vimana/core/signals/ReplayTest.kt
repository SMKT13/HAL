package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ReplayTest {
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private val d1 = LocalDate.of(2026, 12, 9)
    private val d2 = LocalDate.of(2026, 12, 10)
    private fun at(d: LocalDate, h: Int, m: Int): Instant = d.atTime(LocalTime.of(h, m)).atZone(SignalScorer.IST).toInstant()
    private val spot = (0 until 40).map { i ->
        Candle(at(d1.minusDays(40L - i), 9, 15), 4500.0 + i * 10, 4510.0 + i * 10, 4490.0 + i * 10, 4505.0 + i * 10, 1)
    }
    private fun session(d: LocalDate, price: Double, hitAt: Int? = null, low: Double = price) = (0 until 375).map { i ->
        val l = if (i == hitAt) low else price
        Candle(at(d, 9, 15).plusSeconds(60L * i), price, price, l, price, 100)
    }

    @Test fun usesOnlyPriorDailyBarsAndScoresEachDay() {
        // Day before d1: H 5100 L 4900 C 5080 -> long, zone 5026.65–5046.65, stop 4953.35.
        val daily = listOf(Candle(at(d1.minusDays(1), 9, 15), 4950.0, 5100.0, 4900.0, 5080.0, 1),
            // d1's own daily bar closes below its pivot, so d2 must be "no trade". If the replay peeked at d2's bar it could differ.
            Candle(at(d1, 9, 15), 5040.0, 5060.0, 4950.0, 4960.0, 1),
            Candle(at(d2, 9, 15), 4960.0, 5300.0, 4960.0, 5290.0, 1))
        val bars = session(d1, 5040.0, hitAt = 100, low = 4950.0) + session(d2, 4960.0)
        val r = Replay.run(fut, daily, spot, bars, today = LocalDate.of(2026, 12, 12))
        assertEquals(2, r.sessions); assertEquals(1, r.noTradeDays)
        val o = r.items.single().outcome
        assertIs<Outcome.Closed>(o); assertEquals(ExitReason.STOP, o.reason)
    }

    @Test fun todayIsExcludedAndRegimesGroup() {
        val daily = listOf(Candle(at(d1.minusDays(1), 9, 15), 4950.0, 5100.0, 4900.0, 5080.0, 1))
        val r = Replay.run(fut, daily, spot, session(d1, 5040.0), today = d1)
        assertEquals(0, r.sessions)
        val r2 = Replay.run(fut, daily, spot, session(d1, 5040.0), today = d2)
        assertTrue(Replay.byRegime(r2.items).keys.isNotEmpty())
    }
}
