package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PreMarketPlanTest {
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private val t0 = Instant.parse("2026-11-01T10:00:00Z")
    private fun c(i: Int, o: Double, h: Double, l: Double, cl: Double) = Candle(t0.plusSeconds(86400L * i), o, h, l, cl, 1000)
    private val rising = (0 until 30).map { c(it, 4500.0 + it * 10, 4510.0 + it * 10, 4490.0 + it * 10, 4505.0 + it * 10) }

    @Test fun longSetupUsesPivotZoneAndFloorLevels() {
        // Previous bar H 5100, L 4900, C 5080: P = 5026.67, R1 = 5153.33, R2 = 5226.67, S1 = 4953.33
        val strikes = listOf("4900", "5000", "5100").map(Paise::of)
        val b = PreMarketPlan.build(7, fut, listOf(c(29, 4950.0, 5100.0, 4900.0, 5080.0)), rising, t0, strikes = strikes)
        val s = assertNotNull(b.signal)
        val o = assertNotNull(b.optionSignal)
        assertEquals(InstrumentType.CALL, o.instrument.type); assertEquals(Paise.of("5100"), o.instrument.strike)
        assertEquals(s.stop, o.stop)
        assertEquals(Bias.LONG, b.bias)
        assertEquals(Paise.of("5026.65"), s.entryLow)
        assertEquals(Paise.of("5046.65"), s.entryHigh)
        assertEquals(Paise.of("4953.35"), s.stop)
        assertEquals(Paise.of("5153.35"), s.target1)
        assertEquals(Paise.of("5226.65"), s.target2)
        assertEquals("v3.0", s.rules.id)
    }

    @Test fun closeBelowPivotGivesNoTrade() {
        val b = PreMarketPlan.build(7, fut, listOf(c(29, 5080.0, 5100.0, 4900.0, 4950.0)), rising, t0)
        assertEquals(Bias.NO_TRADE, b.bias); assertNull(b.signal)
    }

    @Test fun shortBiasGivesPutButNoShortFutures() {
        val falling = rising.reversed().mapIndexed { i, x -> x.copy(time = t0.plusSeconds(86400L * i)) }
        val b = PreMarketPlan.build(7, fut, listOf(c(29, 4500.0, 4520.0, 4400.0, 4410.0)), falling, t0, strikes = listOf(Paise.of("4400")))
        assertEquals(Bias.SHORT, b.bias); assertNull(b.signal)
        val pe = assertNotNull(b.optionSignal)
        assertEquals(InstrumentType.PUT, pe.instrument.type)
        assertTrue(pe.stop > pe.entryHigh && pe.target1 < pe.entryLow)
    }

    @Test fun tooLittleHistoryIsSaidPlainly() {
        val b = PreMarketPlan.build(7, fut, emptyList(), rising.take(5), t0)
        assertEquals(Bias.NO_TRADE, b.bias); assertNull(b.signal); assertNull(b.levels)
    }
}
