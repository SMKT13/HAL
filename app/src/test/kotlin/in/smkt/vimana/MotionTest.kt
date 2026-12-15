package `in`.smkt.vimana

import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.ui.common.RollingText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MotionTest {
    @get:Rule val rule = createComposeRule()
    private val value = mutableLongStateOf(100)
    private val MID = 100L

    private fun show() = rule.setContent {
        MaterialTheme { RollingText(value.longValue, "₹${value.longValue}", MaterialTheme.typography.titleLarge) }
    }

    @Test fun aRiseRollsBothFiguresBrieflyThenSettlesOnTheNewOne() {
        show()
        rule.mainClock.autoAdvance = false
        value.longValue = 120
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(MID)
        // Mid-roll both figures are on screen: the old one leaving, the new one arriving.
        assertEquals(1, rule.onAllNodesWithText("₹100").fetchSemanticsNodes().size)
        assertEquals(1, rule.onAllNodesWithText("₹120").fetchSemanticsNodes().size)
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(0, rule.onAllNodesWithText("₹100").fetchSemanticsNodes().size)
        rule.onNodeWithText("₹120").assertIsDisplayed()
    }

    @Test fun withAnimationsRemovedTheNewFigureShowsAtOnce() {
        Settings.Global.putFloat(ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        show()
        rule.mainClock.autoAdvance = false
        value.longValue = 80
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(MID)
        assertEquals(0, rule.onAllNodesWithText("₹100").fetchSemanticsNodes().size)
        rule.onNodeWithText("₹80").assertIsDisplayed()
    }
}
