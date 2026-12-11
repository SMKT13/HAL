package `in`.smkt.vimana.core.accounting

import `in`.smkt.vimana.core.Fixtures.D1
import `in`.smkt.vimana.core.Fixtures.FUT
import `in`.smkt.vimana.core.Fixtures.p
import `in`.smkt.vimana.core.money.Paise
import kotlin.test.Test
import kotlin.test.assertEquals

class CycleAndOrderTest {
    private fun t(id: Long, side: Side, qty: Int, price: String, day: Long, seq: Long = id) =
        Transaction(id, FUT, side, qty, p(price), D1.plusDays(day), sequence = seq)

    // Cycle 1: 1,2 (closed). Cycle 2: 3,4 (closed). Open cycle: 5,6 (6 is a partial close), 7.
    private val history = listOf(
        t(1, Side.BUY, 150, "100", 0), t(2, Side.SELL, 150, "110", 1),
        t(3, Side.BUY, 300, "105", 2), t(4, Side.SELL, 300, "100", 3),
        t(5, Side.BUY, 300, "102", 4), t(6, Side.SELL, 150, "108", 5), t(7, Side.BUY, 150, "103", 6),
    )

    @Test fun currentCycleExcludesCompletedCycles() {
        val c = AccountingEngine.currentCycle(history)
        assertEquals(listOf(5L, 6L, 7L), c.tradeIds)
        assertEquals(listOf(6L), c.realising)
        assertEquals(300L, c.netQty)
    }

    @Test fun cycleWithoutPartialClosesHasNoRealisingTrades() {
        val c = AccountingEngine.currentCycle(history.take(5))
        assertEquals(listOf(5L), c.tradeIds)
        assertEquals(emptyList(), c.realising)
    }

    @Test fun reversalStartsNewCycleAndIsRealising() {
        // Long 150, then sell 300: closes the long and opens a short 150 with the same trade.
        val c = AccountingEngine.currentCycle(listOf(t(1, Side.BUY, 150, "100", 0), t(2, Side.SELL, 300, "110", 1)))
        assertEquals(listOf(2L), c.tradeIds)
        assertEquals(listOf(2L), c.realising)
        assertEquals(-150L, c.netQty)
    }

    @Test fun flatContractHasEmptyCycle() {
        val c = AccountingEngine.currentCycle(history.take(4))
        assertEquals(emptyList(), c.tradeIds)
    }

    @Test fun removingOpenCycleKeepsCompletedRealisedPnl() {
        val engine = AccountingEngine()
        val before = engine.process(history.take(4)).lifetimeRealised
        val cycle = AccountingEngine.currentCycle(history).tradeIds.toSet()
        val after = engine.process(history.filter { it.id !in cycle }).lifetimeRealised
        assertEquals(before, after)
        assertEquals(Paise.ZERO, after) // +1,500 then -1,500
    }

    @Test fun correctedTradeKeepsItsSameDayPlace() {
        // Same day: open (id 1) then close (id 2). The open is corrected later and gets id 3,
        // but keeps sequence 1, so it is still replayed before the close.
        val close = t(2, Side.SELL, 150, "110", 0)
        val corrected = t(3, Side.BUY, 150, "101", 0, seq = 1)
        val ledger = AccountingEngine().process(listOf(close, corrected))
        assertEquals(1, ledger.matches.size)
        assertEquals(true, ledger.matches[0].wasLong)
        assertEquals(3L, ledger.matches[0].openTxnId)
        assertEquals(p("1350"), ledger.lifetimeRealised)
        // Without the inherited sequence the close would replay first and open a short.
        val wrong = AccountingEngine().process(listOf(close, t(3, Side.BUY, 150, "101", 0)))
        assertEquals(false, wrong.matches[0].wasLong)
    }
}
