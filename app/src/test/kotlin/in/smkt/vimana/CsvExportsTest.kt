package `in`.smkt.vimana

import `in`.smkt.vimana.core.accounting.RealisedEvent
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.RealisedKind
import `in`.smkt.vimana.core.portfolio.RealisedRow
import `in`.smkt.vimana.data.export.CsvExports
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CsvExportsTest {
    private val d = LocalDate.of(2026, 12, 1)

    @Test fun realisedLedgerIsSafeAndNumeric() {
        val csv = CsvExports.realised(listOf(RealisedRow(d, "HAL FUT 29 Dec", 150, true, Paise.of("-1500.50"), Paise.of("40"), RealisedKind.ROLLOVER)))
        val lines = csv.removePrefix("﻿").split("\r\n")
        assertTrue(csv.startsWith("﻿"))
        assertEquals("Date,Kind,Contract,Quantity,Side closed,Gross,Charges,Net", lines[0])
        assertEquals("2026-12-01,Rollover,HAL FUT 29 Dec,150,Long,-1500.50,40.00,-1540.50", lines[1])
    }

    @Test fun recoveryHasRunningTotalAndNeutralisesNotes() {
        val csv = CsvExports.recovery(listOf(
            RealisedEvent(d.plusDays(2), Paise.of("2000"), null),
            RealisedEvent(d, Paise.of("-10000"), "Carried-forward loss"),
            RealisedEvent(d.plusDays(3), Paise.of("-500"), "=cmd|' /C calc'!A0"),
        ))
        val lines = csv.removePrefix("﻿").split("\r\n")
        assertEquals("2026-12-01,Carried-forward loss,-10000.00,-10000.00,Carried-forward loss", lines[1])
        assertEquals("2026-12-03,Closed trade,2000.00,-8000.00,", lines[2])
        assertTrue(lines[3], lines[3].endsWith(",'=cmd|' /C calc'!A0"))
    }
}
