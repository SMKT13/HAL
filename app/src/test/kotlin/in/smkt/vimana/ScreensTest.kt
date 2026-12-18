package `in`.smkt.vimana

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.VimanaUi
import `in`.smkt.vimana.ui.theme.VimanaTheme
import `in`.smkt.vimana.ui.vimanaViewModelFactory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.performScrollTo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** Renders the real UI on an in-memory database and checks each screen plus basic accessibility. */
@RunWith(RobolectricTestRunner::class)
class ScreensTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private lateinit var db: VimanaDatabase
    private lateinit var container: AppContainer
    private val expiry = LocalDate.now().plusYears(1).withDayOfMonth(28)

    @Before fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).build()
        container = AppContainer(app) { db }
        runBlocking {
            container.portfolio.import("""
                date,type,expiry,strike,side,quantity,price,lot_size
                ${LocalDate.now()},FUT,$expiry,,BUY,300,4927.35,150
                ${LocalDate.now()},PE,$expiry,4400,BUY,300,29.45,150
            """.trimIndent())
            db.market().upsertQuotes(listOf(
                QuoteEntity("HAL:FUTURE:$expiry", 480520, null, null, null, null, "test", System.currentTimeMillis()),
                QuoteEntity("HAL:PUT:$expiry:440000", 1000, null, null, null, null, "test", System.currentTimeMillis()),
            ))
        }
        rule.setContent { VimanaTheme(ThemeMode.AMOLED) { VimanaUi(vimanaViewModelFactory(container)) } }
    }
    /** Destroys the activity first, so its view models stop reading before the database closes. */
    @After fun tearDown() {
        rule.activityRule.scenario.close()
        db.close()
    }

    private fun waitForText(t: String, substring: Boolean = true) =
        rule.waitUntil(10_000) { rule.onAllNodesWithText(t, substring = substring).fetchSemanticsNodes().isNotEmpty() }

    /** Every clickable element must have something for TalkBack to read. */
    private fun assertClickablesLabelled() {
        val unlabelled = mutableListOf<String>()
        fun visit(n: SemanticsNode) {
            val c = n.config
            if (c.getOrNull(SemanticsActions.OnClick) != null) {
                val text = c.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
                val desc = c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty()
                val childText = n.children.joinToString { ch -> ch.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty() }
                if (text.isBlank() && desc.isBlank() && childText.isBlank() && c.getOrNull(SemanticsProperties.EditableText) == null) unlabelled += n.toString()
            }
            n.children.forEach(::visit)
        }
        visit(rule.onRoot(useUnmergedTree = false).fetchSemanticsNode())
        assertTrue("Unlabelled clickables: $unlabelled", unlabelled.isEmpty())
    }

    @Test fun todayIsDefaultAndMarketShowsUnavailableInsteadOfZero() {
        waitForText("Still to recover")
        assertClickablesLabelled()
        rule.onNodeWithText("Market").performClick()
        waitForText("Hindustan Aeronautics")
        rule.onNodeWithText("Hindustan Aeronautics").assertIsDisplayed()
        // Missing values show a quiet dash that TalkBack reads as "Unavailable", never a zero.
        assertTrue(rule.onAllNodesWithContentDescription("Unavailable", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() ||
            rule.onAllNodesWithText("unavailable", substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty())
        assertClickablesLabelled()
    }

    @Test fun portfolioShowsFixturePnl() {
        rule.onNodeWithText("Portfolio").performClick()
        waitForText("42,480")
        rule.onNodeWithText("Add trade", useUnmergedTree = true).assertExists()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("2 lots", substring = true))
        assertClickablesLabelled()
    }

    @Test fun tappingAPositionShowsItsActionsOnTheCard() {
        rule.onNodeWithText("Portfolio").performClick()
        waitForText("42,480")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("2 lots", substring = true))
        assertTrue(rule.onAllNodesWithText("Manage").fetchSemanticsNodes().isEmpty())
        rule.onAllNodesWithText("2 lots", substring = true)[0].performClick()
        waitForText("Manage")
        // The fixture has no trade plans, so the card offers to add one and flags the missing plan.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Add plan"))
        rule.onNodeWithText("Days left").assertExists()
        assertClickablesLabelled()
        // The full position sheet is still one tap away.
        rule.onNodeWithText("Manage").performClick()
        waitForText("Trades in this position")
    }

    @Test fun portfolioSubTabsSplitTheSections() {
        rule.onNodeWithText("Portfolio").performClick()
        waitForText("42,480")
        assertTrue(rule.onAllNodesWithText("Trade history").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Risk").performClick()
        waitForText("Hedge")
        rule.onNodeWithText("Plans").performClick()
        waitForText("Trade plans")
        rule.onNodeWithText("Journal").performClick()
        waitForText("P&L calendar")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("What cost you most"))
        // The full records that used to be under History are at the bottom of Journal.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Trade history"))
        assertClickablesLabelled()
    }

    @Test fun lossRecoveryLivesOnTodayTab() {
        waitForText("Still to recover")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Loss recovery"))
        // The card is taller than what is left of a small test screen under the desk header, so bring its button into view too.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Set lifetime loss"))
        rule.onNodeWithText("Set lifetime loss").assertIsDisplayed()
    }

    @Test fun ideasTabIsLabelledExperimentalAndSaysWhatItNeeds() {
        rule.onNodeWithText("Ideas").performClick()
        waitForText("Experimental")
        rule.onNodeWithText("Experimental", substring = true).assertIsDisplayed()
        // The cards above the briefing change with the time of day, so scroll to it rather than assume it is on screen.
        rule.waitUntil(10_000) { rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("No briefing yet"))
    }

    @Test fun askAnswersFromLocalData() {
        rule.onNodeWithText("Ask").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("What is my open P&L?")
        rule.onNodeWithContentDescription("Send").performClick()
        waitForText("Answered on this device")
        assertTrue(rule.onAllNodesWithText("42,480", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertClickablesLabelled()
    }

    @Test fun askStarterChipAnswersThenOffersFollowUps() {
        rule.onNodeWithText("Ask").performClick()
        // The fixture holds positions, so a question about them is offered and answered from local data.
        waitForText("What is my open P&L?")
        rule.onNodeWithText("What is my open P&L?").performScrollTo().performClick()
        waitForText("Answered on this device")
        // Follow-ups come from the question just asked, and never repeat it.
        waitForText("What is my break-even and max loss?")
        assertTrue(rule.onAllNodesWithText("What is my open P&L?").fetchSemanticsNodes().size == 1) // only the sent bubble
        assertClickablesLabelled()
    }

    @Test fun marketCardsFoldAndRememberTheirState() {
        rule.onNodeWithText("Market").performClick()
        waitForText("Hindustan Aeronautics")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Defence peers"))
        val header = androidx.compose.ui.test.hasStateDescription("Collapsed") and hasText("Defence peers")
        rule.onNode(header).performClick()
        rule.waitForIdle()
        rule.onNode(androidx.compose.ui.test.hasStateDescription("Expanded") and hasText("Defence peers")).assertExists()
        val prefs = ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSharedPreferences("vimana_ui", android.content.Context.MODE_PRIVATE)
        assertTrue(prefs.getBoolean("market.open.Defence peers", false))
        assertClickablesLabelled()
    }

    @Test fun todayShowsRuleChecksAndHandsQuestionToAskWithoutSending() {
        waitForText("Still to recover")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Needs your attention"))
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Today's idea"))
        // The fixture has open positions and no trade plans, so each is flagged.
        assertClickablesLabelled()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Monthly loss cap"))
        rule.onNodeWithText("Off").assertIsDisplayed() // monthly cap is off by default
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("has no stop-loss plan", substring = true))
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Explain with Ask Vimana"))
        rule.onNodeWithText("Explain with Ask Vimana").performClick()
        waitForText("Explain my Today tab")
        // Prefilled only: no answer appears until the owner presses Send.
        assertTrue(rule.onAllNodesWithText("Answered on this device", substring = true).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithContentDescription("Send").performClick()
        // Sent straight after Ask opens: the answer must still appear (Ask waits for its history to load).
        rule.waitUntil(30_000) { rule.onAllNodesWithText("Answered on this device", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun settingsHasDataSourcesAndBackup() {
        rule.onNodeWithContentDescription("Settings").performClick()
        waitForText("Upstox market data")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Backup and restore"))
        rule.onNodeWithText("Backup and restore").assertIsDisplayed()
        assertClickablesLabelled()
    }
}
