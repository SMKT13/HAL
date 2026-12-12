package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LiveRuleTest {
    private val day = LocalDate.of(2026, 12, 10)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private fun at(h: Int, m: Int): Instant = day.atTime(LocalTime.of(h, m)).atZone(SignalScorer.IST).toInstant()
    private fun bar(h: Int, m: Int, c: Double, hi: Double = c, lo: Double = c) = Candle(at(h, m), c, hi, lo, c, 100)
    private val opening = (15 until 30).map { bar(9, it, 5000.0, 5020.0, 4980.0) }
    private val strikes = listOf("4950", "5000", "5050").map(Paise::of)

    @Test fun upBreakGivesFutureAndCallWithRiskMultipleTargets() {
        val bars = opening + bar(9, 30, 5010.0) + bar(9, 45, 5030.0, 5031.0, 5025.0)
        val r = LiveRule.find(fut, bars, day, Bias.NO_TRADE, "Ranging", strikes, 100)
        val f = assertNotNull(r.future); val o = assertNotNull(r.option)
        assertEquals(Paise.of("5020"), f.entryLow); assertEquals(Paise.of("5024"), f.entryHigh); assertEquals(Paise.of("4980"), f.stop)
        assertEquals(Paise.of("5068"), f.target1); assertEquals(Paise.of("5112"), f.target2) // risk 44
        assertEquals(SignalSource.LIVE, f.source); assertEquals(at(9, 46), f.issuedAt)
        assertEquals(InstrumentType.CALL, o.instrument.type); assertEquals(Paise.of("5050"), o.instrument.strike)
    }

    @Test fun downBreakGivesOnlyAPut() {
        val bars = opening + bar(10, 0, 4970.0)
        val r = LiveRule.find(fut, bars, day, Bias.NO_TRADE, "Trending", strikes, 100)
        assertNull(r.future)
        val o = assertNotNull(r.option)
        assertEquals(InstrumentType.PUT, o.instrument.type); assertEquals(Direction.SHORT, o.levelSide)
    }

    @Test fun filters() {
        val bars = opening + bar(9, 45, 5030.0)
        assertNull(LiveRule.find(fut, bars, day, Bias.NO_TRADE, "Volatile", strikes, 100).option)
        assertNull(LiveRule.find(fut, bars, day, Bias.SHORT, "Ranging", strikes, 100).future) // bias disagrees
        assertNull(LiveRule.find(fut, bars + bar(14, 40, 5100.0), day, Bias.NO_TRADE, "Ranging", strikes, 100)
            .let { if (it.future?.issuedAt == at(14, 41)) it.future else null })
        assertNull(LiveRule.find(fut, opening, day, Bias.NO_TRADE, "Ranging", strikes, 100).future)
    }

    @Test fun eventDaysMatchResultsAndOrders() {
        val d = LocalDate.of(2026, 12, 1)
        val e = EventDays.from(listOf(d to "HAL Q2 results beat estimates", d.plusDays(1) to "Market wrap", d.plusDays(2) to "HAL wins Rs 5,000 crore order"))
        assertEquals(setOf(d, d.plusDays(2)), e.keys)
    }
}
