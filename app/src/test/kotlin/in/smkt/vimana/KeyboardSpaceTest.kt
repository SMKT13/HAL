package `in`.smkt.vimana

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.VimanaUi
import `in`.smkt.vimana.ui.theme.VimanaTheme
import `in`.smkt.vimana.ui.vimanaViewModelFactory
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** With the keyboard open, fields and results stay above it and no empty strip is left (Android skills check, 2026-12-26). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xxhdpi")
class KeyboardSpaceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: VimanaDatabase

    @Before fun open() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).build()
        val container = AppContainer(app) { db }
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 84, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 72))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, KEYBOARD_PX))
            .setVisible(WindowInsetsCompat.Type.ime(), true).build()
        rule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets)) {
                VimanaTheme(ThemeMode.DARK) { VimanaUi(vimanaViewModelFactory(container)) }
            }
        }
        rule.waitUntil(WAIT) { rule.onAllNodesWithText("Still to recover").fetchSemanticsNodes().isNotEmpty() }
    }

    @After fun close() {
        rule.activityRule.scenario.close()
        settleAfterScreenClosed()
        db.close()
    }

    /** Space between the bottom of [node] and the top of the keyboard, in dp; negative when the keyboard covers it. */
    private fun gapDp(node: SemanticsNodeInteraction): Float {
        val n = node.fetchSemanticsNode()
        val keyboardTop = rule.onAllNodes(isRoot())[0].fetchSemanticsNode().size.height - KEYBOARD_PX
        return (keyboardTop - (n.positionInRoot.y + n.size.height)) / rule.density.density
    }

    @Test fun askBoxSitsRightAboveTheKeyboard() {
        rule.onNodeWithText("Ask").performClick()
        rule.waitUntil(WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        val gap = gapDp(rule.onNode(hasSetTextAction()))
        assertTrue("gap $gap dp", gap in 0f..16f)
    }

    @Test fun sizeATradeResultCanBeScrolledAboveTheKeyboard() {
        rule.onNodeWithText("Position").performClick()
        rule.waitUntil(WAIT) { rule.onAllNodesWithText("Open P&L").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Size a new trade"))
        rule.onNodeWithText("Size a new trade").performClick()
        rule.waitUntil(WAIT) { rule.onAllNodesWithText("Size a trade").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        val list = rule.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasText("Put qty"))
        listOf("Entry ₹" to "4800", "Stop ₹" to "4600", "Lot size" to "150", "Put premium ₹" to "20", "Put qty" to "150").forEach { (label, value) ->
            rule.onNode(hasText(label) and hasSetTextAction()).performTextReplacement(value)
        }
        list.performTouchInput { repeat(6) { swipeUp(durationMillis = 100) } }
        rule.waitForIdle()
        val gap = gapDp(rule.onNodeWithText("Worst case if stopped out", useUnmergedTree = true))
        assertTrue("gap $gap dp", gap >= 0f)
    }

    @Test fun settingsFieldsStayAboveTheKeyboard() {
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitUntil(WAIT) { rule.onAllNodesWithText("Upstox market data").fetchSemanticsNodes().isNotEmpty() }
        for ((page, label) in listOf("Upstox market data" to "Analytics token", "Gemini and privacy" to "Gemini API key", "Gemini and privacy" to "Model")) {
            rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(page))
            rule.onNodeWithText(page).performClick()
            rule.waitUntil(WAIT) { rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
            val field = hasText(label) and hasSetTextAction()
            rule.onNode(hasScrollToNodeAction()).performScrollToNode(field)
            rule.onNode(field).performSemanticsAction(SemanticsActions.RequestFocus)
            rule.waitForIdle()
            val gap = gapDp(rule.onNode(field))
            assertTrue("$label: gap $gap dp", gap >= 0f)
            rule.onNodeWithContentDescription("Back").performClick()
            rule.waitUntil(WAIT) { rule.onAllNodesWithText("Your rules").fetchSemanticsNodes().isNotEmpty() }
        }
    }

    private companion object {
        const val KEYBOARD_PX = 900
        const val WAIT = 15_000L
    }
}
