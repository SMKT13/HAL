package `in`.smkt.vimana.core.strategy

import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.analysis.DayBar
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Made-up levels and prices: exit under 900, and under 1,000 once a day has closed above 1,100. */
class ClosingRulesTest {
    private fun p(r: String) = Paise.of(r)
    private fun d(day: Int) = LocalDate.of(2026, 6, day)
    private val levels = ClosingLevels(exitBelow = p("900"), stepUpAbove = p("1100"), exitAfterStepUp = p("1000"), setOn = d(1))
    private fun bars(vararg closes: Pair<Int, Double>) = closes.map { (day, c) -> DayBar(d(day), c, c + 50, c - 50, c, 1) }
    private fun status(vararg closes: Pair<Int, Double>, l: ClosingLevels = levels, heldSince: LocalDate? = d(1)) =
        ClosingRules.status(l, bars(*closes), heldSince)

    @Test fun insideTheRulesShowsHowFarTheCloseIs() {
        val s = assertNotNull(status(1 to 1000.0, 2 to 950.0))
        assertEquals(p("900"), s.exitLevel)
        assertEquals(p("50"), s.away)
        assertNull(s.exitOn)
        assertNull(s.stepUpOn)
    }

    @Test fun onlyTheCloseCountsNotTheLow() = assertNull(status(2 to 920.0)!!.exitOn) // the low was 870

    @Test fun aCloseExactlyOnTheLevelIsNotBelowIt() = assertNull(status(2 to 900.0)!!.exitOn)

    @Test fun aCloseBelowIsAnExitAndStaysOneWhenThePriceComesBack() {
        val s = status(2 to 899.95, 3 to 950.0)!!
        assertEquals(d(2), s.exitOn)
        assertEquals(p("899.95"), s.exitClose)
    }

    @Test fun aCloseAboveTheStepMovesTheExitFromTheNextDay() {
        val s = status(2 to 1101.0, 3 to 1050.0)!!
        assertEquals(d(2), s.stepUpOn)
        assertEquals(p("1000"), s.exitLevel)
        assertNull(s.exitOn)
        assertEquals(d(4), status(2 to 1101.0, 3 to 1050.0, 4 to 990.0)!!.exitOn)
    }

    @Test fun anExitThatMovedUpEarlierStaysUpForThatPositionOnly() {
        val l = levels.copy(setOn = d(5), steppedUpOn = d(2))
        val s = status(2 to 1101.0, 5 to 1050.0, 6 to 990.0, l = l)!!
        assertEquals(p("1000"), s.exitLevel)
        assertEquals(d(6), s.exitOn)
        assertNull(s.stepUpAbove)
        assertEquals(p("900"), status(5 to 1050.0, l = l, heldSince = d(3))!!.exitLevel, "a new entry starts from the first exit")
    }

    @Test fun savingKeepsOrDropsTheStepUp() {
        val now = status(2 to 1101.0, 3 to 1050.0)
        fun saved(new: ClosingLevels) = ClosingRules.saved(new.copy(setOn = d(5)), levels, now)
        assertNull(saved(levels.copy(exitBelow = null)))
        assertEquals(levels, saved(levels), "the same prices keep the days already counted")
        assertEquals(d(2), saved(levels.copy(exitBelow = p("910")))!!.steppedUpOn)
        assertEquals(d(2), saved(levels.copy(stepUpAbove = p("1090")))!!.steppedUpOn)
        assertNull(saved(levels.copy(stepUpAbove = p("1200")))!!.steppedUpOn)
        assertNull(saved(levels.copy(stepUpAbove = null, exitAfterStepUp = null))!!.steppedUpOn)
        assertEquals(d(4), ClosingRules.saved(levels.copy(setOn = d(5)), levels, status(4 to 950.0, heldSince = d(4)))!!.setOn, "a new entry")
    }

    @Test fun withoutAStepUpTheOldExitStays() {
        val s = status(2 to 1200.0, 3 to 990.0, l = levels.copy(stepUpAbove = null, exitAfterStepUp = null))!!
        assertNull(s.stepUpOn); assertNull(s.exitOn)
        assertEquals(p("900"), s.exitLevel)
    }

    @Test fun closesBeforeTheLevelsWereSetOrThePositionOpenedDoNotCount() {
        assertNull(status(2 to 850.0, 5 to 950.0, l = levels.copy(setOn = d(3)))!!.exitOn)
        assertNull(status(2 to 850.0, 5 to 950.0, heldSince = d(4))!!.exitOn)
        assertNull(status(2 to 1200.0, 5 to 950.0, heldSince = d(4))!!.stepUpOn)
    }

    @Test fun nothingWithoutALevelOrALongPosition() {
        assertNull(status(2 to 850.0, heldSince = null))
        assertNull(status(2 to 850.0, l = levels.copy(exitBelow = null)))
    }

    @Test fun levelsWithNoPricesYetStillShowTheLevel() {
        val s = status()!!
        assertEquals(p("900"), s.exitLevel); assertNull(s.close); assertNull(s.away)
    }

    @Test fun alertsSayWhatHappenedAndAreKeyedByDayAndLevel() {
        val fmt = { x: Paise -> x.rupees.toString() }
        assertTrue(ClosingRules.alerts(status(2 to 950.0)!!, fmt).isEmpty())
        val step = ClosingRules.alerts(status(2 to 1101.0)!!, fmt).single()
        assertEquals("close:step:2026-06-02:110000", step.key)
        assertTrue("1000.0" in step.body, step.body)
        val both = ClosingRules.alerts(status(2 to 1101.0, 3 to 990.0)!!, fmt)
        assertEquals(listOf("close:exit:2026-06-03:100000", "close:step:2026-06-02:110000"), both.map { it.key })
        assertTrue("990.0" in both.first().body)
    }

    // ---- since when the long has been held ----
    private val near = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 6, 29), null, 150)
    private val far = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 7, 27), null, 150)
    private var id = 0L
    private fun t(i: Instrument, side: Side, day: Int, qty: Int = 150) = Transaction(++id, i, side, qty, p("1000"), d(day))
    private val today = d(20)

    @Test fun aRollOnOneDayKeepsTheOldStart() = assertEquals(d(2),
        ClosingRules.heldLongSince(listOf(t(near, Side.BUY, 2), t(near, Side.SELL, 9), t(far, Side.BUY, 9)), today))

    @Test fun aNewEntryAfterAnExitStartsAgain() = assertEquals(d(12),
        ClosingRules.heldLongSince(listOf(t(near, Side.BUY, 2), t(near, Side.SELL, 9), t(far, Side.BUY, 12)), today))

    @Test fun addingALotDoesNotRestart() = assertEquals(d(2),
        ClosingRules.heldLongSince(listOf(t(near, Side.BUY, 2), t(near, Side.BUY, 5)), today))

    @Test fun optionsShortsAndExpiredFuturesAreNotALong() {
        val put = Instrument("HAL", InstrumentType.PUT, far.expiry, p("900"), 150)
        assertNull(ClosingRules.heldLongSince(listOf(t(put, Side.BUY, 2)), today))
        assertNull(ClosingRules.heldLongSince(listOf(t(near, Side.SELL, 2)), today))
        assertNull(ClosingRules.heldLongSince(listOf(t(near, Side.BUY, 2)), LocalDate.of(2026, 6, 30)))
    }

    @Test fun levelsMustMakeSenseTogether() {
        fun check(exit: String?, step: String?, then: String?) =
            ClosingLevels(exit?.let(::p), step?.let(::p), then?.let(::p), d(1)).problem()
        assertNull(check("900", "1100", "1000"))
        assertNull(check("900", null, null))
        assertNotNull(check(null, "1100", "1000"))
        assertNotNull(check("900", "1100", null))
        assertNotNull(check("900", null, "1000"))
        assertNotNull(check("900", "850", "1000"))
        assertNotNull(check("900", "1100", "1100"))
        assertNotNull(check("900", "1100", "850"))
    }
}
