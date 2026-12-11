package `in`.smkt.halatlas.core.indicators

import kotlin.test.*

class IndicatorsTest {
    // Wilder RSI reference series (StockCharts example). Expected values match the published
    // spreadsheet with unrounded averages and an independent Python implementation.
    private val rsiSeries = listOf(44.34, 44.09, 44.15, 43.61, 44.33, 44.83, 45.10, 45.42, 45.84, 46.08, 45.89, 46.03, 45.61, 46.28, 46.28, 46.00, 46.03, 46.41, 46.22, 45.64)

    @Test fun rsiMatchesReference() {
        val r = Indicators.rsi(rsiSeries, 14)
        assertNull(r[13])
        assertEquals(70.46, r[14]!!, 0.01)
        assertEquals(66.25, r[15]!!, 0.01)
        assertEquals(66.48, r[16]!!, 0.01)
        assertEquals(69.35, r[17]!!, 0.01)
        assertEquals(66.29, r[18]!!, 0.01)
        assertEquals(57.92, r[19]!!, 0.01)
    }

    @Test fun rsiExtremes() {
        assertEquals(100.0, Indicators.rsi((1..20).map { it.toDouble() }).last())
        assertEquals(0.0, Indicators.rsi((20 downTo 1).map { it.toDouble() }).last())
        assertEquals(50.0, Indicators.rsi(List(20) { 5.0 }).last())
    }

    @Test fun smaBasic() {
        val s = Indicators.sma(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 3)
        assertEquals(listOf(null, null, 2.0, 3.0, 4.0), s)
    }

    @Test fun emaSeededWithSma() {
        val e = Indicators.ema(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 3)
        assertEquals(listOf(null, null, 2.0, 3.0, 4.0), e) // k=0.5: 4*0.5+2*0.5=3, 5*.5+3*.5=4
        val e2 = Indicators.ema(listOf(10.0, 10.0, 10.0, 16.0), 3)
        assertEquals(13.0, e2[3]!!, 1e-12)
    }

    @Test fun emaConvergesToConstant() {
        val e = Indicators.ema(List(300) { 42.0 }, 50)
        assertEquals(42.0, e.last()!!, 1e-9)
    }

    @Test fun macdAlignmentAndSign() {
        val up = (1..60).map { 100.0 + it }
        val m = Indicators.macd(up)
        assertNull(m.macd[24]); assertNotNull(m.macd[25])
        assertNull(m.signal[32]); assertNotNull(m.signal[33])
        assertTrue(m.macd.last()!! > 0)
        // A linear series has constant MACD once both EMAs are warmed up: histogram tends to 0.
        assertEquals(0.0, m.histogram.last()!!, 0.05)
    }

    @Test fun macdHandComputed() {
        // fast=2, slow=3, signal=2 on [1,2,3,4,5]
        val m = Indicators.macd(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 2, 3, 2)
        // ema2: [_,1.5,2.5,3.5,4.5]; ema3: [_,_,2,3,4]; macd [_,_,.5,.5,.5]; signal seeded avg(.5,.5)=.5 at idx3
        assertEquals(0.5, m.macd[2]!!, 1e-12)
        assertEquals(0.5, m.signal[3]!!, 1e-12)
        assertEquals(0.0, m.histogram[4]!!, 1e-12)
    }

    @Test fun relativeVolume() {
        val v = List(20) { 100L } + 250L
        assertEquals(2.5, Indicators.relativeVolume(v).last()!!, 1e-12)
    }

    @Test fun roc() = assertEquals(10.0, Indicators.roc(listOf(100.0, 105.0, 110.0), 2).last()!!, 1e-12)

    @Test fun swingLevels() {
        val highs = listOf(10.0, 11.0, 12.0, 15.0, 12.0, 11.0, 10.0, 11.0, 12.0, 15.1, 12.0, 11.0, 10.0)
        val lows = highs.map { it - 1 }
        val (res, sup) = Indicators.swingLevels(highs, lows, strength = 3, mergePct = 1.0)
        assertEquals(1, res.size)
        assertEquals(2, res[0].touches)
        assertEquals(15.05, res[0].price, 1e-9)
        assertEquals(1, sup.size)
        assertEquals(9.0, sup[0].price, 1e-9)
    }
}
