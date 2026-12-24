package `in`.smkt.vimana.core.accounting

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import java.time.LocalDate
import `in`.smkt.vimana.core.Fixtures.D1
import `in`.smkt.vimana.core.Fixtures.EXPIRY
import `in`.smkt.vimana.core.Fixtures.FUT
import `in`.smkt.vimana.core.Fixtures.call
import `in`.smkt.vimana.core.Fixtures.p
import `in`.smkt.vimana.core.Fixtures.put
import `in`.smkt.vimana.core.money.Paise
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccountingEngineTest {
    private fun t(id: Long, side: Side, qty: Int, price: String, day: Long = 0, charges: String = "0", inst: `in`.smkt.vimana.core.market.Instrument = FUT) =
        Transaction(id, inst, side, qty, p(price), D1.plusDays(day), p(charges))

    @Test fun fifoPartialClose() {
        val l = AccountingEngine(CostMethod.FIFO).process(listOf(
            t(1, Side.BUY, 150, "100"), t(2, Side.BUY, 150, "110", 1), t(3, Side.SELL, 200, "120", 2),
        ))
        val pos = l.positions.getValue(FUT.key)
        // 150 @100 -> +3000; 50 @110 -> +500
        assertEquals(p("3500"), pos.realisedGross)
        assertEquals(100, pos.netQty)
        assertEquals(p("11000"), pos.openCost)
        assertEquals(2, l.matches.size)
        assertEquals(Paise.ZERO, l.reconciliationDifference())
    }

    @Test fun weightedAverageClose() {
        val l = AccountingEngine(CostMethod.WEIGHTED_AVERAGE).process(listOf(
            t(1, Side.BUY, 150, "100"), t(2, Side.BUY, 150, "110", 1), t(3, Side.SELL, 200, "120", 2),
        ))
        val pos = l.positions.getValue(FUT.key)
        // avg 105: 200 * 15 = 3000
        assertEquals(p("3000"), pos.realisedGross)
        assertEquals(100, pos.netQty)
        assertEquals(105.0, pos.avgPriceRupees)
        assertEquals(Paise.ZERO, l.reconciliationDifference())
    }

    @Test fun weightedAverageRoundingReconciles() {
        val l = AccountingEngine(CostMethod.WEIGHTED_AVERAGE).process(listOf(
            t(1, Side.BUY, 1, "100.01"), t(2, Side.BUY, 2, "100.00", 1), t(3, Side.SELL, 1, "101", 2), t(4, Side.SELL, 2, "99", 3),
        ))
        assertEquals(0, l.positions.getValue(FUT.key).netQty)
        assertEquals(Paise.ZERO, l.reconciliationDifference())
        // total = 101 + 198 - 300.01 = -1.01
        assertEquals(p("-1.01"), l.tradeRealisedNet)
    }

    @Test fun multipleEntriesAndExits() {
        val l = AccountingEngine().process(listOf(
            t(1, Side.BUY, 150, "200"), t(2, Side.SELL, 50, "210", 1), t(3, Side.BUY, 150, "190", 2),
            t(4, Side.SELL, 100, "195", 3), t(5, Side.SELL, 150, "205", 4),
        ))
        val pos = l.positions.getValue(FUT.key)
        // 50*(10) + 100*(-5) + 150*(205-190)=500-500+2250
        assertEquals(p("2250"), pos.realisedGross)
        assertEquals(0, pos.netQty)
        assertTrue(!pos.isOpen)
    }

    @Test fun reversalOpensShort() {
        val l = AccountingEngine().process(listOf(t(1, Side.BUY, 150, "100"), t(2, Side.SELL, 300, "90", 1)))
        val pos = l.positions.getValue(FUT.key)
        assertEquals(p("-1500"), pos.realisedGross)
        assertEquals(-150, pos.netQty)
        assertEquals(p("13500"), pos.openCost)
        assertEquals(p("1500"), pos.unrealisedGross(p("80")))
        assertEquals(Paise.ZERO, l.reconciliationDifference())
    }

    @Test fun shortFuturesPnl() {
        val l = AccountingEngine().process(listOf(t(1, Side.SELL, 150, "5000"), t(2, Side.BUY, 150, "4900", 1)))
        assertEquals(p("15000"), l.tradeRealisedNet)
    }

    @Test fun chargesAllocatedAcrossPartialCloses() {
        val l = AccountingEngine().process(listOf(t(1, Side.BUY, 300, "100", charges = "30"), t(2, Side.SELL, 100, "110", 1, charges = "12")))
        val pos = l.positions.getValue(FUT.key)
        assertEquals(p("1000"), pos.realisedGross)
        assertEquals(p("22"), pos.realisedCharges) // 10 opening share + 12 closing
        assertEquals(p("20"), pos.openCharges)
        assertEquals(p("978"), pos.realisedNet)
        assertEquals(Paise.ZERO, l.reconciliationDifference())
    }

    @Test fun longOptionsPnl() {
        val c = call("5000")
        val l = AccountingEngine().process(listOf(t(1, Side.BUY, 150, "50", inst = c), t(2, Side.SELL, 150, "80.5", 1, inst = c)))
        assertEquals(p("4575"), l.tradeRealisedNet)
    }

    @Test fun shortPutExpiresWorthless() {
        val pt = put("4400")
        val e = AccountingEngine()
        val l1 = e.process(listOf(t(1, Side.SELL, 150, "20", inst = pt)))
        val settle = AccountingEngine.expirySettlement(l1.positions.getValue(pt.key), p("4800"), 2)
        assertEquals(Side.BUY, settle.side)
        assertEquals(Paise.ZERO, settle.price)
        assertEquals(EXPIRY, settle.date)
        val l2 = e.process(listOf(t(1, Side.SELL, 150, "20", inst = pt), settle))
        assertEquals(p("3000"), l2.tradeRealisedNet)
        assertTrue(l2.openPositions.isEmpty())
        assertTrue(l2.issues.isEmpty())
    }

    @Test fun longPutExpiresInTheMoney() {
        val pt = put("4400")
        val buy = t(1, Side.BUY, 300, "29.45", inst = pt)
        val e = AccountingEngine()
        val settle = AccountingEngine.expirySettlement(e.process(listOf(buy)).positions.getValue(pt.key), p("4300"), 2)
        assertEquals(p("100"), settle.price)
        assertEquals(p("21165"), e.process(listOf(buy, settle)).tradeRealisedNet) // (100-29.45)*300
    }

    @Test fun futuresSettleAtFinalPrice() {
        val buy = t(1, Side.BUY, 150, "4900")
        val e = AccountingEngine()
        val s = AccountingEngine.expirySettlement(e.process(listOf(buy)).positions.getValue(FUT.key), p("4950.5"), 2)
        assertEquals(p("7575"), e.process(listOf(buy, s)).tradeRealisedNet)
    }

    @Test fun deterministicRegardlessOfInputOrder() {
        val txns = listOf(t(1, Side.BUY, 150, "100"), t(2, Side.BUY, 150, "110", 1), t(3, Side.SELL, 200, "120", 2))
        val a = AccountingEngine().process(txns)
        val b = AccountingEngine().process(txns.reversed())
        assertEquals(a.positions, b.positions)
        assertEquals(a.matches, b.matches)
    }

    @Test fun flagsDuplicateIdsAndTradesAfterExpiry() {
        val l = AccountingEngine().process(listOf(t(1, Side.BUY, 150, "100"), t(1, Side.SELL, 150, "100", 1),
            Transaction(5, FUT, Side.BUY, 150, p("100"), EXPIRY.plusDays(1))))
        assertTrue(l.issues.any { it.message.contains("Duplicate") })
        assertTrue(l.issues.any { it.message.contains("after instrument expiry") })
    }

    @Test fun todayPnl() {
        val txns = listOf(t(1, Side.BUY, 150, "100"), t(2, Side.BUY, 150, "104", 5))
        val today = D1.plusDays(5)
        val s = PortfolioSummary.compute(txns, emptyList(), CostMethod.FIFO,
            prices = mapOf(FUT.key to p("106")), previousCloses = mapOf(FUT.key to p("102")), today = today)
        // Held lot: 106-102 = 4*150=600; today's lot: 106-104 = 2*150 = 300
        assertEquals(p("900"), s.todayPnl)
    }

    @Test fun todayPnlUnavailableWithoutPreviousClose() {
        val s = PortfolioSummary.compute(listOf(t(1, Side.BUY, 150, "100")), emptyList(), CostMethod.FIFO,
            prices = mapOf(FUT.key to p("106")), today = D1.plusDays(5))
        assertEquals(null, s.todayPnl)
    }

    @Test fun missingPriceLeavesOpenPnlUnavailable() {
        val s = PortfolioSummary.compute(listOf(t(1, Side.BUY, 150, "100")), emptyList(), CostMethod.FIFO, prices = emptyMap())
        assertEquals(null, s.openPnl)
        assertEquals(null, s.lifetimeNet)
        assertEquals(listOf(FUT.key), s.unpricedInstruments)
    }

    /** Review 2026-12-24: an expired contract kept adding its last day's move to Today's P&L until it was settled. */
    @Test fun todayPnlLeavesOutTheLastMoveOfAnExpiredContract() {
        val expiry = LocalDate.of(2026, 12, 29)
        val old = Instrument("HAL", InstrumentType.PUT, expiry, p("4400"), 150)
        val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2027, 2, 23), null, 150)
        val txns = listOf(
            Transaction(1, old, Side.BUY, 300, p("29.45"), LocalDate.of(2026, 12, 10)),
            Transaction(2, fut, Side.BUY, 300, p("5760.75"), LocalDate.of(2026, 12, 10)),
        )
        val last = mapOf(old.key to p("0.05"), fut.key to p("5600"))
        val previous = mapOf(old.key to p("1.05"), fut.key to p("5550"))
        fun on(day: LocalDate) = PortfolioSummary.compute(txns, emptyList(), CostMethod.FIFO, last, previous, day)
        assertEquals(p("14700"), on(expiry).todayPnl, "expiry day still counts the put")
        assertEquals(p("15000"), on(expiry.plusDays(1)).todayPnl)
        assertEquals(on(expiry).openPnl, on(expiry.plusDays(1)).openPnl)
    }
}
