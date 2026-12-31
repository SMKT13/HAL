package `in`.smkt.vimana

import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.RealisedEvent
import `in`.smkt.vimana.core.journal.ResultStory
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.RealisedKind
import `in`.smkt.vimana.core.portfolio.RealisedRow
import `in`.smkt.vimana.ui.plan.pastHead
import `in`.smkt.vimana.ui.plan.pastNote
import `in`.smkt.vimana.ui.plan.pastRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The words on the Past view, with made-up trades. */
class PastCardTest {
    private fun row(date: String, type: InstrumentType, net: String) =
        RealisedRow(LocalDate.parse(date), "HAL", 150, true, Paise.of(net), Paise.ZERO, RealisedKind.SQUARE_OFF, 1, type)
    private fun story(vararg rows: RealisedRow) = ResultStory.of(rows.map { RealisedEvent(it.date, it.net, null) }, rows.toList())!!

    @Test fun saysWhatWasWonBackAndWhatHelpedAndHurt() {
        val s = story(row("2025-01-02", InstrumentType.FUTURE, "-4000"), row("2025-05-02", InstrumentType.PUT, "-1000"), row("2025-06-02", InstrumentType.FUTURE, "2000"))
        assertEquals("Won back since 2 May 2025", pastHead(s).title)
        assertEquals("That is 40% of the ₹5,000 you were down.", pastHead(s).detail)
        assertEquals(listOf("What worked" to "Futures in 2025-26, 1 trade", "What hurt" to "Futures in 2024-25, 1 trade", "What your puts cost" to "1 trade, all years"),
            pastRows(s).map { it.title to it.detail })
    }

    @Test fun atTheLowestPointNothingIsWonBack() =
        assertEquals("Your lowest point so far", pastHead(story(row("2025-01-02", InstrumentType.FUTURE, "-4000"))).title)

    @Test fun neverBelowZeroShowsWhatIsBooked() =
        assertEquals("Booked so far", pastHead(story(row("2025-01-02", InstrumentType.FUTURE, "4000"))).title)

    @Test fun putsThatPaidAreNotCalledACost() =
        assertEquals("What your puts made", pastRows(story(row("2025-01-02", InstrumentType.PUT, "4000"))).single().title)

    @Test fun theEnteredLossIsExplained() {
        val s = ResultStory.of(listOf(RealisedEvent(LocalDate.parse("2025-01-02"), Paise.of("-700"), LossRecovery.CARRIED_FORWARD)), emptyList())!!
        assertTrue(pastNote(s).contains("−₹700 from your lifetime loss entry"))
    }
}
