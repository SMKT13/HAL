package `in`.smkt.vimana.core.charges

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FeeRatesTest {
    private val d = FeeRates.DEFAULTS

    @Test fun sttHikeAppliesFromFirstApril2026() {
        assertEquals(200_000, FeeRates.inForce(d, FeeSegment.FUT, LocalDate.of(2026, 3, 31))!!.sttSellPpb)
        assertEquals(500_000, FeeRates.inForce(d, FeeSegment.FUT, LocalDate.of(2026, 4, 1))!!.sttSellPpb)
        assertEquals(1_000_000, FeeRates.inForce(d, FeeSegment.OPT, LocalDate.of(2026, 3, 31))!!.sttSellPpb)
        assertEquals(1_500_000, FeeRates.inForce(d, FeeSegment.OPT, LocalDate.of(2026, 12, 12))!!.sttSellPpb)
    }

    @Test fun dayBeforeScheduleHasNoRates() = assertNull(FeeRates.inForce(d, FeeSegment.FUT, LocalDate.of(2024, 9, 30)))

    @Test fun ratesMatchPublishedPercentages() {
        val fut = FeeRates.inForce(d, FeeSegment.FUT, LocalDate.of(2026, 12, 1))!!
        assertEquals(0.05, fut.sttSellPpb * 100.0 / FeeRates.PPB, 1e-12)
        assertEquals(0.00183, fut.exchangePpb * 100.0 / FeeRates.PPB, 1e-12)
        assertEquals(0.002, fut.stampBuyPpb * 100.0 / FeeRates.PPB, 1e-12)
        assertEquals(18.0, fut.gstPpb * 100.0 / FeeRates.PPB, 1e-12)
        assertEquals(10.0, fut.sebiPpb.toDouble() / FeeRates.PPB * 1e7, 1e-9) // ₹10 per crore
    }
}
