package `in`.smkt.vimana

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.ui.leaveIdeas
import `in`.smkt.vimana.ui.portfolio.PlanDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/** Small regressions found in the 1.13.0 review. */
@RunWith(RobolectricTestRunner::class)
class ReviewFixesTest {
    @get:Rule val rule = createComposeRule()

    @Test fun ideasIsLeftOnlyOnceTheSwitchIsKnownToBeOff() {
        assertFalse("still loading", leaveIdeas(null, "signals"))
        assertFalse(leaveIdeas(true, "signals"))
        assertTrue(leaveIdeas(false, "signals"))
        assertFalse(leaveIdeas(false, "plan"))
    }

    @Test fun addPlanOnAHeldPositionSaysTheQuantityWillGrow() {
        rule.setContent { PlanDialog(onDismiss = {}, held = "long 150 HAL FUT") { emptyList() } }
        rule.onNodeWithText("Saving also records the entry below as a new trade.").assertExists()
        rule.onNodeWithText("You already hold long 150 HAL FUT. Saving adds this quantity on top of it.").assertExists()
    }

    @Test fun shortAmountsKeepADecimalPointInEveryPhoneLanguage() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("12.5 L", IndianFormat.compact(1_250_000L))
        } finally { Locale.setDefault(before) }
    }
}
