package `in`.smkt.vimana.core.planning

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.Leg
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What could happen next, with made-up positions and prices. */
class AheadTest {
    private val near = LocalDate.of(2025, 1, 28)
    private val far = LocalDate.of(2025, 2, 25)
    private val last = LocalDate.of(2025, 1, 1)
    private fun rs(x: Int) = Paise.ofRupees(x.toDouble())
    private fun fut(e: LocalDate, qty: Int, at: Int) = Leg(Instrument("HAL", InstrumentType.FUTURE, e, lotSize = 100), qty, rs(at) * kotlin.math.abs(qty))
    private fun opt(type: InstrumentType, e: LocalDate, strike: Int, qty: Int, at: Int) =
        Leg(Instrument("HAL", type, e, rs(strike), 100), qty, rs(at) * kotlin.math.abs(qty))
    private fun book(vararg legs: Leg, booked: Int = 0, charges: Int = 0) = AheadBook(legs.toList(), rs(booked), rs(charges))

    @Test fun addsTheOpenResultToWhatIsBookedAndTakesOffOpeningCharges() =
        // Bought 100 at 1,000, now 1,200: +20,000, on top of −50,000 booked, less 300 charges.
        assertEquals(rs(-30_300), book(fut(far, 100, 1000), booked = -50_000, charges = 300).resultAt(rs(1200), far))

    @Test fun anOptionThatEndsThatDayIsWorthWhatItSettlesAt() =
        // Put 900 bought at 20, HAL at 850: worth 50, so +3,000. The future lost 15,000.
        assertEquals(rs(-12_000), book(fut(near, 100, 1000), opt(InstrumentType.PUT, near, 900, 100, 20)).resultAt(rs(850), near))

    @Test fun anOptionThatEndedEarlierProtectsNothingAndItsCostIsLost() =
        assertEquals(rs(-17_000), book(fut(far, 100, 1000), opt(InstrumentType.PUT, near, 900, 100, 20)).resultAt(rs(850), far))

    @Test fun zeroIsThePriceWhereNothingIsLeftToRecover() {
        val b = book(fut(far, 100, 1000), opt(InstrumentType.PUT, near, 900, 100, 20), booked = -28_000)
        assertEquals(rs(1300), b.zeroPrice(far, rs(1000)))
        assertEquals(Paise.ZERO, b.resultAt(rs(1300), far))
    }

    @Test fun aShortBookReachesZeroBelowThePrice() =
        assertEquals(rs(900), book(fut(far, -100, 1000), booked = -10_000).zeroPrice(far, rs(1000)))

    @Test fun aBookThatCannotReachZeroHasNoSuchPrice() =
        assertNull(book(opt(InstrumentType.PUT, near, 900, 100, 20), booked = -5_000_000).zeroPrice(near, rs(1000)))

    /** 1% up every day, so every stretch of n days moved the same way. */
    private val rising = (0 until 300).map { 100 * Math.pow(1.01, it.toDouble()) }

    @Test fun theRangeUsesMovesOverTheSameNumberOfTradingDays() {
        // 2 to 28 January without weekends is 19 trading days; one holiday makes it 18.
        val d = Ahead.of(rising, last, rs(1000), book(fut(near, 100, 1000)), listOf(near), mapOf(LocalDate.of(2025, 1, 14) to "x"), null).single()
        assertEquals(18, d.sessions)
        val expected = 1000 * Math.pow(1.01, 18.0)
        assertEquals(expected, d.low.rupees, 0.01)
        assertEquals(expected, d.high.rupees, 0.01)
    }

    @Test fun sharesCountPastStretchesBelowTheExitAndAtOrPastZero() {
        // Closes swing between 100 and 110, so over an odd number of days half the stretches rise 10% and half fall 9.1%.
        val swing = (0 until 301).map { if (it % 2 == 0) 100.0 else 110.0 }
        val b = book(fut(near, 100, 1000), booked = -5_000)
        val d = Ahead.of(swing, last, rs(1000), b, listOf(near), emptyMap(), rs(950)).single()
        assertEquals(19, d.sessions)
        assertEquals(50, d.belowExitPct)
        assertEquals(rs(1050), d.zeroPrice)
        assertEquals(50, d.zeroPct)
        assertTrue(d.low < rs(950) && d.high > rs(1050))
    }

    @Test fun nothingToShowWithoutEnoughHistoryOrForADayAlreadyPast() {
        assertTrue(Ahead.of(rising.take(60), last, rs(1000), book(fut(near, 100, 1000)), listOf(near), null, null).isEmpty())
        assertTrue(Ahead.of(rising, near, rs(1000), book(fut(near, 100, 1000)), listOf(near), null, null).isEmpty())
    }

    @Test fun datesThatMatterAreInOrderAndEndWithTheLastContract() {
        val legs = listOf(fut(far, 200, 1000), opt(InstrumentType.PUT, near, 900, 100, 20))
        val e = Ahead.events(LocalDate.of(2025, 1, 2), legs, null)
        assertEquals(listOf(near to AheadKind.OPTIONS_END, LocalDate.of(2025, 2, 1) to AheadKind.BUDGET,
            LocalDate.of(2025, 2, 14) to AheadKind.RESULTS_DUE, far to AheadKind.FUTURES_END), e.map { it.date to it.kind })
    }

    @Test fun resultsAlreadyStoredAreNotDueAgain() {
        val e = Ahead.events(LocalDate.of(2025, 2, 3), listOf(fut(far, 200, 1000)), java.time.YearMonth.of(2024, 12))
        assertEquals(listOf(AheadKind.FUTURES_END), e.map { it.kind })
    }
}
