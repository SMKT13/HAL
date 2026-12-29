package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.accounting.AccountingEngine
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LegsTest {
    private val dec = LocalDate.of(2026, 12, 29)
    private val jan = LocalDate.of(2027, 1, 28)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, dec, lotSize = 150)
    private val futJan = Instrument("HAL", InstrumentType.FUTURE, jan, lotSize = 150)
    private val put = Instrument("HAL", InstrumentType.PUT, dec, Paise.of("4800"), 150)
    private val d1 = LocalDate.of(2026, 12, 1)
    private fun p(r: String) = Paise.of(r)
    private fun t(id: Long, i: Instrument, side: Side, q: Int, px: String, d: LocalDate = d1, ch: String = "0") =
        Transaction(id, i, side, q, p(px), d, p(ch))

    @Test fun futuresLegMtmAndDelta() {
        val pos = AccountingEngine().process(listOf(t(1, fut, Side.BUY, 300, "5000"))).openPositions.single()
        val v = LegView.of(pos, p("5050"), setOf("MANUAL"), p("5050"), null, d1)
        assertEquals(p("5000"), v.entry); assertEquals(p("15000"), v.mtm)      // 50 × 300
        assertEquals(1.0, v.mtmPct!!, 1e-9)                                    // 15,000 / 15,00,000
        assertEquals(300.0, v.delta!!, 1e-9)
    }

    @Test fun optionDeltaFromBlack76AndUnavailableWithoutIv() {
        val pos = AccountingEngine().process(listOf(t(1, put, Side.BUY, 150, "60"))).openPositions.single()
        val atm = LegView.of(pos, p("80"), setOf("MANUAL"), p("4800"), 0.30, d1)
        // At the money: put delta ≈ −(N(d1)) with d1 = 0.5 σ √T ≈ 0.047 → about −0.48 per unit.
        assertTrue(atm.unitDelta!! in -0.50..-0.46, "${atm.unitDelta}")
        assertEquals(atm.unitDelta!! * 150, atm.delta!!, 1e-9)
        assertTrue(atm.deltaFormula.startsWith("Black-76"))
        val noIv = LegView.of(pos, p("80"), setOf("MANUAL"), p("4800"), null, d1)
        assertNull(noIv.delta); assertTrue(noIv.deltaFormula.startsWith("Unavailable"))
    }

    /** Review 2026-12-29: on expiry day the time left was counted as zero, so delta jumped to 0 or 1 while still trading. */
    @Test fun anOptionStillHasTimeLeftOnExpiryDay() {
        val pos = AccountingEngine().process(listOf(t(1, put, Side.BUY, 150, "60"))).openPositions.single()
        val v = LegView.of(pos, p("20"), setOf("MANUAL"), p("4800"), 0.30, dec)
        assertTrue(v.unitDelta!! in -0.55..-0.45, "${v.unitDelta}")
        assertTrue(v.theta!! < 0, "${v.theta}")
    }

    @Test fun realisedLedgerSeparatesPartialSquareOffAndRollover() {
        val d2 = d1.plusDays(1); val d3 = d1.plusDays(2)
        val txns = listOf(
            t(1, fut, Side.BUY, 300, "5000"),
            t(2, fut, Side.SELL, 150, "5100", d2, ch = "40"),   // partial exit: +15,000 gross
            t(3, fut, Side.SELL, 150, "5050", d3, ch = "40"),   // closes Dec …
            t(4, futJan, Side.BUY, 150, "5090", d3),            // … and opens Jan the same day: a rollover
        )
        val rows = RealisedLedger.of(txns, CostMethod.FIFO)
        assertEquals(listOf(RealisedKind.ROLLOVER, RealisedKind.PARTIAL), rows.map { it.kind })
        val partial = rows.single { it.kind == RealisedKind.PARTIAL }
        assertEquals(p("15000"), partial.gross); assertEquals(partial.gross - partial.charges, partial.net)
        assertEquals(p("7500"), rows.single { it.kind == RealisedKind.ROLLOVER }.gross)
    }

    @Test fun fullCloseIsSquareOff() {
        val rows = RealisedLedger.of(listOf(t(1, fut, Side.BUY, 150, "5000"), t(2, fut, Side.SELL, 150, "4950", d1.plusDays(1))), CostMethod.FIFO)
        assertEquals(RealisedKind.SQUARE_OFF, rows.single().kind); assertEquals(p("-7500"), rows.single().gross)
    }

    /** Review 2026-12-17, finding 8: a sell larger than the long position was labelled "Partial exit". */
    @Test fun aCloseThatFlipsThePositionIsAReversal() {
        val rows = RealisedLedger.of(listOf(t(1, fut, Side.BUY, 150, "5000"), t(2, fut, Side.SELL, 300, "5100", d1.plusDays(1))), CostMethod.FIFO)
        assertEquals(RealisedKind.REVERSAL, rows.single().kind)
        assertEquals(150, rows.single().qty)
        val partial = RealisedLedger.of(listOf(t(1, fut, Side.BUY, 300, "5000"), t(2, fut, Side.SELL, 150, "5100", d1.plusDays(1))), CostMethod.FIFO)
        assertEquals(RealisedKind.PARTIAL, partial.single().kind)
    }

    /** Review 2026-12-17, finding 10: the realised list reuses the summary's ledger and gives the same rows. */
    @Test fun realisedRowsFromTheSummaryLedgerMatchAFreshReplay() {
        val txns = listOf(t(1, fut, Side.BUY, 300, "5000"), t(2, fut, Side.SELL, 450, "5100", d1.plusDays(1), ch = "40"),
            t(3, fut, Side.BUY, 150, "5050", d1.plusDays(2), ch = "20"))
        val summary = `in`.smkt.vimana.core.accounting.PortfolioSummary.compute(txns, emptyList(), CostMethod.FIFO, emptyMap(),
            today = d1.plusDays(5))
        assertEquals(RealisedLedger.of(txns, CostMethod.FIFO), RealisedLedger.of(txns, summary.ledger!!))
    }

    @Test fun alertsTriggerOnTheirSideAndOrphansAreFlagged() {
        val below = LegAlert(1, fut.key, "HAL:EQUITY", above = false, level = p("4900"), legQtyAtCreate = 300)
        val above = LegAlert(2, fut.key, "HAL:EQUITY", above = true, level = p("5200"), legQtyAtCreate = 300)
        assertEquals(listOf(1L), LegAlerts.triggered(listOf(below, above), mapOf("HAL:EQUITY" to p("4890"))).map { it.id })
        assertEquals(emptyList(), LegAlerts.triggered(listOf(below), emptyMap()).map { it.id }) // no price, no alert
        assertEquals(mapOf(1L to "Leg changed from 300 to 150", 2L to "Leg changed from 300 to 150"), LegAlerts.orphans(listOf(below, above), mapOf(fut.key to 150)))
        assertEquals(mapOf(1L to "Leg closed"), LegAlerts.orphans(listOf(below), emptyMap()))
        assertEquals(emptyMap(), LegAlerts.orphans(listOf(below), mapOf(fut.key to 300)))
    }
}
