package `in`.smkt.vimana

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import `in`.smkt.vimana.ui.notifications.OnLeave
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Alerts are marked read when the owner leaves Notifications, not when the phone is turned (review finding #10). */
@RunWith(RobolectricTestRunner::class)
class NotificationsLeaveTest {
    @get:Rule val rule = createComposeRule()

    @Test fun rotationDoesNotMarkReadButLeavingDoes() {
        var shown by mutableStateOf(true)
        var rotating = false
        var marked = 0
        rule.setContent { if (shown) OnLeave(changingConfig = { rotating }, onLeave = { marked++ }) }
        rotating = true; shown = false; rule.waitForIdle()
        assertEquals(0, marked)
        rotating = false; shown = true; rule.waitForIdle()
        shown = false; rule.waitForIdle()
        assertEquals(1, marked)
    }
}
