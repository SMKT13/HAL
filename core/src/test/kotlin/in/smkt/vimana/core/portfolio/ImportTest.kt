package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import kotlin.test.*

class ImportTest {
    @Test fun aTradeDatedInTheFutureIsRefused() {
        val today = LocalDate.of(2026, 12, 23)
        fun draft(d: String) = TransactionDraft(d, "EQ", side = "BUY", quantity = "10", price = "5000").validate(today = today)
        assertEquals(listOf(TransactionDraft.FUTURE_DATE), (draft("2027-12-22") as TransactionDraft.Result.Invalid).errors)
        assertEquals(listOf(TransactionDraft.FUTURE_DATE), (draft("2026-12-24") as TransactionDraft.Result.Invalid).errors)
        assertEquals(today, (draft("2026-12-23") as TransactionDraft.Result.Ok).transaction.date)
        assertNull(TransactionDraft.pastDate("24-12-2026", today))
        assertEquals(today, TransactionDraft.pastDate("23-12-2026", today))
    }

    @Test fun validFuturesDraft() {
        val r = TransactionDraft("01-12-2026", "FUT", "hal", "2026-12-29", "", "buy", "300", "4927.35", "", "150").validate()
        val t = (r as TransactionDraft.Result.Ok).transaction
        assertEquals(InstrumentType.FUTURE, t.instrument.type)
        assertEquals("HAL", t.instrument.underlying)
        assertEquals(LocalDate.of(2026, 12, 1), t.date)
        assertEquals(Paise.of("4927.35"), t.price)
        assertEquals(Side.BUY, t.side)
    }

    @Test fun optionNeedsStrikeAndExpiry() {
        val r = TransactionDraft("2026-12-01", "PE", side = "BUY", quantity = "300", price = "29.45") .validate()
        val e = (r as TransactionDraft.Result.Invalid).errors
        assertTrue(e.any { "Expiry" in it })
        assertTrue(e.any { "Strike" in it })
    }

    @Test fun rejectsBadValues() {
        val e = (TransactionDraft("2026-13-01", "XYZ", side = "HOLD", quantity = "-5", price = "1.234").validate() as TransactionDraft.Result.Invalid).errors
        assertEquals(5, e.size)
    }

    @Test fun impossibleDatesAreRefusedNotMoved() {
        // Review 2026-12-18: "31-04-2026" was read as 30 April, so a typo saved a trade on a different day.
        listOf("31-04-2026", "31/04/2026", "29-02-2027", "30/02/2028", "2026-04-31").forEach { d ->
            assertNull(TransactionDraft.parseDate(d), d)
        }
        assertEquals(LocalDate.of(2026, 4, 30), TransactionDraft.parseDate("30-04-2026"))
        assertEquals(LocalDate.of(2028, 2, 29), TransactionDraft.parseDate("29/02/2028"))
        assertEquals(LocalDate.of(2026, 12, 1), TransactionDraft.parseDate("01-12-2026"))
        val e = (TransactionDraft("31-04-2026", "FUT", expiry = "2026-12-29", side = "BUY", quantity = "150", price = "100", lotSize = "150")
            .validate() as TransactionDraft.Result.Invalid).errors
        assertTrue(e.any { it.startsWith("Date must be") })
    }

    @Test fun rejectsPartialLots() {
        val r = TransactionDraft("2026-12-01", "FUT", expiry = "2026-12-29", side = "BUY", quantity = "200", price = "100", lotSize = "150").validate()
        assertTrue((r as TransactionDraft.Result.Invalid).errors.single().contains("lots"))
    }

    @Test fun csvImportWithQuotesAndErrors() {
        val csv = """
            Date,Type,Expiry,Strike,Side,Quantity,Price,Charges,Lot Size,Notes,Ref
            2026-12-01,FUT,2026-12-29,,BUY,300,4927.35,40.50,150,"Entry, breakout",UPX-1
            2026-12-01,PE,2026-12-29,4400,BUY,300,29.45,20,150,Hedge,
            2026-12-02,PE,2026-12-29,,BUY,300,29.45,20,150,missing strike,
        """.trimIndent()
        val r = CsvImport.parse(csv)
        assertEquals(2, r.rows.size)
        assertEquals("UPX-1", r.rows[0].ref)
        assertEquals("Entry, breakout", r.rows[0].transaction.notes)
        assertEquals(Paise.of("40.50"), r.rows[0].transaction.charges)
        assertTrue(r.rows[1].ref.startsWith("row:"))
        assertEquals(listOf(4), r.errors.map { it.line })
    }

    @Test fun reimportGivesSameRefs() {
        val csv = "date,type,expiry,side,quantity,price\n2026-12-01,FUT,2026-12-29,BUY,150,100\n2026-12-01,FUT,2026-12-29,BUY,150,100\n"
        val a = CsvImport.parse(csv).rows.map { it.ref }
        val b = CsvImport.parse(csv).rows.map { it.ref }
        assertEquals(a, b)
        assertEquals(2, a.toSet().size, "identical fills in one file stay distinct")
    }

    @Test fun missingColumns() {
        val r = CsvImport.parse("date,side\n2026-12-01,BUY")
        assertTrue(r.rows.isEmpty())
        assertTrue(r.errors.single().messages.single().contains("type"))
    }

    @Test fun templateParses() {
        val r = CsvImport.parse(CsvImport.TEMPLATE)
        assertEquals(1, r.rows.size)
        assertTrue(r.errors.isEmpty())
    }

    /** Review 2026-12-17, finding 12: a quoted note with a line break, and a leading byte-order mark. */
    @Test fun quotedLineBreaksAndByteOrderMarkAreRead() {
        val csv = "\uFEFFdate,type,expiry,side,quantity,price,notes\r\n" +
            "2026-12-01,FUT,2026-12-29,BUY,150,100,\"two\r\nlines, with comma\"\r\n" +
            "2026-12-02,FUT,2026-12-29,SELL,150,110,plain\r\n" +
            "2026-12-03,FUT,2026-12-29,SELL,abc,110,bad\r\n"
        val r = CsvImport.parse(csv)
        assertEquals(2, r.rows.size)
        assertEquals("two\nlines, with comma", r.rows[0].transaction.notes)
        assertEquals(listOf(2, 4), r.rows.map { it.line })
        assertEquals(listOf(5), r.errors.map { it.line })
    }
}
