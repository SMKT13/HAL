package `in`.smkt.vimana.core.risk

import `in`.smkt.vimana.core.Fixtures.EXPIRY
import `in`.smkt.vimana.core.Fixtures.FUT
import `in`.smkt.vimana.core.Fixtures.call
import `in`.smkt.vimana.core.Fixtures.p
import `in`.smkt.vimana.core.Fixtures.put
import `in`.smkt.vimana.core.risk.PriceLadder.Floor
import `in`.smkt.vimana.core.risk.PriceLadder.Mark
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PriceLadderTest {
    private fun leg(i: `in`.smkt.vimana.core.market.Instrument, qty: Int, avg: String) = Leg(i, qty, p(avg) * kotlin.math.abs(qty))
    private fun PriceLadder.at(m: Mark) = rungs.filter { m in it.marks }.map { it.price to it.pnl }

    // Sample book: 2 lots of futures at 5000, a 4600 and a 4400 put for the same month, and an early 4000 put.
    private val early = put("4000").copy(expiry = EXPIRY.minusMonths(1))
    private val book = listOf(leg(FUT, 300, "5000"), leg(put("4600"), 150, "40"), leg(put("4400"), 150, "20"), leg(early, 300, "10"))
    // Premiums: 150 × 40 + 150 × 20 + 300 × 10 = 12,000.

    @Test fun showsEachPriceThatMattersFromHighToLow() {
        val l = PriceLadder.of(book, p("4900"), recovery = listOf(p("3500"), p("5540")), warning = p("4700"))!!
        assertEquals(listOf(p("5540") to p("150000")), l.at(Mark.Recovered)) // 540 × 300 − 12,000
        assertEquals(listOf(p("5040") to p("0")), l.at(Mark.BreakEven)) // 12,000 ÷ 300 above the entry
        assertEquals(listOf(p("5000") to p("-12000")), l.at(Mark.Entry(FUT, 300)))
        assertEquals(listOf(p("4900") to p("-42000")), l.at(Mark.Now))
        assertEquals(listOf(p("4700") to p("-102000")), l.at(Mark.Warning))
        assertEquals(listOf(p("4600") to p("-132000")), l.at(Mark.Strike(put("4600"))))
        assertEquals(listOf(p("4400") to p("-162000")), l.at(Mark.Worst)) // 600 × 300 + 12,000 − 200 × 150
        assertEquals(7, l.rungs.size) // the 4000 put is under the floor and adds no line
        assertEquals(l.rungs.map { it.price }.sortedDescending(), l.rungs.map { it.price })
        assertEquals(Floor.STOPS_BELOW, l.floor)
    }

    /** 1.15.2 showed only the first break-even on Risk: the far one under the early put, not the one next to the price. */
    @Test fun theBreakEvenNextToThePriceIsShownNotTheLowestOne() {
        assertEquals(listOf(p("3460"), p("5040")), ExpiryPayoff(book).breakEvens())
        assertEquals(listOf(p("5040")), PriceLadder.of(book, p("4900"))!!.at(Mark.BreakEven).map { it.first })
    }

    /** 100 ÷ 300 a unit is not a whole paisa, so the P&L at the rounded price is off by part of a rupee. */
    @Test fun roundedPricesStillShowExactlyZeroAndTheExactLoss() {
        val odd = listOf(Leg(FUT, 300, p("1500100")))
        val loss = p("100000")
        val l = PriceLadder.of(odd, p("4900"), recoveryPrices(odd, -loss), toRecover = loss)!!
        assertEquals(listOf(p("5000.33") to p("0")), l.at(Mark.BreakEven).filter { it.first == p("5000.33") })
        assertEquals(listOf(p("5333.67") to loss), l.at(Mark.Recovered))
    }

    @Test fun aFarBreakEvenStillShowsWhenItIsTheOnlyOne() {
        val l = PriceLadder.of(listOf(leg(FUT, 150, "7000")), p("4900"))!!
        assertEquals(listOf(p("7000")), l.at(Mark.BreakEven).map { it.first })
        assertEquals(2, l.rungs.size) // entry and break-even are one line
    }

    @Test fun withoutEnoughPutsTheLossHasNoFloor() {
        assertEquals(Floor.GROWS_TO_ZERO, PriceLadder.of(listOf(leg(FUT, 150, "5000")), p("4900"))!!.floor)
        val half = PriceLadder.of(listOf(leg(FUT, 300, "5000"), leg(put("4600"), 150, "40")), p("4900"))!!
        assertEquals(Floor.GROWS_TO_ZERO, half.floor)
        assertTrue(half.at(Mark.Worst).isEmpty())
        assertEquals(1, half.at(Mark.Strike(put("4600"))).size)
    }

    @Test fun shortFuturesHaveNoLimitUnlessACallCapsThem() {
        assertEquals(Floor.NO_LIMIT_UP, PriceLadder.of(listOf(leg(FUT, -150, "5000")), p("4900"))!!.floor)
        val capped = PriceLadder.of(listOf(leg(FUT, -150, "5000"), leg(call("5200"), 150, "30")), p("4900"))!!
        assertEquals(Floor.STOPS_ELSEWHERE, capped.floor)
        assertEquals(listOf(p("5200") to p("-34500")), capped.at(Mark.Worst))
    }

    @Test fun aLockedInProfitHasNoLossLine() {
        val l = PriceLadder.of(listOf(leg(FUT, 150, "5000"), leg(put("5200"), 150, "30")), p("4900"))!!
        assertEquals(Floor.NO_LOSS, l.floor)
        assertTrue(l.at(Mark.Worst).isEmpty())
    }

    @Test fun nothingWithoutLegsOrPrice() {
        assertNull(PriceLadder.of(emptyList(), p("5000")))
        assertNull(PriceLadder.of(book, null))
    }
}
