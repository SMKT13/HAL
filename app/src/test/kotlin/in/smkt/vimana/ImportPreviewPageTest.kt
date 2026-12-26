package `in`.smkt.vimana

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.RealisedAdjustment
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.CsvImport
import `in`.smkt.vimana.core.portfolio.ImportCheck
import `in`.smkt.vimana.core.portfolio.OverlapChoice
import `in`.smkt.vimana.core.portfolio.RecordedBook
import `in`.smkt.vimana.core.portfolio.RecordedTrade
import `in`.smkt.vimana.data.ImportPreview
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.portfolio.ImportPreviewPage
import `in`.smkt.vimana.ui.theme.VimanaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** What the check page shows and when it lets an import go ahead. All trades are made up. */
@RunWith(RobolectricTestRunner::class)
class ImportPreviewPageTest {
    @get:Rule val rule = createComposeRule()
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 3, 30), null, 150)
    private val good = "2026-03-02,FUT,2026-03-30,,BUY,150,120,20,150\n2026-03-10,FUT,2026-03-30,,SELL,150,100,20,150\n"
    private val answers = mutableListOf<Boolean?>()
    private val chosen = mutableListOf<Pair<String, OverlapChoice>>()

    private fun show(rows: String, book: RecordedBook, saving: Boolean = false) {
        val file = CsvImport.parse("date,type,expiry,strike,side,quantity,price,charges,lot_size\n$rows")
        val p = ImportPreview(file, emptyMap(), ImportCheck.plan(file, book, CostMethod.FIFO))
        rule.setContent { VimanaTheme(ThemeMode.DARK) { ImportPreviewPage(p, saving, { k, c -> chosen += k to c }, {}) { answers += it } } }
    }

    private fun scrollTo(t: String) = rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(t, substring = true))

    @Test fun withNoLossFigureItImportsWithoutAsking() {
        show(good, RecordedBook(emptyList()))
        rule.onNodeWithText("−₹3,040").assertExists()
        scrollTo("Import 2")
        rule.onNodeWithText("Import 2").assertIsEnabled().performClick()
        assertEquals(listOf<Boolean?>(null), answers)
    }

    @Test fun theLossQuestionMustBeAnsweredFirst() {
        show(good, RecordedBook(emptyList(), listOf(RealisedAdjustment(1, LocalDate.of(2026, 6, 1), Paise.of("-100000"), LossRecovery.CARRIED_FORWARD))))
        scrollTo("Import 2")
        rule.onNodeWithText("Import 2").assertIsNotEnabled()
        scrollTo("Yes, it includes them")
        rule.onNodeWithText("The figure goes from ₹1,00,000 to ₹96,960", substring = true).assertExists()
        rule.onNodeWithText("Yes, it includes them").performClick()
        scrollTo("Import 2")
        rule.onNodeWithText("Import 2").assertIsEnabled().performClick()
        assertEquals(listOf<Boolean?>(true), answers)
    }

    @Test fun myOwnTradesAreKeptUnlessIChooseOtherwise() {
        show(good, RecordedBook(listOf(
            RecordedTrade(Transaction(1, fut, Side.BUY, 150, Paise.of("120"), LocalDate.of(2026, 3, 2)), null),
            RecordedTrade(Transaction(2, fut, Side.SELL, 150, Paise.of("100"), LocalDate.of(2026, 3, 10)), null))))
        rule.onNodeWithText("There is nothing new to add from this file.").assertExists()
        scrollTo("Keep mine")
        rule.onNodeWithText("Keep mine").assertIsSelected()
        rule.onNodeWithText("Use the file's").performClick()
        assertEquals(listOf(fut.key to OverlapChoice.USE_FILE), chosen)
        scrollTo("Import 0")
        rule.onNodeWithText("Import 0").assertIsNotEnabled()
    }

    @Test fun nothingCanBeTappedWhileItIsBeingSaved() {
        show(good, RecordedBook(emptyList()), saving = true)
        scrollTo("Importing")
        rule.onNodeWithText("Importing…").assertIsNotEnabled()
        rule.onNodeWithText("Cancel").assertIsNotEnabled()
    }

    @Test fun rowsThatCannotBeReadAreListed() {
        show(good + "2026-03-32,FUT,2026-03-30,,BUY,150,120,20,150\n", RecordedBook(emptyList()))
        scrollTo("Line 4")
        rule.onNodeWithText("Line 4: Date must be", substring = true).assertExists()
    }
}
