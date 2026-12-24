package `in`.smkt.vimana.core.risk

import `in`.smkt.vimana.core.Fixtures.EXPIRY
import `in`.smkt.vimana.core.Fixtures.FUT
import `in`.smkt.vimana.core.Fixtures.call
import `in`.smkt.vimana.core.Fixtures.p
import `in`.smkt.vimana.core.Fixtures.put
import `in`.smkt.vimana.core.market.DataStamp
import `in`.smkt.vimana.core.market.OptionChain
import `in`.smkt.vimana.core.market.OptionChainRow
import `in`.smkt.vimana.core.money.Paise
import java.time.Instant
import kotlin.math.abs
import kotlin.test.*

class RiskTest {
    private val futLeg = Leg(FUT, 300, p("4927.35") * 300)
    private val putLeg = Leg(put("4400"), 300, p("29.45") * 300)

    @Test fun nakedLongFuturesLossBoundedAtZero() {
        val b = ExpiryPayoff(listOf(futLeg)).maxLoss() as Bound.Finite
        assertEquals(p("-1478205"), b.amount)
        assertEquals(Paise.ZERO, b.atPrice)
    }

    @Test fun shortCallUnboundedLoss() {
        val sc = Leg(call("5000"), -150, p("40") * 150)
        assertEquals(Bound.Unbounded, ExpiryPayoff(listOf(sc)).maxLoss())
        assertEquals(listOf(p("5040")), ExpiryPayoff(listOf(sc)).breakEvens())
    }

    @Test fun bullCallSpread() {
        val legs = listOf(Leg(call("4800"), 150, p("100") * 150), Leg(call("5000"), -150, p("40") * 150))
        val pay = ExpiryPayoff(legs)
        assertEquals(p("-9000"), (pay.maxLoss() as Bound.Finite).amount)
        assertEquals(p("21000"), (pay.maxProfit() as Bound.Finite).amount)
        assertEquals(listOf(p("4860")), pay.breakEvens())
    }

    @Test fun shortStraddleHasTwoBreakEvens() {
        val legs = listOf(Leg(call("5000"), -150, p("80") * 150), Leg(put("5000"), -150, p("70") * 150))
        assertEquals(listOf(p("4850"), p("5150")), ExpiryPayoff(legs).breakEvens())
    }

    @Test fun partialHedgeCoverage() {
        val h = HedgeAnalysis.of(listOf(futLeg, Leg(put("4400"), 150, p("29.45") * 150)), emptyMap())
        assertEquals(50.0, h.coveragePct)
        assertEquals(150, h.unhedgedQty)
        assertNull(h.hedgeValue)
        assertNull(h.conditionalDownside)
    }

    @Test fun shortFuturesHedgedByCalls() {
        val h = HedgeAnalysis.of(listOf(Leg(FUT, -300, p("5000") * 300), Leg(call("5200"), 300, p("30") * 300)), emptyMap())
        assertEquals(100.0, h.coveragePct)
        assertEquals(p("-69000"), (h.maxExpiryLoss as Bound.Finite).amount)
    }

    @Test fun shortCallIsNotAHedge() {
        val h = HedgeAnalysis.of(listOf(futLeg, Leg(call("5200"), -300, p("30") * 300)), emptyMap())
        assertEquals(0.0, h.coveragePct)
    }

    @Test fun black76PutCallParity() {
        val f = 4805.2; val k = 4400.0; val t = 18.25 / 365; val v = 0.32; val r = 0.065
        val c = Black76.price(true, f, k, t, v, r)
        val pu = Black76.price(false, f, k, t, v, r)
        assertTrue(abs((c - pu) - kotlin.math.exp(-r * t) * (f - k)) < 1e-9)
    }

    @Test fun black76KnownValue() {
        // Hull, Options Futures & Other Derivatives example 18.x style check: F=20,K=20,T=4/12,r=9%,vol=25% -> call ~1.1166
        val c = Black76.price(true, 20.0, 20.0, 4.0 / 12, 0.25, 0.09)
        assertEquals(1.1166, c, 1e-3)
    }

    @Test fun impliedVolRoundTrip() {
        val px = Black76.price(false, 4805.2, 4400.0, 0.05, 0.37, 0.065)
        assertEquals(0.37, Black76.impliedVol(false, px, 4805.2, 4400.0, 0.05, 0.065)!!, 1e-5)
    }

    @Test fun impliedVolRejectsImpossiblePrice() {
        assertNull(Black76.impliedVol(true, 4900.0, 4805.2, 4400.0, 0.05, 0.065))
    }

    @Test fun normalCdf() {
        assertEquals(0.5, Black76.cdf(0.0), 1e-15)
        assertEquals(0.975002104851780, Black76.cdf(1.96), 1e-12)
        assertEquals(0.0227501319481792, Black76.cdf(-2.0), 1e-12)
    }

    @Test fun stressTestFixture() {
        val today = EXPIRY.minusDays(18)
        val r = StressTest.run(listOf(futLeg, putLeg), p("4805.20"), mapOf(FUT.key to p("4805.20"), put("4400").key to p("10.00")), today)
        assertTrue(r.theoreticalAvailable, "ivs=${r.impliedVols}")
        assertEquals(9, r.rows.size)
        val now = r.rows.first { it.movePct == 0 }
        // At the current price with today's IV, theoretical value must reproduce the market value (-42,480) to within rounding.
        assertTrue(abs(now.nowPnl!!.rupees - -42480.0) < 3.0, "now=${now.nowPnl}")
        assertEquals(p("-42480"), r.rows.first { it.movePct == 0 }.expiryPnl + (p("10") * 300)) // expiry: put worthless
        val down20 = r.rows.first { it.movePct == -20 }
        assertEquals(p("-167040"), down20.expiryPnl) // below strike -> max loss
        // Deep ITM European put trades slightly below intrinsic before expiry (discounting), so the 7-day loss can marginally exceed the expiry floor.
        assertTrue(down20.sevenDayPnl!!.value in p("-168040").value..p("-160000").value, "7d=${down20.sevenDayPnl}")
    }

    @Test fun stressTestWithoutOptionPriceHasNoTheoretical() {
        val r = StressTest.run(listOf(futLeg, putLeg), p("4805.20"), mapOf(FUT.key to p("4805.20")), EXPIRY.minusDays(10))
        assertFalse(r.theoreticalAvailable)
        assertTrue(r.rows.all { it.nowPnl == null && it.sevenDayPnl == null })
    }

    private fun chain(vararg rows: Pair<String, String?>) = OptionChain(
        "HAL", EXPIRY, p("4805.20"), 150,
        rows.map { (k, px) -> OptionChainRow(p(k), null, null, null, null, null, px?.let { p(it) }, 1000, 0, 10, 0.3) },
        DataStamp("test", Instant.parse("2026-12-11T09:30:00Z")),
    )

    @Test fun hedgeFinderUsesOnlyPricedStrikes() {
        val c = chain("4400" to "10", "4500" to "18", "4550" to null, "4600" to "28", "4700" to "52", "4800" to "95", "4900" to "150")
        val r = HedgeFinder.suggest(listOf(futLeg), c)
        assertEquals(3, r.alternatives.size)
        assertTrue(r.alternatives.none { it.instrument.strike == p("4550") || it.instrument.strike == p("4900") })
        val a = r.alternatives.first { it.instrument.strike == p("4700") }
        assertEquals(p("15600"), a.cost)
        assertEquals(100.0, a.coveragePct)
        assertEquals(p("-83805"), (a.maxExpiryLoss as Bound.Finite).amount) // (4700-4927.35)*300 - 15600
        assertTrue(a.lossAtAdverse20After > a.lossAtAdverse20Before)
    }

    @Test fun hedgeFinderWithoutChain() {
        val r = HedgeFinder.suggest(listOf(futLeg), null)
        assertTrue(r.alternatives.isEmpty())
        assertNotNull(r.reason)
    }

    private fun on(leg: Leg, expiry: java.time.LocalDate) = leg.copy(instrument = leg.instrument.copy(expiry = expiry))

    @Test fun aHedgeThatEndsBeforeTheFutureIsReportedAsAGap() {
        // Screen review 2026-12-23: puts for December and January over a February future read as 100% covered, with no warning.
        val (dec, jan, feb) = listOf("2026-12-29", "2027-01-25", "2027-02-23").map(java.time.LocalDate::parse)
        val fut = on(futLeg, feb)
        val half = { k: String -> on(Leg(put(k), 150, p("30") * 150), jan) }
        val book = listOf(fut, half("5200"), half("5000"), on(putLeg, dec))
        assertEquals(100.0, HedgeAnalysis.of(book, emptyMap()).coveragePct)
        assertEquals(HedgeGap(jan, 300, feb), HedgeAnalysis.of(book, emptyMap()).gap)
        assertEquals(HedgeGap(dec, 150, feb), HedgeAnalysis.of(listOf(fut, half("5200"), on(putLeg, dec)), emptyMap()).gap)
        assertNull(HedgeAnalysis.of(listOf(fut, on(putLeg, feb)), emptyMap()).gap, "same expiry")
        assertNull(HedgeAnalysis.of(listOf(fut), emptyMap()).gap, "never hedged")
        val short = listOf(on(Leg(FUT, -300, p("5000") * 300), feb), on(Leg(call("5200"), 300, p("30") * 300), jan))
        assertEquals(HedgeGap(jan, 300, feb), HedgeAnalysis.of(short, emptyMap()).gap)
    }

    /** Review 2026-12-24: far-month strikes often have no trade today; their old price must not read as current. */
    @Test fun hedgeFinderSaysWhenAStrikeHasNotTradedToday() {
        val c = chain("4400" to "10", "4500" to "18", "4700" to "52")
        val quiet = c.copy(rows = c.rows.map { if (it.strike == p("4700")) it.copy(putVolume = 0) else it })
        val by = HedgeFinder.suggest(listOf(futLeg), quiet).alternatives.associateBy { it.instrument.strike }
        assertTrue("Not traded today" in by.getValue(p("4700")).tradeOff, by.getValue(p("4700")).tradeOff)
        assertFalse("Not traded today" in by.getValue(p("4500")).tradeOff)
    }

    @Test fun hedgeFinderWithoutPricesNamesTheExpiryItNeeds() {
        val reason = HedgeFinder.suggest(listOf(futLeg), null).reason!!
        assertTrue(futLeg.instrument.expiry!!.year.toString() in reason, reason)
    }

    @Test fun hedgesAreLookedForInTheFirstExpiryThatLastsAsLongAsTheFuture() {
        val jan = EXPIRY.minusDays(28); val mar = EXPIRY.plusDays(28)
        assertEquals(EXPIRY, HedgeFinder.expiryFor(listOf(futLeg), listOf(mar, jan, EXPIRY)))
        assertEquals(mar, HedgeFinder.expiryFor(listOf(futLeg), listOf(jan, mar)))
        assertNull(HedgeFinder.expiryFor(listOf(futLeg), listOf(jan)))
    }
}
