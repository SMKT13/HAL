package `in`.smkt.vimana

import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.db.CandleEntity
import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.VimanaUi
import `in`.smkt.vimana.ui.theme.VimanaTheme
import `in`.smkt.vimana.ui.vimanaViewModelFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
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
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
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
            // Most tests here visit the extra tools; extraToolsOffHideIdeasAndCompanyExtras turns them off.
            container.settings.setShowExtras(true)
        }
        rule.setContent { VimanaTheme(ThemeMode.AMOLED) { VimanaUi(vimanaViewModelFactory(container)) } }
    }
    /**
     * Destroys the activity, lets the work it started finish, then closes the database. Work still running from the
     * destroyed screen (a cancelled flow mid-query on Dispatchers.Default, "mark all read" on leaving Alerts) used to hit
     * a closed or reset database and fail the next test (seen in 1.9.1 and 1.12.1).
     */
    @After fun tearDown() {
        rule.activityRule.scenario.close()
        settleAfterScreenClosed()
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
        rule.onNodeWithText("Position").performClick()
        waitForText("42,480")
        rule.onNodeWithText("Add trade", useUnmergedTree = true).assertExists()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("2 lots bought at", substring = true))
        assertClickablesLabelled()
    }

    @Test fun tappingAPositionShowsItsActionsOnTheCard() {
        rule.onNodeWithText("Position").performClick()
        waitForText("42,480")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("2 lots bought at", substring = true))
        assertTrue(rule.onAllNodesWithText("Manage").fetchSemanticsNodes().isEmpty())
        rule.onAllNodesWithText("2 lots bought at", substring = true)[0].performClick()
        waitForText("Manage")
        // The fixture has no trade plans, so the card offers to add one and flags the missing plan.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Add plan"))
        rule.onNodeWithText("Days left").assertExists()
        assertClickablesLabelled()
        // The full position sheet is still one tap away.
        rule.onNodeWithText("Manage").performClick()
        waitForText("Trades in this position")
    }

    private fun openTool(title: String) {
        rule.waitUntil(10_000) { rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(title))
        rule.onNodeWithText(title).performClick()
        rule.waitForIdle()
    }

    /** Back to Position, which keeps its place in the list; which it finds again by its scroll position. */
    private fun back() { rule.onNodeWithContentDescription("Back").performClick(); rule.waitUntil(10_000) { rule.onAllNodesWithText("Journal").fetchSemanticsNodes().isNotEmpty() } }

    @Test fun positionLeadsWithThePriceLadder() {
        rule.onNodeWithText("Position").performClick()
        waitForText("Where you stand")
        // The fixture: 300 futures at 4,927.35 with 300 of the 4400 put at 29.45.
        rule.onNodeWithContentDescription("If HAL ends at 4,956.80: You break even, ₹0").assertExists()
        rule.onNodeWithContentDescription("If HAL ends at 4,400.00: Loss stops here, −₹1,67,040").assertExists()
        assertClickablesLabelled()
    }

    /** Everything that was on Portfolio's Positions, Risk and Plans pages is still there, one tap under Position. */
    @Test fun positionToolsHoldWhatRiskAndPlansHeld() {
        rule.onNodeWithText("Position").performClick()
        waitForText("42,480")
        assertTrue(rule.onAllNodesWithText("Trade history").fetchSemanticsNodes().isEmpty())
        for ((tool, card) in listOf("What if HAL moves" to "Payoff chart and table", "Hedge" to "Maximum expiry loss", "Roll to a later month" to "No roll due yet",
            "Position details" to "Net theta (₹ per day)", "Trade plans" to "New plan with entry")) {
            openTool(tool)
            rule.waitUntil(10_000) { rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty() &&
                runCatching { rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText(card)) }.isSuccess }
            assertClickablesLabelled()
            back()
        }
        rule.onNodeWithText("Journal").performClick()
        waitForText("Month by month")
        assertClickablesLabelled()
        // Everything that was on the long Journal page is one tap under the new tab.
        for ((page, card) in listOf("Year by year" to "No closed trades yet", "Day calendar" to "P&L calendar", "What cost you most" to "all closed trades",
            "Every trade" to "Trade history")) {
            openTool(page)
            waitForText(card)
            assertClickablesLabelled()
            back()
        }
    }

    /** A long history: every entry can be reached, one financial year at a time, and the import can be undone from the same page. */
    @Test fun aLongHistoryIsShownByYearAndCanBeUndone() {
        val rows = (0 until 130).flatMap { i ->
            val day = LocalDate.of(2024, 4, 1).plusDays(i.toLong()) // 2024-25
            listOf("$day,FUT,2024-10-31,BUY,150,${1000 + i},10,150", "$day,FUT,2024-10-31,SELL,150,${1001 + i},10,150")
        } + listOf("2025-04-01,PE,2025-04-24,BUY,150,20,10,150", "2025-04-02,PE,2025-04-24,SELL,150,10,10,150")
        val csv = "date,type,expiry,strike,side,quantity,price,charges,lot_size\n" +
            rows.joinToString("\n") { it.split(",").let { c -> (c.take(3) + (if (c[1] == "PE") "4000" else "") + c.drop(3)).joinToString(",") } }
        runBlocking { container.portfolio.import(csv) }
        rule.onNodeWithText("Journal").performClick()
        openTool("Year by year")
        waitForText("131 closed trades") // all years together
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("2024-25"))
        waitForText("+₹16,900") // 130 × (₹150 − ₹20)
        back()
        openTool("Every trade")
        waitForText("Latest import")
        // The setup's open positions are the newest year; the older ones are one tap away.
        rule.onNodeWithText("2024-25").performClick()
        waitForText("260 entries")
        rule.onNodeWithText("Show").performClick()
        val list = rule.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("BUY 150 HAL FUT 31 OCT @ 1,000.00", substring = true)) // the very first entry
        list.performScrollToNode(hasText("Undo this import"))
        rule.onNodeWithText("Undo this import").performClick()
        waitForText("Undo this import?")
        rule.onNodeWithText("closed one of these positions by hand", substring = true).assertExists()
        rule.onNodeWithText("Undo import").performClick()
        val left = runBlocking { withTimeout(5_000) { container.portfolio.state.first { it.transactions.size == 2 } } }
        assertEquals(2, left.transactions.size) // the setup's own positions stay
        waitForText("Import undone")
    }

    @Test fun aClosedTradeCanBeTaggedFromJournal() {
        runBlocking {
            container.portfolio.import("""
                date,type,expiry,strike,side,quantity,price,lot_size,charges
                ${LocalDate.now()},CE,$expiry,5000,BUY,150,60,150,40
                ${LocalDate.now()},CE,$expiry,5000,SELL,150,50,150,40
            """.trimIndent())
        }
        rule.onNodeWithText("Journal").performClick()
        waitForText("Your lowest point so far")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("What went wrong? Add a tag", substring = true))
        rule.onNodeWithText("What went wrong? Add a tag", substring = true).performClick()
        waitForText("Tag this trade")
        rule.onNodeWithText("Tag this trade").performClick()
        waitForText("Late exit")
        rule.onNodeWithText("Late exit").performClick()
        waitForText("· Late exit")
        assertClickablesLabelled()
    }

    @Test fun askOpensFromEveryScreenAndKeepsWhatYouTyped() {
        waitForText("Still to recover")
        for (tab in listOf("Position", "Market", "Ideas", "Journal")) {
            rule.onNodeWithText(tab).performClick()
            rule.waitForIdle()
            rule.onNodeWithText("Ask").assertIsDisplayed()
        }
        openTool("Every trade")
        rule.onNodeWithContentDescription("Ask").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasSetTextAction()).performTextInput("half a question")
        // Back returns to the page Ask was opened from, and the draft is still there next time.
        rule.onNodeWithContentDescription("Back").performClick()
        waitForText("Trade history")
        rule.onNodeWithContentDescription("Ask").performClick()
        waitForText("half a question")
    }

    @Test fun anEarlierChatCanBeOpenedAgain() {
        runBlocking {
            fun m(chat: Long, role: String, text: String, at: Long) =
                `in`.smkt.vimana.data.db.ChatMessageEntity(conversationId = chat, role = role, text = text, mode = "STANDARD", provider = "LOCAL", sharedPortfolio = false, atMillis = at)
            listOf(m(1, "USER", "First old question", 1), m(1, "ASSISTANT", "First old answer", 2), m(1, "USER", "Second line", 3),
                m(2, "USER", "Newer question", 4), m(2, "ASSISTANT", "Newer answer", 5)).forEach { db.chat().insert(it) }
        }
        rule.onNodeWithText("Ask").performClick()
        waitForText("Newer answer")
        rule.onNodeWithText("Past chats").performClick()
        waitForText("First old question")
        rule.onNodeWithText("First old question").performClick()
        waitForText("First old answer")
        assertTrue(rule.onAllNodesWithText("Newer answer").fetchSemanticsNodes().isEmpty())
    }

    @Test fun theFuturesExitLevelCanBeSetFromPosition() {
        rule.onNodeWithText("Position").performClick()
        waitForText("42,480")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("price alert", substring = true))
        rule.onNodeWithText("price alert", substring = true).performClick()
        waitForText("Price alert for")
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("4700")
        rule.onNodeWithText("Save").performClick()
        waitForText("Alerts you if HAL falls to it")
        waitForText("4,700.00")
    }

    @Test fun lossRecoveryLivesOnTodayTab() {
        waitForText("Still to recover")
        rule.onNodeWithText("Set your lifetime loss", substring = true).performClick()
        waitForText("Loss recovery")
        // The card is taller than what is left of a small test screen under the desk header, so bring its button into view too.
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Set lifetime loss"))
        rule.onNodeWithText("Set lifetime loss").assertIsDisplayed()
        openTool("How you got here")
        waitForText("Month by month")
    }

    /** 1.24.0: the open trades, 42,480 down here, count towards what is left on a line of their own. */
    @Test fun todaySaysWhatIsLeftWithOpenTradesCounted() {
        waitForText("Still to recover")
        waitForText("₹42,480 with open MTM") // nothing booked yet
        runBlocking { container.portfolio.addAdjustment(LocalDate.now().minusDays(1), Paise.of("-100000"), "Sample loss") }
        waitForText("₹1,00,000")
        waitForText("₹1,42,480 with open MTM")
    }

    /** 1.24.0: every way out of the trade is set in one place, on Position. */
    @Test fun yourClosingPriceExitIsSetOnPosition() {
        rule.onNodeWithText("Position").performClick()
        waitForText("42,480")
        openTool("Exit on a closing price")
        waitForText("Save")
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("4100")
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("4000")
        waitForText("Fill in both step-up prices")
        rule.onAllNodes(hasSetTextAction())[1].performTextClearance()
        rule.onNodeWithText("Save").performClick()
        waitForText("Close below 4,100")
        rule.onNodeWithText("Exit on a closing price").performClick()
        waitForText("Turn off")
        rule.onNode(hasSetTextAction() and hasText("4100")).assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertClickablesLabelled()
        runBlocking { container.settings.setClosingLevels(null) } // the store outlives this test
    }

    /** 1.24.0: Journal opens with your result over time once something is booked, and its rows lead on. */
    @Test fun journalLeadsWithWhatIsBooked() {
        runBlocking {
            container.portfolio.import("date,type,expiry,strike,side,quantity,price,charges,lot_size,notes,ref\n" +
                "2025-05-12,FUT,2025-05-29,,BUY,150,4700,0,150,Sample,p-B\n2025-05-23,FUT,2025-05-29,,SELL,150,4690,0,150,Sample,p-S")
        }
        rule.onNodeWithText("Journal").performClick()
        waitForText("Your lowest point so far")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("What hurt"))
        assertClickablesLabelled()
        rule.onNodeWithText("What hurt").performClick()
        waitForText("2025-26")
    }

    /** 1.23.0: What if HAL moves answers for the price on the slider, and the payoff chart and table are one tap further. */
    @Test fun whatIfSaysWhatIsLeftAtThePriceOnTheSlider() {
        rule.onNodeWithText("Position").performClick()
        waitForText("42,480")
        openTool("What if HAL moves")
        waitForText("If HAL is at 4,810")
        rule.onNodeWithContentDescription("HAL price").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(5000f) }
        waitForText("If HAL is at 5,000")
        // 300 futures from 4,927.35 make 21,795; the puts, 8,835, end worthless.
        waitForText("Zero, plus ₹12,960")
        waitForText("Needs about a year of daily HAL prices")
        assertClickablesLabelled()
        openTool("Payoff chart and table")
        rule.waitUntil(10_000) { runCatching { rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Stress test")) }.isSuccess }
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
        // Since 1.12.0 the company cards have their own page and start open.
        rule.onNodeWithText("Company").performClick()
        rule.waitForIdle()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Defence peers"))
        val header = androidx.compose.ui.test.hasStateDescription("Expanded") and hasText("Defence peers")
        rule.onNode(header).performClick()
        rule.waitForIdle()
        rule.onNode(androidx.compose.ui.test.hasStateDescription("Collapsed") and hasText("Defence peers")).assertExists()
        val prefs = ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSharedPreferences("vimana_ui", android.content.Context.MODE_PRIVATE)
        assertTrue(!prefs.getBoolean("market.open.Defence peers", true))
        assertClickablesLabelled()
    }

    @Test fun marketLeadsWithThePriceAndOpensTheRestOneTapAway() {
        // Sixty rising daily bars around the fixture's prices, so the chart has something to draw.
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        val bars = (0L until 60L).map { i ->
            val p = 4_600.0 + i * 5
            CandleEntity(MarketKeys.SPOT, "1d", now - (60 - i) * day, p, p + 20, p - 20, p + 5, 1_000, null, "Test", now)
        }
        runBlocking { container.database.market().upsertCandles(bars) }
        rule.onNodeWithText("Market").performClick()
        waitForText("Hindustan Aeronautics")
        waitForText("Your levels")
        assertTrue(rule.onAllNodesWithText("Assessment").fetchSemanticsNodes().isEmpty())
        // The levels the owner holds are named in the chart's description too, for TalkBack.
        rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription("Your levels: ", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Your levels").performScrollTo().performClick()
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithContentDescription("Your levels: ", substring = true).fetchSemanticsNodes().isEmpty())
        // Price zones moved here from Today.
        for ((page, card) in listOf("Support and resistance" to "Price zones", "Indicators" to "Assessment",
            "Futures, Nifty and VIX" to "HAL session", "Price history" to "Price history")) {
            openTool(page)
            waitForText(card)
            assertClickablesLabelled()
            back()
        }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Options").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Options").performClick()
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("Your levels").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Company").performClick()
        waitForText("Defence peers")
        assertClickablesLabelled()
    }

    @Test fun extraToolsOffHideIdeasAndCompanyExtras() {
        runBlocking { container.settings.setShowExtras(false) }
        waitForText("Still to recover")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Ideas").fetchSemanticsNodes().isEmpty() }
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Do next", substring = true))
        assertTrue(rule.onAllNodesWithText("Today's idea").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Market").performClick()
        waitForText("Hindustan Aeronautics")
        rule.onNodeWithText("Company").performClick()
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("Defence peers").fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithText("Shareholding and order book").fetchSemanticsNodes().isEmpty())
        // Turning them back on brings the tab back.
        runBlocking { container.settings.setShowExtras(true) }
        waitForText("Ideas")
        rule.onNodeWithText("Ideas").performClick()
        waitForText("Experimental")
        assertClickablesLabelled()
    }

    @Test fun ideasPagesSplitTodayRecordAndTools() {
        rule.onNodeWithText("Ideas").performClick()
        waitForText("Experimental")
        assertTrue(rule.onAllNodesWithText("Backtest lab").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Track record").performClick()
        waitForText("Tracker dashboard")
        // Moved from Today in 1.13.0.
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Best time for each briefing"))
        rule.onNodeWithText("Tools").performClick()
        rule.waitForIdle()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Backtest lab"))
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Charges per trade"))
        assertClickablesLabelled()
    }

    @Test fun todayIsShorterAndItsCardsMovedOneTapAway() {
        waitForText("Still to recover")
        assertTrue(rule.onAllNodesWithText("Size check").fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithText("Price zones").fetchSemanticsNodes().isEmpty())
        // The loss-at-stop check is now under Position, with the trend rule's size.
        rule.onNodeWithText("Position").performClick()
        waitForText("42,480")
        openTool("Size a new trade")
        waitForText("Size a trade")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Loss at your stop"))
        back()
        assertTrue(rule.onAllNodesWithText("30-day mark-to-market").fetchSemanticsNodes().isEmpty())
        openTool("Position details")
        waitForText("Lifetime")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("30-day mark-to-market"))
    }

    @Test fun alertsScreenHasInboxAndPriceAlerts() {
        rule.onNodeWithContentDescription("Notifications", substring = true).performClick()
        waitForText("Inbox")
        rule.onNodeWithText("Price alerts").performClick()
        waitForText("No price alerts")
        assertClickablesLabelled()
    }

    @Test fun settingsGathersYourRules() {
        rule.onNodeWithContentDescription("Settings").performClick()
        waitForText("Your rules")
        for (row in listOf("Monthly loss cap", "Recovery target month", "Exit on a closing price", "Trading capital", "Your rules in words")) rule.onNodeWithText(row).assertExists()
        // The risk value itself is not checked: the settings store is shared by tests in one run, and another test may change it.
        rule.onNodeWithText("risk per trade", substring = true).assertExists()
        assertClickablesLabelled()
        openTool("Your rules in words")
        waitForText("One rule per line")
        rule.onNode(hasSetTextAction()).performTextInput("Two lots at most")
        rule.onNodeWithText("Save").performClick()
        waitForText("1 line")
        runBlocking { container.settings.setMyRules(null) } // the store outlives this test
        openTool("Cost method")
        waitForText("Weighted average")
        rule.onNodeWithText("FIFO").assertExists()
    }

    @Test fun everySettingsPageOpensFromTheList() {
        rule.onNodeWithContentDescription("Settings").performClick()
        waitForText("Your rules")
        for ((page, inside) in listOf("Upstox market data" to "Analytics token", "Gemini and privacy" to "Keep conversation history",
            "Backup and restore" to "Create backup", "Alerts and widget" to "Phone notifications", "App lock" to "Unlock with fingerprint",
            "Appearance" to "AMOLED black", "Extra tools" to "Show extra tools")) {
            openTool(page)
            waitForText(inside)
            assertClickablesLabelled()
            rule.onNodeWithContentDescription("Back").performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test fun todayShowsRuleChecksAndHandsQuestionToAskWithoutSending() {
        waitForText("Still to recover")
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Do next", substring = true))
        // The fixture has open positions and no trade plans, so each is flagged.
        assertClickablesLabelled()
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("has no stop-loss plan", substring = true))
        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Today's idea"))
        rule.onNodeWithText("Ask").performClick()
        waitForText("Explain my Today page")
        rule.onNodeWithText("Explain my Today page").performScrollTo().performClick()
        waitForText("Explain my Today tab")
        // Prefilled only: no answer appears until the owner presses Send.
        assertTrue(rule.onAllNodesWithText("Answered on this device", substring = true).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithContentDescription("Send").performClick()
        // Sent straight after Ask opens: the answer must still appear (Ask waits for its history to load).
        rule.waitUntil(30_000) { rule.onAllNodesWithText("Answered on this device", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }
}
