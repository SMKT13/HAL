package `in`.smkt.vimana

import android.app.Application
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.analysis.Prefill
import `in`.smkt.vimana.ui.analysis.PrefillSaver
import `in`.smkt.vimana.ui.analysis.draft
import `in`.smkt.vimana.ui.common.CsvExportButton
import `in`.smkt.vimana.ui.common.rememberCsvPicker
import `in`.smkt.vimana.ui.lock.AppLock
import `in`.smkt.vimana.ui.lock.LockGate
import `in`.smkt.vimana.ui.portfolio.PlanForm
import `in`.smkt.vimana.ui.portfolio.JournalPage
import `in`.smkt.vimana.ui.portfolio.JournalPageScreen
import `in`.smkt.vimana.ui.portfolio.PortfolioScreen
import `in`.smkt.vimana.ui.portfolio.PositionTool
import `in`.smkt.vimana.ui.portfolio.PositionToolScreen
import `in`.smkt.vimana.ui.settings.SettingsPage
import `in`.smkt.vimana.ui.settings.SettingsPageScreen
import `in`.smkt.vimana.ui.settings.SettingsViewModel
import `in`.smkt.vimana.ui.theme.VimanaTheme
import `in`.smkt.vimana.ui.vimanaViewModelFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.LocalDate

/** The app lock takes the screens away after a minute in another app; open forms and chosen files must survive that. */
@RunWith(RobolectricTestRunner::class)
class LockKeepsWorkTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: VimanaDatabase
    private lateinit var container: AppContainer
    private var now = 1_000_000L
    private val lock = AppLock { now }
    private val expiry = LocalDate.now().plusYears(1).withDayOfMonth(28)
    private val far = expiry.plusMonths(1)
    private val gone = LocalDate.now().minusDays(20)

    /** Stands in for the system file picker: the test answers when it likes. */
    private val files = object : ActivityResultRegistry() {
        var request = -1
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            request = requestCode
        }
    }

    @Before fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).build()
        container = AppContainer(app) { db }
        lock.unlock()
    }

    @After fun tearDown() {
        rule.activityRule.scenario.close()
        settleAfterScreenClosed()
        db.close()
    }

    private fun show(content: @Composable () -> Unit) = rule.setContent {
        VimanaTheme(ThemeMode.DARK) {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides object : ActivityResultRegistryOwner {
                override val activityResultRegistry = files
            }) { LockGate(true, lock, { true }, null, {}, content) }
        }
    }

    private fun waitFor(text: String) =
        rule.waitUntil(5_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    /** 90 seconds in another app. Android hands over a picked file right after the app starts again, before it redraws. */
    private fun awayAndUnlock(result: Uri? = null) {
        rule.runOnUiThread {
            lock.onLeave(); now += 90_000; lock.onReturn()
            if (result != null) files.dispatchResult(files.request, result)
        }
        rule.waitForIdle()
        rule.onNodeWithText("Vimana is locked").assertExists()
        rule.runOnUiThread { lock.unlock() }
        rule.waitForIdle()
    }

    private fun tap(text: String) = rule.onAllNodes(hasText(text, substring = true) and hasClickAction())[0].performSemanticsAction(SemanticsActions.OnClick)
    private fun scrollTo(text: String) = rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

    private fun portfolio() {
        seedTrades()
        show { PortfolioScreen(vimanaViewModelFactory(container)) }
        waitFor("Open P&L")
    }

    private fun everyTrade() {
        seedTrades()
        show { JournalPageScreen(vimanaViewModelFactory(container), JournalPage.TRADES) }
        waitFor("Trade history")
    }

    private fun seedTrades() {
        runBlocking {
            val errors = container.portfolio.import("""
                date,type,expiry,strike,side,quantity,price,lot_size
                ${LocalDate.now()},FUT,$expiry,,BUY,300,4927.35,150
                ${gone.minusDays(5)},PE,$gone,4400,BUY,150,29.45,150
            """.trimIndent())
            check(errors.toString().isNotEmpty())
            db.market().upsertQuotes(listOf(expiry, far).map {
                QuoteEntity("HAL:FUTURE:$it", 480520, null, null, null, null, "test", System.currentTimeMillis())
            })
        }
    }

    /** Types into the first field called [field], goes away, and expects the same form with the same text. */
    private fun typedTextSurvives(title: String, field: String, typed: String = "5123") {
        waitFor(title)
        rule.onAllNodes(hasText(field, substring = true) and hasSetTextAction())[0].performTextReplacement(typed)
        awayAndUnlock()
        waitFor(title)
        rule.onNode(hasText(typed) and hasSetTextAction()).assertExists()
    }

    private fun openPosition() {
        scrollTo("2 lots bought at"); tap("2 lots bought at"); waitFor("Manage")
    }

    @Test fun editTradeForm() {
        everyTrade()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Add historical P&L"))
        rule.onAllNodes(hasText("Show") and hasClickAction()).let { it[it.fetchSemanticsNodes().size - 1] }.performClick()
        waitFor("Void")
        tap("Edit")
        typedTextSurvives("Edit trade", "Price per unit")
    }

    @Test fun voidTradeForm() {
        everyTrade()
        rule.onAllNodes(hasText("Show") and hasClickAction()).let { it[it.fetchSemanticsNodes().size - 1] }.performClick()
        waitFor("Void")
        tap("Void")
        typedTextSurvives("Void transaction", "Reason", "typed twice")
    }

    @Test fun settleForm() {
        portfolio()
        scrollTo("Settle"); tap("Settle")
        typedTextSurvives("Settle at expiry", "Final settlement price")
    }

    @Test fun priceAlertForm() {
        portfolio(); openPosition()
        tap("Manage"); waitFor("Add price alert"); tap("Add price alert")
        typedTextSurvives("Price alert for", "HAL price")
    }

    /** Review 2026-12-26: with many trades on one contract the sheet's last actions could not be reached. */
    @Test fun manageSheetReachesItsLastActionWithManyTrades() {
        runBlocking {
            repeat(12) { container.portfolio.add(Transaction(0, Instrument("HAL", InstrumentType.FUTURE, expiry, lotSize = 150), Side.BUY, 150,
                Paise.of("4900"), LocalDate.now().minusDays(it + 1L))) }
        }
        portfolio()
        scrollTo("14 lots bought at"); tap("14 lots bought at"); waitFor("Manage")
        tap("Manage"); waitFor("Trades in this position")
        rule.onNodeWithText("Remove position (entered by mistake)").performScrollTo().assertIsDisplayed()
    }

    @Test fun rollOverForm() {
        portfolio(); openPosition()
        tap("Manage"); waitFor("Roll over to next expiry"); tap("Roll over to next expiry")
        typedTextSurvives("Closes all 300 qty", "Exit price")
    }

    @Test fun positionSheetAndClosePositionForm() {
        portfolio(); openPosition()
        tap("Manage"); waitFor("Close / reduce")
        awayAndUnlock()
        waitFor("Close / reduce"); tap("Close / reduce")
        typedTextSurvives("Close position", "Price per unit")
    }

    @Test fun planExitAndNoteForms() {
        runBlocking {
            val f = PlanForm(LocalDate.now().toString(), "FUT", expiry.toString(), "", "LONG", "150", "4900", "4800", "5000", "5100", "", "150", "Breakout", "")
            val p = checkNotNull(f.toPlan().first)
            container.plans.create(p.plan, p.instrument, f.date(), p.qty, p.charges, "")
        }
        show { PositionToolScreen(vimanaViewModelFactory(container), PositionTool.PLANS) }
        waitFor("Record exit"); tap("Record exit")
        typedTextSurvives("Record exit for plan", "Exit price")
        tap("Cancel"); rule.waitForIdle()
        tap("Journal note")
        typedTextSurvives("Journal: plan", "Note", "held too long")
    }

    @Test fun aSavedFormStaysClosed() {
        portfolio()
        scrollTo("Settle"); tap("Settle"); waitFor("Settle at expiry")
        tap("Cancel"); rule.waitForIdle()
        awayAndUnlock()
        waitFor("Open P&L")
        rule.onNodeWithText("Settle at expiry").assertDoesNotExist()
    }

    @Test fun marketTrackForm() {
        val p = Prefill("Track 5300 PE", draft("PE", expiry, Paise.of("5300"), 150), Paise.of("104.35"))
        var seen: Prefill? = null
        show {
            var picked by rememberSaveable(stateSaver = PrefillSaver) { mutableStateOf<Prefill?>(null) }
            Button({ picked = p }) { Text("Pick") }
            seen = picked
        }
        rule.onNodeWithText("Pick").performClick()
        awayAndUnlock()
        assertEquals(p, seen)
    }

    @Test fun chosenBackupFileStillAsksForItsPassword() {
        val settings = SettingsViewModel(container)
        show { SettingsPageScreen(settings, SettingsPage.BACKUP) }
        scrollTo("Create backup")
        rule.onNodeWithText("Restore").performClick()
        awayAndUnlock(Uri.parse("content://test/backup.vbak"))
        waitFor("Backup password")
    }

    @Test fun createBackupPasswordPromptComesBackEmpty() {
        val settings = SettingsViewModel(container)
        show { SettingsPageScreen(settings, SettingsPage.BACKUP) }
        scrollTo("Create backup")
        rule.onNodeWithText("Create backup").performClick()
        waitFor("Repeat password")
        awayAndUnlock()
        waitFor("Repeat password")
    }

    @Test fun chosenCsvIsStillImported() {
        // A slow file (Google Drive, say): it is still being read when the lock takes the screen away.
        val uri = Uri.parse("content://test/in.csv")
        shadowOf(rule.activity.contentResolver).registerInputStreamSupplier(uri) { Thread.sleep(500); "a,b".byteInputStream() }
        var text: String? = null
        show {
            val picker = rememberCsvPicker { text = it }
            Button({ picker.launch(arrayOf("text/*")) }) { Text("Import") }
        }
        rule.onNodeWithText("Import").performClick()
        awayAndUnlock(uri)
        rule.waitUntil(5_000) { rule.waitForIdle(); text != null }
        assertEquals("a,b", text)
    }

    /** The check before an import is still there after unlocking, and importing waits for the lifetime loss answer. */
    @Test fun checkedImportSurvivesAndIsSavedOnce() {
        portfolio()
        runBlocking { container.portfolio.setCarriedForwardLoss(LocalDate.of(2026, 6, 1), Paise.of("100000"), "") }
        val csv = "date,type,expiry,side,quantity,price,charges,lot_size\n2026-03-02,FUT,2026-03-30,BUY,150,120,20,150\n" +
            "2026-03-10,FUT,2026-03-30,SELL,150,100,20,150\n"
        val uri = Uri.parse("content://test/history.csv")
        shadowOf(rule.activity.contentResolver).registerInputStreamSupplier(uri) { csv.byteInputStream() }
        scrollTo("Import CSV"); tap("Import CSV")
        awayAndUnlock(uri)
        waitFor("Check before importing")
        assertEquals(2, runBlocking { db.transactions().all() }.size) // only the seeded trades: nothing saved yet
        scrollTo("Import 2")
        rule.onNodeWithText("Import 2").assertIsNotEnabled()
        scrollTo("Yes, it includes them"); tap("Yes, it includes them")
        awayAndUnlock()
        waitFor("Check before importing")
        scrollTo("Import 2")
        rule.onNodeWithText("Import 2").assertIsEnabled().performClick()
        val r = runBlocking { withTimeout(5_000) { container.portfolio.state.first { it.transactions.size == 4 } } }
        waitFor("Where you stand") // back on the positions
        rule.onNodeWithText("Check before importing").assertDoesNotExist()
        assertEquals(Paise.of("-100000"), r.summary.lifetimeRealised)
    }

    @Test fun chosenCsvIsStillWritten() {
        val csv = File(rule.activity.cacheDir, "out.csv").apply { delete() }
        show { CsvExportButton("Export", "out.csv") { "a,b" } }
        rule.onNodeWithText("Export").performClick()
        awayAndUnlock(Uri.fromFile(csv))
        rule.waitUntil(5_000) { csv.exists() && csv.readText() == "a,b" }
    }
}
