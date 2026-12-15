package `in`.smkt.vimana.core.journal

import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.RealisedKind
import `in`.smkt.vimana.core.portfolio.RealisedLedger
import `in`.smkt.vimana.core.portfolio.RealisedRow
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JournalTest {
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private val d1 = LocalDate.of(2026, 12, 1)
    private fun t(id: Long, side: Side, px: String, d: LocalDate, ch: String = "0") =
        Transaction(id, fut, side, 150, Paise.of(px), d, Paise.of(ch))
    private fun row(id: Long, d: LocalDate, net: String) =
        RealisedRow(d, "HAL FUT", 150, true, Paise.of(net), Paise.ZERO, RealisedKind.SQUARE_OFF, id)

    @Test fun ledgerRowsCarryTheClosingTradeId() {
        val rows = RealisedLedger.of(listOf(t(1, Side.BUY, "5000", d1), t(2, Side.SELL, "4990", d1.plusDays(1))), CostMethod.FIFO)
        assertEquals(listOf(2L), rows.map { it.closeTxnId })
    }

    @Test fun monthGroupsByDayNetOfChargesAndCountsWinAndLossDays() {
        // Two round trips on 1 Dec (one win, one loss), one loss on 2 Dec, one in November that must be left out.
        val rows = RealisedLedger.of(listOf(
            t(1, Side.BUY, "5000", d1), t(2, Side.SELL, "5010", d1, ch = "100"),
            t(3, Side.BUY, "5000", d1), t(4, Side.SELL, "4998", d1, ch = "100"),
            t(5, Side.BUY, "5000", d1.plusDays(1)), t(6, Side.SELL, "4990", d1.plusDays(1)),
            t(7, Side.BUY, "5000", d1.minusDays(5)), t(8, Side.SELL, "5100", d1.minusDays(5)),
        ), CostMethod.FIFO)
        val m = Journal.month(rows, YearMonth.of(2026, 12))
        // 1 Dec: +1500 − 100 − 300 − 100 = +1000. 2 Dec: −1500.
        assertEquals(Paise.of("1000"), m.days.getValue(d1).net)
        assertEquals(2, m.days.getValue(d1).trades)
        assertEquals(Paise.of("-1500"), m.days.getValue(d1.plusDays(1)).net)
        assertEquals(Paise.of("-500"), m.net)
        assertEquals(Paise.of("200"), m.charges)
        assertEquals(1, m.winDays)
        assertEquals(1, m.lossDays)
        assertEquals(2, m.days.size)
    }

    @Test fun costByTagSortsWorstFirstAndSkipsGoodAndOrphanTags() {
        val rows = listOf(row(10, d1, "-3000"), row(11, d1, "-1000"), row(12, d1, "2000"))
        val tags = mapOf(
            10L to setOf(TradeTag.NO_STOP, TradeTag.OVERSIZED),
            11L to setOf(TradeTag.NO_STOP),
            12L to setOf(TradeTag.FOLLOWED_PLAN, TradeTag.LATE_EXIT),
            99L to setOf(TradeTag.REVENGE), // a voided trade: not in the ledger
        )
        val c = Journal.costByTag(rows, tags)
        assertEquals(listOf(TradeTag.NO_STOP, TradeTag.OVERSIZED, TradeTag.LATE_EXIT), c.map { it.tag })
        assertEquals(Paise.of("-4000"), c[0].net)
        assertEquals(2, c[0].trades)
        assertEquals(Paise.of("2000"), c[2].net)
        assertTrue(c.none { it.tag == TradeTag.FOLLOWED_PLAN || it.tag == TradeTag.REVENGE })
    }

    @Test fun tagNamesAreStable() {
        // Stored by name: renaming one would orphan saved tags.
        assertEquals(
            listOf("FOLLOWED_PLAN", "NO_STOP", "LATE_EXIT", "EARLY_EXIT", "FOMO", "OVERSIZED", "AVERAGED_LOSER", "REVENGE"),
            TradeTag.entries.map { it.name },
        )
        assertEquals(TradeTag.FOMO, TradeTag.of("FOMO"))
        assertEquals(null, TradeTag.of("UNKNOWN"))
    }
}
