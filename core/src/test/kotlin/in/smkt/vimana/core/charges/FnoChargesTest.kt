package `in`.smkt.vimana.core.charges

import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Hand-worked examples; every line checked on paper against the published rates. */
class FnoChargesTest {
    private val now = LocalDate.of(2026, 12, 10)
    private fun rates(seg: FeeSegment, d: LocalDate = now) = FeeRates.inForce(FeeRates.DEFAULTS, seg, d)!!

    @Test fun oneLotOfFuturesRoundTrip() {
        // Buy 150 @ ₹5,000, sell 150 @ ₹5,050. Buy turnover ₹7,50,000; sell ₹7,57,500; total ₹15,07,500.
        val b = FnoCharges.roundTrip(rates(FeeSegment.FUT), Paise.of("5000"), Paise.of("5050"), 150)
        assertEquals(Paise(4_000), b.line("Brokerage"))   // 2 × ₹20
        assertEquals(Paise(37_875), b.line("STT"))        // 0.05% × 7,57,500 = ₹378.75
        assertEquals(Paise(2_759), b.line("Exchange"))    // 0.00183% × 15,07,500 = ₹27.587
        assertEquals(Paise(151), b.line("SEBI"))          // ₹10/crore × 15,07,500 = ₹1.5075
        assertEquals(Paise(0), b.line("IPFT"))            // ₹0.01/crore: ₹0.0015
        assertEquals(Paise(1_500), b.line("Stamp duty"))  // 0.002% × 7,50,000 = ₹15
        assertEquals(Paise(1_244), b.line("GST"))         // 18% × (40 + 27.59 + 1.51 + 0) = ₹12.438
        assertEquals(Paise(47_529), b.total)
    }

    @Test fun oneLotOfOptionsRoundTrip() {
        // Buy 150 @ ₹100, sell 150 @ ₹120 premium. Buy turnover ₹15,000; sell ₹18,000; total ₹33,000.
        val b = FnoCharges.roundTrip(rates(FeeSegment.OPT), Paise.of("100"), Paise.of("120"), 150)
        assertEquals(Paise(2_700), b.line("STT"))         // 0.15% × 18,000 = ₹27
        assertEquals(Paise(1_172), b.line("Exchange"))    // 0.03553% × 33,000 = ₹11.7249
        assertEquals(Paise(3), b.line("SEBI"))
        assertEquals(Paise(45), b.line("Stamp duty"))     // 0.003% × 15,000 = ₹0.45
        assertEquals(Paise(932), b.line("GST"))           // 18% × ₹51.75 = ₹9.315
        assertEquals(Paise(8_852), b.total)
    }

    @Test fun beforeAprilUsesTheOldStt() {
        val b = FnoCharges.roundTrip(rates(FeeSegment.FUT, LocalDate.of(2026, 3, 2)), Paise.of("5000"), Paise.of("5050"), 150)
        assertEquals(Paise(15_150), b.line("STT"))        // 0.02% × 7,57,500 = ₹151.50
    }

    @Test fun everyLineShowsItsFormula() {
        val b = FnoCharges.roundTrip(rates(FeeSegment.FUT), Paise.of("5000"), Paise.of("5050"), 150)
        assertEquals(7, b.lines.size)
        assertEquals("0.05% × sell turnover ${Paise.of("757500")}", b.lines.single { it.name == "STT" }.formula)
    }

    @Test fun rejectsZeroQuantity() {
        assertFailsWith<IllegalArgumentException> { FnoCharges.roundTrip(rates(FeeSegment.FUT), Paise.of("1"), Paise.of("1"), 0) }
    }
}
