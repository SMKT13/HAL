package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.PortfolioSummary
import `in`.smkt.vimana.core.accounting.RealisedAdjustment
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

/** Importing a history that overlaps what is already recorded must never count a trade or a loss twice. All trades are made up. */
class ImportCheckTest {
    private fun p(s: String) = Paise.of(s)
    private val start = LocalDate.of(2026, 6, 1)
    private val today = LocalDate.of(2026, 8, 1)
    private val header = "date,type,expiry,strike,side,quantity,price,charges,lot_size,ref\n"

    /** March: 150 x (100 - 120) = -3,000 less 40 = -3,040. July: 150 x (130 - 120) = +1,500 less 40 = +1,460. */
    private val history = CsvImport.parse(header +
        "2026-03-02,FUT,2026-03-30,,BUY,150,120,20,150,a1\n" +
        "2026-03-10,FUT,2026-03-30,,SELL,150,100,20,150,a2\n" +
        "2026-07-02,FUT,2026-07-28,,BUY,150,120,20,150,b1\n" +
        "2026-07-10,FUT,2026-07-28,,SELL,150,130,20,150,b2\n")
    private val july = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 7, 28), null, 150)
    private val carried = RealisedAdjustment(1, start, p("-100000"), LossRecovery.CARRIED_FORWARD)

    private fun plan(file: CsvImport.Result, book: RecordedBook, choices: Map<String, OverlapChoice> = emptyMap()) =
        ImportCheck.plan(file, book, CostMethod.FIFO, choices)

    private fun typed(id: Long, i: Instrument, side: Side, qty: Int, price: String, d: LocalDate) =
        RecordedTrade(Transaction(id, i, side, qty, p(price), d, p("20")), null)

    @Test fun anEmptyBookTakesEverything() {
        val r = plan(history, RecordedBook(emptyList()))
        assertEquals(4, r.rows.size)
        assertEquals(p("-1500"), r.effect.gross)
        assertEquals(p("80"), r.effect.charges)
        assertEquals(p("-1580"), r.effect.net)
        assertEquals(2, r.effect.closedTrades)
        assertEquals(LocalDate.of(2026, 3, 2) to LocalDate.of(2026, 7, 10), r.effect.firstDate to r.effect.lastDate)
        assertTrue(r.effect.stillOpen.isEmpty() && r.overlaps.isEmpty() && r.replacedIds.isEmpty())
        assertNull(r.loss)
    }

    @Test fun aLossFigureThatCoversTheTradesMovesByWhatTheyLostBeforeItsDate() {
        val loss = plan(history, RecordedBook(emptyList(), listOf(carried))).loss!!
        assertEquals(p("100000"), loss.current)
        assertEquals(p("-3040"), loss.change) // July is after the figure's date, so it is not in it
        assertEquals(p("96960"), loss.ifIncluded)
        // Checked against the recovery figures themselves: the starting loss does not move, July counts as recovered.
        val txns = history.rows.mapIndexed { i, r -> r.transaction.copy(id = i + 1L, sequence = i + 1L) }
        val s = PortfolioSummary.compute(txns, listOf(carried.copy(amount = -loss.ifIncluded)), CostMethod.FIFO, emptyMap())
        val r = LossRecovery.compute(s, today)
        assertEquals(p("100000"), r.startingLoss)
        assertEquals(p("1460"), r.recoveredSoFar)
        assertEquals(p("98540"), r.remainingRealised)
    }

    @Test fun aLossFigureSmallerThanTheTradesStillReconciles() {
        val small = carried.copy(amount = p("-2000"))
        val loss = plan(history, RecordedBook(emptyList(), listOf(small))).loss!!
        assertEquals(p("-1040"), loss.ifIncluded) // the rest of the history made 1,040
        val txns = history.rows.mapIndexed { i, r -> r.transaction.copy(id = i + 1L, sequence = i + 1L) }
        val r = LossRecovery.compute(PortfolioSummary.compute(txns, listOf(small.copy(amount = -loss.ifIncluded)), CostMethod.FIFO, emptyMap()), today)
        assertEquals(p("2000"), r.startingLoss)
        assertEquals(p("540"), r.remainingRealised)
    }

    @Test fun nothingBeforeTheLossDateMeansNoQuestion() {
        val late = CsvImport.Result(history.rows.drop(2), emptyList())
        assertNull(plan(late, RecordedBook(emptyList(), listOf(carried))).loss)
    }

    @Test fun aTypedTradeOnTheSameDayIsKeptAndTheFilesCopyLeftOut() {
        val book = RecordedBook(listOf(
            typed(7, july, Side.BUY, 150, "120", LocalDate.of(2026, 7, 2)), typed(8, july, Side.SELL, 150, "130", LocalDate.of(2026, 7, 10))))
        val r = plan(history, book)
        val o = r.overlaps.single()
        assertEquals(OverlapChoice.KEEP_MINE, o.choice)
        assertEquals(ContractTrades(2, p("1460"), 0), o.mine)
        assertEquals(o.mine, o.file)
        assertEquals(listOf("a1", "a2"), r.rows.map { it.ref })
        assertEquals(2, r.leftOut)
        assertEquals(p("-3040"), r.effect.net)
        assertEquals(p("1460"), r.effect.lifetimeBefore)
        assertEquals(p("-1580"), r.effect.lifetimeAfter) // each trade once
    }

    @Test fun usingTheFilesTradesTakesMineOut() {
        // Only the entry was typed in, on the wrong day: the file has the whole trade, so it is still offered as the same one.
        val book = RecordedBook(listOf(typed(7, july, Side.BUY, 150, "121", LocalDate.of(2026, 7, 3))))
        val kept = plan(history, book)
        assertEquals(OverlapChoice.KEEP_MINE, kept.overlaps.single().choice)
        assertEquals(150, kept.overlaps.single().mine.openQty)
        val r = plan(history, book, mapOf(july.key to OverlapChoice.USE_FILE))
        assertEquals(listOf(7L), r.replacedIds)
        assertEquals(4, r.rows.size)
        assertEquals(p("-1580"), r.effect.lifetimeAfter)
        assertTrue(r.effect.stillOpen.isEmpty())
    }

    @Test fun aLaterExitFromAPositionHeldIsAddedToIt() {
        val exit = CsvImport.parse(header + "2026-07-10,FUT,2026-07-28,,SELL,150,130,20,150,x\n")
        val r = plan(exit, RecordedBook(listOf(typed(7, july, Side.BUY, 300, "120", LocalDate.of(2026, 7, 2)))))
        assertEquals(OverlapChoice.ADD_BOTH, r.overlaps.single().choice)
        assertEquals(1, r.rows.size)
        assertEquals(listOf(july.label to 150), r.effect.stillOpen)
    }

    @Test fun importingTheSameFileAgainAddsNothingAndAsksNothing() {
        val stored = history.rows.mapIndexed { i, r -> RecordedTrade(r.transaction.copy(id = i + 1L), r.ref) }
        val r = plan(history, RecordedBook(stored, listOf(carried)))
        assertEquals(0, r.rows.size)
        assertEquals(4, r.alreadyImported)
        assertTrue(r.overlaps.isEmpty())
        assertNull(r.loss)
        assertEquals(Paise.ZERO, r.effect.net)
    }

    @Test fun aFileWithNewRowsForAContractImportedBeforeTakesOutOnlyTypedTrades() {
        // b1 came from this file earlier; the owner typed the exit. The file now has the exit too.
        val book = RecordedBook(listOf(RecordedTrade(history.rows[2].transaction.copy(id = 1), "b1"),
            typed(2, july, Side.SELL, 150, "130", LocalDate.of(2026, 7, 10))))
        val r = plan(CsvImport.Result(history.rows.drop(2), emptyList()), book, mapOf(july.key to OverlapChoice.USE_FILE))
        assertEquals(1, r.alreadyImported)
        assertEquals(listOf("b2"), r.rows.map { it.ref })
        assertEquals(listOf(2L), r.replacedIds)
        assertEquals(Paise.ZERO, r.effect.net)
    }

    @Test fun removedTradesAndRepeatedReferencesAreLeftOut() {
        val r = plan(CsvImport.Result(history.rows + history.rows[0], emptyList()), RecordedBook(emptyList(), removedRefs = setOf("b1", "b2")))
        assertEquals(listOf("a1", "a2"), r.rows.map { it.ref })
        assertEquals(2, r.removedEarlier)
        assertEquals(1, r.alreadyImported)
    }

    @Test fun otherTypedEntriesAreCounted() {
        val r = plan(history, RecordedBook(emptyList(), listOf(carried, RealisedAdjustment(2, start, p("-500"), "Old broker"))))
        assertEquals(1, r.otherEntries)
    }
}
