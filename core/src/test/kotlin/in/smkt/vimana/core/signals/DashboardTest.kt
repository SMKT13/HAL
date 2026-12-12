package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DashboardTest {
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private val ce = Instrument("HAL", InstrumentType.CALL, LocalDate.of(2026, 12, 29), Paise.of("4500"), lotSize = 150)
    private val today = LocalDate.of(2026, 12, 12)

    private fun sig(id: Long, inst: Instrument, src: SignalSource, day: LocalDate, rules: RuleVersion = RuleVersion.V3_1) = Signal(
        id, inst, Direction.LONG, Paise.of("100"), Paise.of("101"), Paise.of("95"), Paise.of("105"), Paise.of("110"),
        Validity.INTRADAY, src, day.atTime(8, 45).atZone(SignalScorer.IST).toInstant(), rules,
    )

    private fun closed(net: Long, r: Double, t: Instant) = Outcome.Closed(t, Paise(10_000), t, Paise(10_000 + net), ExitReason.TARGET2,
        Paise(net), Paise(net), r, 1.0)

    @Test fun filtersByModeKindPeriodAndRule() {
        val items = listOf(
            ScoredSignal(sig(1, fut, SignalSource.PRE_MARKET, today), Outcome.Waiting),
            ScoredSignal(sig(2, ce, SignalSource.PRE_MARKET, today.minusDays(10)), Outcome.Waiting),
            ScoredSignal(sig(3, fut, SignalSource.LIVE, today.minusDays(40)), Outcome.Waiting),
            ScoredSignal(sig(4, fut, SignalSource.POST_MARKET_DRAFT, today.minusDays(5), RuleVersion.V3_0), Outcome.Waiting),
        )
        fun ids(f: DashboardFilter) = Dashboard.filter(items, f, today).map { it.signal.id }
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(DashboardFilter()))
        assertEquals(listOf(1L, 2L), ids(DashboardFilter(source = SignalSource.PRE_MARKET)))
        assertEquals(listOf(2L), ids(DashboardFilter(kind = KindFilter.OPTIONS)))
        assertEquals(listOf(1L, 2L, 4L), ids(DashboardFilter(period = Period.D30)))
        assertEquals(listOf(4L), ids(DashboardFilter(rules = "v3.0")))
        assertEquals(listOf("v3.0", "v3.1"), Dashboard.rules(items))
    }

    @Test fun byModeHasEveryModeAndMetricsShowFormulas() {
        val t = Instant.parse("2026-12-10T05:00:00Z")
        val items = listOf(
            ScoredSignal(sig(1, fut, SignalSource.PRE_MARKET, today), closed(30_000, 2.0, t)),
            ScoredSignal(sig(2, fut, SignalSource.PRE_MARKET, today), closed(-10_000, -1.0, t.plusSeconds(60))),
        )
        val m = Dashboard.byMode(items)
        assertEquals(SignalSource.entries.toList(), m.keys.toList())
        assertEquals(2, m.getValue(SignalSource.PRE_MARKET).trades)
        assertEquals(0, m.getValue(SignalSource.LIVE).trades)
        val metrics = Dashboard.metrics(m.getValue(SignalSource.PRE_MARKET)).associateBy { it.label }
        assertEquals("1 : 1", metrics.getValue("Win : loss").value)
        assertEquals("3.00", metrics.getValue("Profit factor").value)
        assertEquals("0.50", metrics.getValue("Average R").value)
        assertTrue(metrics.values.all { it.formula.isNotBlank() })
        assertTrue(metrics.getValue("Win rate").formula.contains("1 ÷ 2"))
    }

    @Test fun labUsesSpotProxyForLongWindowsAndReportsCoverage() {
        val bars = emptyList<Candle>()
        val r90 = BacktestLab.run(Period.D90, fut, bars, bars, bars, bars, today, RuleVersion.V3_1, CostModel.flat(Paise.ZERO))
        assertEquals(false, r90.spotProxy)
        assertEquals("No stored one-minute bars in this window.", r90.coverageNote)
        val r1y = BacktestLab.run(Period.Y1, fut, bars, bars, bars, bars, today, RuleVersion.V3_1, CostModel.flat(Paise.ZERO))
        assertEquals(true, r1y.spotProxy)
        assertEquals(today.minusDays(364), r1y.requestedFrom)
    }
}
