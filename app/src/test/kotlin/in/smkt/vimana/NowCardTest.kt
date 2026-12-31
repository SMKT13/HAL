package `in`.smkt.vimana

import `in`.smkt.vimana.core.analysis.DayBar
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.HedgeAnalysis
import `in`.smkt.vimana.core.risk.Leg
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.core.strategy.ClosingRules
import `in`.smkt.vimana.ui.plan.ExitTone
import `in`.smkt.vimana.ui.plan.coverText
import `in`.smkt.vimana.ui.plan.exitText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The words on Your HAL story, with made-up levels. */
class NowCardTest {
    private val day = LocalDate.of(2026, 6, 1)
    private val levels = ClosingLevels(Paise.of("900"), Paise.of("1100"), Paise.of("1000"), day)
    private fun text(vararg closes: Double, held: LocalDate? = day, phone: Boolean = true) = exitText(levels,
        ClosingRules.status(levels, closes.mapIndexed { i, c -> DayBar(day.plusDays(i.toLong()), c, c, c, c, 1) }, held), phone)

    @Test fun theExitRowSaysWhereTheCloseIs() {
        val t = text(1050.0)
        assertEquals("150 away", t.value)
        assertEquals("Close below 900. HAL closed at 1,050 on 1 Jun. Moves to 1,000 after a close above 1,100.", t.detail)
        assertEquals(ExitTone.PLAIN, t.tone)
        assertEquals(ExitTone.NEAR, text(910.0).tone)
        assertTrue(text(1150.0, 1050.0).detail.startsWith("Close below 1,000. HAL closed at 1,050 on 2 Jun. Moved up after the close on 1 Jun."))
        assertTrue("Phone alerts are off" in text(1050.0, phone = false).detail)
    }

    @Test fun aBrokenExitSaysSoAndNoPositionShowsNoDistance() {
        val out = text(895.5, 950.0)
        assertEquals(ExitTone.OUT, out.tone)
        assertEquals("HAL closed at 895.50 on 1 Jun, below your 900. Your rule says close the position.", out.detail)
        assertNull(text(1050.0, held = null).value)
        assertEquals("Set", exitText(null, null, true).value)
    }

    @Test fun coverCountsLotsWithAPutAndUntilWhen() {
        fun leg(t: InstrumentType, exp: LocalDate, qty: Int, strike: String? = null) =
            Leg(Instrument("HAL", t, exp, strike?.let(Paise::of), 150), qty, Paise.of("1000"))
        val near = LocalDate.of(2026, 6, 29); val far = LocalDate.of(2026, 7, 27)
        fun cover(vararg l: Leg) = coverText(HedgeAnalysis.of(l.toList(), emptyMap()), 150)
        val half = cover(leg(InstrumentType.FUTURE, far, 300), leg(InstrumentType.PUT, near, 150, "900"))!!
        assertEquals("1 of 2 lots", half.value); assertEquals("Puts until 29 Jun.", half.detail); assertFalse(half.full)
        val whole = cover(leg(InstrumentType.FUTURE, near, 150), leg(InstrumentType.PUT, near, 150, "900"))!!
        assertEquals("1 of 1 lot", whole.value); assertTrue(whole.full)
        assertEquals("No puts under your futures.", cover(leg(InstrumentType.FUTURE, near, 150))!!.detail)
        assertNull(cover(leg(InstrumentType.PUT, near, 150, "900")))
    }
}
