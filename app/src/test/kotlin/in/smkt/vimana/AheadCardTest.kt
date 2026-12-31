package `in`.smkt.vimana

import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.AheadDay
import `in`.smkt.vimana.core.planning.AheadEvent
import `in`.smkt.vimana.core.planning.AheadKind
import `in`.smkt.vimana.ui.plan.eventWords
import `in`.smkt.vimana.ui.plan.leftWords
import `in`.smkt.vimana.ui.plan.rangeRows
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** The words on the Ahead view, with made-up figures. */
class AheadCardTest {
    private val day = LocalDate.of(2025, 2, 25)

    @Test fun saysWhatIsLeftOrHowFarPastZero() {
        assertEquals("₹40,000 left", leftWords(Paise.of("-40000")))
        assertEquals("Zero, plus ₹500", leftWords(Paise.of("500")))
    }

    @Test fun rangeRowsNameTheExitAndTheWayBackToZero() {
        val d = AheadDay(day, 30, Paise.of("900.40"), Paise.of("1010"), Paise.of("1200.60"), 20, Paise.of("1300"), 5)
        assertEquals(listOf("Middle 8 of 10 outcomes" to "900 to 1,201", "Ended below your exit, 950" to "20%", "Back to zero, 1,300 or above" to "5%"),
            rangeRows(d, Paise.of("950"), Paise.of("1000")))
        assertEquals("Back to zero, 1,300 or below", rangeRows(d, Paise.of("950"), Paise.of("1400")).last().first)
    }

    @Test fun withoutAnExitOrAWayToZeroThoseRowsAreLeftOut() =
        assertEquals(1, rangeRows(AheadDay(day, 30, Paise.of("900"), Paise.of("1010"), Paise.of("1200"), null, null, null), null, Paise.of("1000")).size)

    @Test fun datesSayHowSureTheyAre() {
        assertEquals("your puts end" to "Fixed", eventWords(AheadEvent(day, AheadKind.OPTIONS_END, setOf(InstrumentType.PUT))))
        assertEquals("your contracts end" to "Fixed",
            eventWords(AheadEvent(day, AheadKind.FUTURES_END, setOf(InstrumentType.PUT, InstrumentType.FUTURE))))
        assertEquals("Union Budget" to "Usual date", eventWords(AheadEvent(day, AheadKind.BUDGET)))
    }
}
