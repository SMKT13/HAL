package `in`.smkt.vimana.core.export

import `in`.smkt.vimana.core.accounting.RealisedEvent
import `in`.smkt.vimana.core.accounting.RecoveryPlanner
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CsvTest {
    @Test fun neutralisesFormulasButKeepsNumbers() {
        assertEquals("'=HYPERLINK(\"x\")".let { "\"" + it.replace("\"", "\"\"") + "\"" }, Csv.cell("=HYPERLINK(\"x\")"))
        assertEquals("'+91 note", Csv.cell("+91 note"))
        assertEquals("'@SUM(A1)", Csv.cell("@SUM(A1)"))
        assertEquals("'-cmd", Csv.cell("-cmd"))
        assertEquals("'\tx", Csv.cell("\tx"))
        assertTrue(Csv.cell("\rx").startsWith("\"'"))
        assertEquals("-1500.25", Csv.cell("-1500.25"))
        assertEquals("42", Csv.cell("42"))
        assertEquals("\"a, b\"", Csv.cell("a, b"))
        assertEquals("", Csv.cell(null))
    }

    @Test fun documentHasBomHeaderAndCrlf() {
        val d = Csv.document(listOf("Date", "Net"), listOf(listOf("2026-12-01", "-500"), listOf("2026-12-02", "=1+1")))
        assertTrue(d.startsWith("﻿Date,Net\r\n"))
        assertTrue(d.endsWith("2026-12-02,'=1+1\r\n"))
        assertEquals(3, d.split("\r\n").size - 1)
    }

    @Test fun peakDrawdownAndPlanner() {
        val d = LocalDate.of(2026, 1, 1)
        val ev = listOf(
            RealisedEvent(d, Paise.of("-100000"), "Carried-forward loss"),
            RealisedEvent(d.plusDays(5), Paise.of("30000"), null),
            RealisedEvent(d.plusDays(9), Paise.of("-50000"), null),
        )
        // Running total 0 → −1,00,000 → −70,000 → −1,20,000: peak 0, deepest −1,20,000.
        assertEquals(Paise.of("120000"), RecoveryPlanner.peakDrawdown(ev))
    }

    @Test fun plannerRoundsUpToTheRupee() {
        assertEquals(Paise.of("10001"), RecoveryPlanner.perMonth(Paise.of("120001"), 12))
        assertEquals(Paise.of("477"), RecoveryPlanner.perSession(Paise.of("120001"), 12))
        assertNull(RecoveryPlanner.perMonth(Paise.ZERO, 12))
        assertNull(RecoveryPlanner.perMonth(Paise.of("100"), 0))
    }
}
