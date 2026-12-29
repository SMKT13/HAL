package `in`.smkt.vimana

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.ask.AskMode
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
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
        runBlocking { vm.viewModelScope.coroutineContext.job.cancelAndJoin() }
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
