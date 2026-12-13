package `in`.smkt.vimana.core.fundamentals

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.upstox.UpstoxParser
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PeersFinancialsTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private fun day(d: LocalDate, close: Double) = Candle(d.atStartOfDay(ist).toInstant(), close, close, close, close, 1)
    private val today = LocalDate.of(2026, 12, 13)

    @Test fun yearChangeUsesTheCloseOnOrBeforeAYearAgo() {
        val daily = listOf(day(LocalDate.of(2025, 12, 10), 4000.0), day(LocalDate.of(2025, 12, 12), 4400.0), day(LocalDate.of(2025, 12, 15), 9999.0))
        assertEquals(25.0, Peers.yearChange(daily, 5500.0, today)!!, 1e-9) // base 13 Dec 2025 → last close on/before = 12 Dec: 4400
        assertNull(Peers.yearChange(listOf(day(LocalDate.of(2025, 11, 1), 4000.0)), 5500.0, today)) // more than a week before
        assertNull(Peers.yearChange(daily, null, today))
    }

    @Test fun sortKeepsUnavailableLast() {
        fun r(s: String, pe: Double?) = PeerRow(s, 1.0, null, null, null, pe, null, s == "HAL")
        val rows = listOf(r("HAL", 30.0), r("BEL", null), r("BDL", 80.0), r("MAZDOCK", 40.0))
        assertEquals(listOf("BDL", "MAZDOCK", "HAL", "BEL"), Peers.sort(rows, PeerSort.PE, descending = true).map { it.symbol })
        assertEquals(listOf("HAL", "MAZDOCK", "BDL", "BEL"), Peers.sort(rows, PeerSort.PE, descending = false).map { it.symbol })
    }

    @Test fun financialSeriesAndMargin() {
        val rows = listOf(
            FundamentalValue("Revenue (₹ cr, quarterly)", "2026-06", 4000.0),
            FundamentalValue("Revenue (₹ cr, quarterly)", "2026-09", 5000.0),
            FundamentalValue("Operating profit (₹ cr, quarterly)", "2026-09", 1250.0),
            FundamentalValue("Operating profit (₹ cr, quarterly)", "2026-06", 1000.0),
            FundamentalValue("Net profit (₹ cr, annual)", "2026-03", 8000.0),
            FundamentalValue("EPS basic (₹, annual)", "2026-03", 120.5),
            FundamentalValue("P/E", "Latest", 35.0),
        )
        assertEquals(listOf(YearMonth.of(2026, 6), YearMonth.of(2026, 9)), Financials.series(rows, FinMetric.REVENUE, FinPeriod.QUARTERLY).map { it.period })
        assertEquals(listOf(25.0, 25.0), Financials.series(rows, FinMetric.MARGIN, FinPeriod.QUARTERLY).map { it.value })
        assertEquals(8000.0, Financials.series(rows, FinMetric.PAT, FinPeriod.ANNUAL).single().value)
        assertTrue(Financials.series(rows, FinMetric.EPS, FinPeriod.QUARTERLY).isEmpty())
        assertEquals(120.5, Financials.series(rows, FinMetric.EPS, FinPeriod.ANNUAL).single().value)
        assertEquals(YearMonth.of(2026, 9), Financials.latestQuarter(rows))
    }

    @Test fun shareholdingLatestWithChange() {
        val p = Shareholding.PREFIX
        val rows = listOf(
            FundamentalValue("${p}Promoters (%)", "2026-09", 71.64), FundamentalValue("${p}Promoters (%)", "2026-06", 71.64),
            FundamentalValue("${p}Foreign institutions (FII) (%)", "2026-09", 12.1), FundamentalValue("${p}Foreign institutions (FII) (%)", "2026-06", 11.6),
        )
        val (q, items) = Shareholding.latest(rows)!!
        assertEquals(YearMonth.of(2026, 9), q)
        assertEquals("Promoters", items[0].first)
        assertEquals(0.5, items[1].third!!, 1e-9)
        assertNull(Shareholding.latest(emptyList()))
    }

    @Test fun parsesFullStatementAndShareHoldings() {
        val fs = """{"status":"success","data":{"type":"consolidated","time_period":"yearly","units_in":"crore","income_statement":[],
            "full_statement":[{"particular":"EPS - Basic","history":[{"period":"Mar 2026","value":120.5},{"period":"Mar 2025","value":"110.25"}]},
            {"particular":"Tax","history":[{"period":"Mar 2026","value":2000}]}]}}"""
        val eps = UpstoxParser.fullStatement(fs).filter { it.category == "EPS - Basic" }
        assertEquals(listOf(120.5, 110.25), eps.map { it.value })
        val sh = """{"status":"success","data":[{"category":"promoters","history":[{"period":"Sep 2026","value":71.64}]},
            {"category":"fii","history":[{"period":"Sep 2026","value":12.1}]}]}"""
        val h = UpstoxParser.shareHoldings(sh)
        assertEquals(listOf("promoters", "fii"), h.map { it.category })
        assertEquals("Foreign institutions (FII)", Shareholding.label("fii"))
    }
}
