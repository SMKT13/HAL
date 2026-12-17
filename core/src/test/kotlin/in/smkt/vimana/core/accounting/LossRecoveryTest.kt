package `in`.smkt.vimana.core.accounting

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LossRecoveryTest {
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), null, 150)
    private fun p(r: String) = Paise.of(r)
    private val start = LocalDate.of(2026, 9, 1)
    private val today = LocalDate.of(2026, 12, 11)
    private val carried = RealisedAdjustment(1, start, p("-100000"), "${LossRecovery.CARRIED_FORWARD}: up to Aug 2026")

    private fun summary(txns: List<Transaction>, adj: List<RealisedAdjustment>, prices: Map<String, Paise> = emptyMap()) =
        PortfolioSummary.compute(txns, adj, CostMethod.FIFO, prices)

    @Test fun pricedOpenPnlCoversOnlyPricedPositionsAndLeavesOpenPnlNull() {
        val put = Instrument("HAL", InstrumentType.PUT, LocalDate.of(2026, 12, 29), p("4400"), 150)
        val s = summary(listOf(
            Transaction(1, fut, Side.BUY, 150, p("5000"), start, p("20")),
            Transaction(2, put, Side.BUY, 150, p("30"), start, p("20")),
        ), emptyList(), mapOf(fut.key to p("4900")))
        assertNull(s.openPnl)
        assertNull(s.lifetimeNet)
        assertEquals(p("-15000"), s.pricedOpenPnl)
        assertEquals(1, s.pricedCount)
        assertEquals(2, s.valuations.size)
    }

    @Test fun realisedEventsMatchLifetimeRealised() {
        val s = summary(listOf(
            Transaction(1, fut, Side.BUY, 150, p("100"), start.plusDays(5), p("20")),
            Transaction(2, fut, Side.SELL, 150, p("140"), start.plusDays(9), p("20")),
        ), listOf(carried))
        assertEquals(s.lifetimeRealised.value, s.realisedEvents.sumOf { it.amount.value })
    }

    @Test fun progressRemainingAndMonthly() {
        // Oct: +6000 - 40 charges; Nov: -1500 - 40; starting loss 1,00,000.
        val s = summary(listOf(
            Transaction(1, fut, Side.BUY, 150, p("100"), LocalDate.of(2026, 10, 3), p("20")),
            Transaction(2, fut, Side.SELL, 150, p("140"), LocalDate.of(2026, 10, 9), p("20")),
            Transaction(3, fut, Side.BUY, 150, p("140"), LocalDate.of(2026, 11, 3), p("20")),
            Transaction(4, fut, Side.SELL, 150, p("130"), LocalDate.of(2026, 11, 9), p("20")),
        ), listOf(carried))
        val r = LossRecovery.compute(s, today)
        assertEquals(p("100000"), r.startingLoss)
        assertEquals(p("4420"), r.recoveredSoFar)
        assertEquals(p("95580"), r.remainingRealised)
        assertEquals(0.0442, r.progress!!, 1e-9)
        assertEquals(listOf(YearMonth.of(2026, 9), YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12)), r.monthly.map { it.first })
        assertEquals(p("5960"), r.monthly[1].second)
        assertEquals(p("-1540"), r.monthly[2].second)
        assertEquals(p("1105"), r.averageMonthly) // 4420 / 4
        assertEquals(87, r.monthsAtAverage) // ceil(95580 / 1105)
        assertTrue(!r.goalReached)
    }

    @Test fun goalReachedWhenLifetimeNotNegative() {
        val s = summary(emptyList(), listOf(carried, RealisedAdjustment(2, start.plusDays(30), p("100000"), "Older broker statement")))
        val r = LossRecovery.compute(s, today)
        assertEquals(Paise.ZERO, r.remainingRealised)
        assertEquals(1.0, r.progress!!, 1e-9)
        assertTrue(r.goalReached)
        assertNull(r.monthsAtAverage)
    }

    @Test fun openPositionsCountedSeparately() {
        val s = summary(listOf(Transaction(1, fut, Side.BUY, 150, p("100"), start.plusDays(2))), listOf(carried), mapOf(fut.key to p("200")))
        val r = LossRecovery.compute(s, today)
        assertEquals(p("100000"), r.remainingRealised)
        assertEquals(p("85000"), r.remainingIncludingOpen) // open +15,000
    }

    @Test fun noStartingLossMeansNoProgressFigure() {
        val r = LossRecovery.compute(summary(emptyList(), emptyList()), today)
        assertNull(r.progress)
        assertTrue(!r.goalReached)
    }

    /** Review 2026-12-17, finding 1: trades dated before the start made start − recovered ≠ remaining. */
    @Test fun tradesBeforeTheStartDateAreAddedToTheStartingLossSoTheFiguresReconcile() {
        val s = summary(listOf(
            Transaction(1, fut, Side.BUY, 150, p("4000"), start.minusDays(20)),
            Transaction(2, fut, Side.SELL, 150, p("3900"), start.minusDays(19)), // -15,000 before the start
            Transaction(3, fut, Side.BUY, 150, p("3900"), start.plusDays(5)),
            Transaction(4, fut, Side.SELL, 150, p("3940"), start.plusDays(6)), // +6,000 after
        ), listOf(carried))
        val r = LossRecovery.compute(s, today)
        assertEquals(p("100000"), r.carriedForward)
        assertEquals(p("-15000"), r.beforeStart)
        assertEquals(p("115000"), r.startingLoss)
        assertEquals(p("6000"), r.recoveredSoFar)
        assertEquals(p("109000"), r.remainingRealised)
        assertEquals(r.startingLoss - r.recoveredSoFar, r.remainingRealised)
        assertEquals(6000.0 / 115000, r.progress!!, 1e-9)
    }

    @Test fun profitBeforeTheStartDateReducesTheStartingLoss() {
        val s = summary(listOf(
            Transaction(1, fut, Side.BUY, 150, p("4000"), start.minusDays(20)),
            Transaction(2, fut, Side.SELL, 150, p("4100"), start.minusDays(19)), // +15,000 before
        ), listOf(carried))
        val r = LossRecovery.compute(s, today)
        assertEquals(p("85000"), r.startingLoss)
        assertEquals(Paise.ZERO, r.recoveredSoFar)
        assertEquals(p("85000"), r.remainingRealised)
    }
}
