package `in`.smkt.vimana.core.risk

import `in`.smkt.vimana.core.Fixtures.EXPIRY
import `in`.smkt.vimana.core.Fixtures.FUT
import `in`.smkt.vimana.core.Fixtures.p
import `in`.smkt.vimana.core.Fixtures.put
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PayoffCurveTest {
    // The project fixture: long 2 lots HAL futures at 4927.35, hedged by 2 lots of the 4400 put at 29.45.
    private val legs = listOf(Leg(FUT, 300, p("4927.35") * 300), Leg(put("4400"), 300, p("29.45") * 300))
    private val today = EXPIRY.minusDays(18)
    private val prices = mapOf(FUT.key to p("4805.20"), put("4400").key to p("10.00"))

    @Test fun expiryCurveMatchesStressTestAndBoundsMatchThePayoff() {
        val c = PayoffCurve.of(legs, p("4805.20"), prices, today)!!
        val stress = StressTest.run(legs, p("4805.20"), prices, today)
        stress.rows.forEach { r -> assertEquals(r.expiryPnl, c.atExpiry(r.underlying), "move ${r.movePct}") }
        assertEquals(listOf(p("4956.80")), c.breakEvens)
        assertEquals(p("-167040"), (c.maxLoss as Bound.Finite).amount)
        assertEquals(Bound.Unbounded, c.maxProfit)
        assertEquals(18L, c.daysToExpiry)
    }

    @Test fun onDayZeroMatchesStressNowAndOnExpiryDayIsExact() {
        val c = PayoffCurve.of(legs, p("4805.20"), prices, today)!!
        val now = c.on(p("4805.20"), 0)!!
        assertTrue(abs(now.rupees - -42480.0) < 3.0, "now=$now")
        // From the expiry day on, the exact payoff is used, never the estimate.
        assertEquals(c.atExpiry(p("5100")), c.on(p("5100"), 18))
        assertEquals(c.atExpiry(p("5100")), c.on(p("5100"), 40))
    }

    @Test fun pointsSpanTheBandEvenlyAndIncludeTheCurrentPrice() {
        val c = PayoffCurve.of(legs, p("5000"), prices, today)!!
        val pts = c.points(daysAhead = 5)
        assertEquals(PayoffCurve.POINTS, pts.size)
        assertEquals(p("4000"), pts.first().price)
        assertEquals(p("6000"), pts.last().price)
        assertEquals(p("5000"), pts[PayoffCurve.POINTS / 2].price)
        assertTrue(pts.zipWithNext().all { (a, b) -> b.price > a.price })
        assertTrue(pts.all { it.onDay != null })
    }

    @Test fun withoutAnOptionPriceOnlyTheExactExpiryCurveIsDrawn() {
        val c = PayoffCurve.of(legs, p("4805.20"), mapOf(FUT.key to p("4805.20")), today)!!
        assertFalse(c.estimateAvailable)
        assertNull(c.on(p("4805.20"), 3))
        assertEquals(c.atExpiry(p("4805.20")), c.on(p("4805.20"), 18))
    }

    @Test fun nothingToDrawWithoutLegsOrPrice() {
        assertNull(PayoffCurve.of(emptyList(), p("5000"), prices, today))
        assertNull(PayoffCurve.of(legs, null, prices, today))
    }

    @Test fun lossLeftNeverGoesBelowZero() {
        assertEquals(p("100000"), lossLeftAfter(p("159740"), p("59740")))
        assertEquals(p("179740"), lossLeftAfter(p("159740"), p("-20000")))
        assertEquals(p("0"), lossLeftAfter(p("159740"), p("200000")))
    }
}
