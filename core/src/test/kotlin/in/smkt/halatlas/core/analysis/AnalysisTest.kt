package `in`.smkt.halatlas.core.analysis

import `in`.smkt.halatlas.core.Fixtures.EXPIRY
import `in`.smkt.halatlas.core.Fixtures.p
import `in`.smkt.halatlas.core.market.Candle
import `in`.smkt.halatlas.core.market.DataStamp
import `in`.smkt.halatlas.core.market.OptionChain
import `in`.smkt.halatlas.core.market.OptionChainRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.sin
import kotlin.test.*

class AnalysisTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private fun daily(n: Int, f: (Int) -> Double): List<Candle> = (0 until n).map { i ->
        val c = f(i)
        Candle(LocalDate.of(2025, 1, 1).plusDays(i.toLong()).atTime(15, 30).atZone(ist).toInstant(), c, c + 5, c - 5, c, 1_000_000L + i)
    }

    @Test fun chartSlicesWindowButWarmsOverlays() {
        val h = daily(400) { 4000.0 + it }
        val m = ChartModel.of(h, ChartRange.M1)
        assertTrue(m.candles.size in 31..32)
        assertNotNull(m.sma200.first(), "SMA200 must be warmed up from full history")
        assertTrue(m.priceMin <= m.candles.minOf { it.low } && m.priceMax >= m.candles.maxOf { it.high })
    }

    @Test fun oneDayShowsLatestSession() {
        val day = LocalDate.of(2026, 12, 11)
        val intraday = (0 until 75).map { i ->
            val t = day.atTime(9, 15).plusMinutes(5L * i).atZone(ist).toInstant()
            Candle(t, 100.0, 101.0, 99.0, 100.5, 10)
        }
        val prev = intraday.map { it.copy(time = it.time.minusSeconds(86400)) }
        val m = ChartModel.of(prev + intraday, ChartRange.D1)
        assertEquals(75, m.candles.size)
    }

    @Test fun emptyChart() = assertTrue(ChartModel.of(emptyList(), ChartRange.Y1).isEmpty)

    @Test fun uptrendIsBullish() {
        val s = TechnicalSnapshot.of(daily(260) { 3000.0 + it * 4 + 3 * sin(it / 3.0) })!!
        assertEquals(Trend.UP, s.trend)
        val a = DailyAssessment.of(s)!!
        assertEquals(Bias.BULLISH, a.bias, "score=${a.score} facts=${a.facts} interp=${a.interpretations}")
        assertTrue(a.facts.isNotEmpty() && a.interpretations.isNotEmpty())
    }

    @Test fun downtrendIsBearish() {
        val s = TechnicalSnapshot.of(daily(260) { 6000.0 - it * 4 + 3 * sin(it / 3.0) })!!
        assertEquals(Trend.DOWN, s.trend)
        assertEquals(Bias.BEARISH, DailyAssessment.of(s)!!.bias)
    }

    @Test fun tooLittleHistoryGivesNoAssessment() {
        assertNull(DailyAssessment.of(TechnicalSnapshot.of(daily(10) { 100.0 + it })!!))
    }

    @Test fun derivativesSummary() {
        fun row(k: String, cOi: Long, pOi: Long) = OptionChainRow(p(k), p("10"), cOi, 100, 50, 0.30, p("12"), pOi, -50, 40, 0.34)
        val chain = OptionChain("HAL", EXPIRY, p("4805.20"), 150,
            listOf(row("4600", 100, 900), row("4700", 200, 700), row("4800", 500, 500), row("4900", 800, 200), row("5000", 1200, 100)),
            DataStamp("test", Instant.parse("2026-12-11T09:30:00Z")))
        val d = DerivativesSummary.of(chain, p("4790"), p("4805.20"), p("4780"), 2_000_000, 1_900_000)
        assertEquals(p("15.20"), d.basis)
        assertEquals(2400.0 / 2800.0, d.pcrOi!!, 1e-12)
        assertEquals(p("4600"), d.putOiSupport)
        assertEquals(p("5000"), d.callOiResistance)
        assertEquals(BuildUp.LONG_BUILDUP, d.buildUp)
        assertEquals(0.32, d.atmIv!!, 1e-12)
        assertNotNull(d.maxPain)
    }

    @Test fun buildUpClassification() {
        assertEquals(BuildUp.SHORT_COVERING, BuildUp.of(5.0, -10))
        assertEquals(BuildUp.SHORT_BUILDUP, BuildUp.of(-5.0, 10))
        assertEquals(BuildUp.LONG_UNWINDING, BuildUp.of(-5.0, -10))
        assertNull(BuildUp.of(0.0, 10))
    }
}
