package `in`.smkt.vimana

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.ask.AskMode
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.ask.AskSuggestions
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.ui.ask.AskViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** Ask answers from loaded data, also when the question is sent as the screen opens. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AskViewModelTest {
    private lateinit var db: VimanaDatabase
    private lateinit var c: AppContainer
    private lateinit var vm: AskViewModel

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).allowMainThreadQueries().build()
        c = AppContainer(app) { db }
    }

    @After fun tearDown() {
        // The screen's flows read the database until its scope ends; closing it under them fails a later test.
        runBlocking {
            c.settings.setClosingLevels(null)
            vm.viewModelScope.coroutineContext.job.cancelAndJoin()
        }
        db.close()
        Dispatchers.resetMain()
    }

    @Test fun aQuestionSentAtOnceWaitsForThePortfolio() = runBlocking {
        val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.now().plusDays(20), lotSize = 150)
        c.portfolio.add(Transaction(0, fut, Side.BUY, 150, Paise.of("4800"), LocalDate.now().minusDays(1)))
        vm = AskViewModel(c)
        vm.send("What is my open P&L?")
        val answer = withTimeout(20_000) { vm.messages.first { m -> m.any { it.role == "ASSISTANT" } } }.last().text
        assertTrue(answer, "no transactions recorded" !in answer && "long 150" in answer)
    }

    private val today = LocalDate.now(IST)

    private suspend fun ask(question: String): String {
        vm = AskViewModel(c)
        vm.send(question)
        return withTimeout(20_000) { vm.messages.first { m -> m.any { it.role == "ASSISTANT" } } }.last().text
    }

    private suspend fun holdWithExit(close: Double?) {
        val fut = Instrument("HAL", InstrumentType.FUTURE, today.plusDays(20), lotSize = 150)
        c.portfolio.add(Transaction(0, fut, Side.BUY, 150, Paise.of("1000"), today.minusDays(40)))
        c.settings.setClosingLevels(ClosingLevels(Paise.of("900"), Paise.of("1100"), Paise.of("1000"), today.minusDays(40)))
        close?.let {
            db.market().upsertCandles(listOf(CandleEntity(MarketKeys.SPOT, "1d",
                today.minusDays(3).atStartOfDay(IST).toInstant().toEpochMilli(), it, it, it, it, 1, null, "test", 0)))
        }
    }

    /** Review 2027-01-01: the exit question was answered from the 20/50-day rule only, even after a close below your own exit. */
    @Test fun theExitQuestionStartsWithACloseBelowYourOwnExit() = runBlocking {
        holdWithExit(880.0)
        val lines = ask(AskSuggestions.EXIT).lines()
        val first = lines[lines.indexOfFirst { it.startsWith("**Exit and re-entry**") } + 1]
        assertTrue(first, first.startsWith("- Your exit on a closing price: HAL closed at 880") && "below your 900" in first && "close the position" in first)
    }

    @Test fun theExitQuestionNamesYourExitWhileItHasNotBeenReached() = runBlocking {
        holdWithExit(950.0)
        val text = ask(AskSuggestions.EXIT)
        assertTrue(text, "- Your exit on a closing price: Close below 900. HAL closed at 950" in text && "Moves to 1,000 after a close above 1,100." in text)
    }

    /** Review 2027-01-01: Today offers this question whenever a loss is left, but without an open future it said "not available". */
    @Test fun theLossLeftIsAnsweredWithNothingOpen() = runBlocking {
        c.portfolio.addAdjustment(today.minusDays(30), Paise.of("-50000"), "Carried-forward loss")
        c.portfolio.addAdjustment(today.minusDays(10), Paise.of("12000"), "Won back")
        val text = ask(AskSuggestions.RECOVERY)
        assertTrue(text, "**Recovery**\n- Loss left to recover ₹38,000.00 (booked, after charges)\n" in text)
    }

    @Test fun theLossLeftSaysWhenAnOpenTradeHasNoPrice() = runBlocking {
        c.portfolio.addAdjustment(today.minusDays(30), Paise.of("-50000"), "Carried-forward loss")
        holdWithExit(null)
        val text = ask(AskSuggestions.RECOVERY)
        assertTrue(text, "Loss left to recover ₹50,000.00" in text && "Open trades not counted: a price is missing" in text)
    }

    /** Review 2026-12-26: tapping outside the sharing question lost what you had typed. */
    @Test fun closingTheSharingQuestionGivesTheTypedQuestionBack() {
        vm = AskViewModel(c)
        vm.pending.value = AskViewModel.Pending("What is my open P&L?", AskMode.STANDARD, emptyList())
        vm.dismissConsent()
        assertNull(vm.pending.value)
        assertEquals("What is my open P&L?", vm.prefill.value)
        // Something typed since is not overwritten.
        vm.consumePrefill()
        vm.typed.value = "And the hedge?"
        vm.pending.value = AskViewModel.Pending("What is my open P&L?", AskMode.STANDARD, emptyList())
        vm.dismissConsent()
        assertNull(vm.prefill.value)
    }
}
