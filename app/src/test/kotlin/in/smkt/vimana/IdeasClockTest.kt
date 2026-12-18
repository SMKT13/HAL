package `in`.smkt.vimana

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.ui.signals.IdeasHeader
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
        rule.setContent { MaterialTheme { IdeasHeader(null, 0, busy = false, msg = null, onUpdate = {}, clock = { now }) } }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("18 Dec 2026, 09:50 IST").assertExists()
        now = now.plusMinutes(1)
        rule.mainClock.advanceTimeBy(31_000)
        rule.onNodeWithText("18 Dec 2026, 09:51 IST").assertExists()
    }
}
