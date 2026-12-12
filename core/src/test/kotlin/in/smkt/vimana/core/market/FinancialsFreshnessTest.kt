package `in`.smkt.vimana.core.market

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FinancialsFreshnessTest {
    @Test fun deadlines() {
        assertEquals(LocalDate.of(2026, 11, 14), FinancialsFreshness.dueBy(YearMonth.of(2026, 9)))
        assertEquals(LocalDate.of(2026, 5, 30), FinancialsFreshness.dueBy(YearMonth.of(2026, 3)))
    }

    @Test fun latestDueQuarter() {
        // 12 Dec 2026: Sep quarter was due 14 Nov, Dec quarter not ended.
        assertEquals(YearMonth.of(2026, 9), FinancialsFreshness.latestDue(LocalDate.of(2026, 12, 12)))
        // 10 Nov 2026: Sep results not yet due, so June quarter.
        assertEquals(YearMonth.of(2026, 6), FinancialsFreshness.latestDue(LocalDate.of(2026, 11, 10)))
        // 20 May 2026: March quarter due 30 May, so Dec 2025.
        assertEquals(YearMonth.of(2025, 12), FinancialsFreshness.latestDue(LocalDate.of(2026, 5, 20)))
        assertEquals(YearMonth.of(2026, 3), FinancialsFreshness.latestDue(LocalDate.of(2026, 5, 30)))
    }

    @Test fun warning() {
        val today = LocalDate.of(2026, 12, 12)
        assertNull(FinancialsFreshness.warning(YearMonth.of(2026, 9), today))
        assertNotNull(FinancialsFreshness.warning(YearMonth.of(2026, 6), today))
        assertNull(FinancialsFreshness.warning(null, today))
    }
}
