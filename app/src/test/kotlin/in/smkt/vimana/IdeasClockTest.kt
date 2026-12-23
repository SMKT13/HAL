package `in`.smkt.vimana

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.PaperTest
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.ui.signals.IdeasHeader
import `in`.smkt.vimana.ui.signals.paperText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZonedDateTime

/** The Ideas header clock moves on while the screen stays open (review 2026-12-18: it stayed at the first minute drawn). */
@RunWith(RobolectricTestRunner::class)
class IdeasClockTest {
    @get:Rule val rule = createComposeRule()

    @Test fun headerClockMovesOnWithoutAnyDataChange() {
        var now = ZonedDateTime.of(2026, 12, 18, 9, 50, 0, 0, IST)
        rule.mainClock.autoAdvance = false
        rule.setContent { MaterialTheme { IdeasHeader(null, PaperTest.of(emptyList()), busy = false, msg = null, onUpdate = {}, clock = { now }) } }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("18 Dec 2026, 09:50 IST").assertExists()
        now = now.plusMinutes(1)
        rule.mainClock.advanceTimeBy(31_000)
        rule.onNodeWithText("18 Dec 2026, 09:51 IST").assertExists()
    }

    @Test fun paperTextNeverPresentsAnUnprovenAverageAsAProfit() {
        val head = "Paper only until 60 morning ideas are positive after charges. "
        assertEquals(head + "0 of 60 counted, one per trading day.", paperText(PaperTest.of(emptyList())))
        fun text(low: Long?, high: Long?) = paperText(PaperTest(20, Paise(600_000), Paise(30_000), low?.let(::Paise), high?.let(::Paise)))
        assertTrue(text(null, null), text(null, null).endsWith("too few to say more."))
        assertTrue(text(-300_000, 360_000), text(-300_000, 360_000).endsWith("so a profit is not shown yet."))
        assertTrue(text(10_000, 50_000), text(10_000, 50_000).contains("likely between"))
    }
}
