package `in`.smkt.vimana

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.core.strategy.ClosingStatus
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.closingStatus
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.ui.plan.PlanViewModel
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Saving the exit on a closing price from the dialog, with made-up levels and closes. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ClosingLevelsSaveTest {
    private lateinit var db: VimanaDatabase
    private lateinit var c: AppContainer
    private lateinit var vm: PlanViewModel
    private val today = LocalDate.now(IST)
    private fun p(r: String) = Paise.of(r)

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).allowMainThreadQueries().build()
        c = AppContainer(app) { db }
        vm = PlanViewModel(c)
        runBlocking {
            c.portfolio.add(Transaction(0, Instrument("HAL", InstrumentType.FUTURE, today.plusDays(20), lotSize = 150), Side.BUY, 150, p("1000"), today.minusDays(40)))
            c.settings.setClosingLevels(ClosingLevels(p("900"), p("1100"), p("1000"), today.minusDays(40)))
            close(30, 1150.0) // the exit moved up to 1,000 on this day
            close(29, 1060.0)
        }
    }

    @After fun tearDown() {
        runBlocking {
            c.settings.setClosingLevels(null)
            vm.viewModelScope.coroutineContext.job.cancelAndJoin()
        }
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun close(daysAgo: Long, price: Double) = db.market().upsertCandles(listOf(CandleEntity(MarketKeys.SPOT, "1d",
        today.minusDays(daysAgo).atStartOfDay(IST).toInstant().toEpochMilli(), price, price, price, price, 1, null, "test", 0)))

    private fun save(exit: String, step: String?, then: String?): ClosingStatus = runBlocking {
        vm.setClosingLevels(p(exit), step?.let(::p), then?.let(::p)).join()
        closingStatus(db, c.settings.settings.first().closingLevels, today)!!
    }

    /** Review 2026-12-31: changing any one price put the exit back at the first, lower one without saying so. */
    @Test fun changingAPriceKeepsAnExitThatHasMovedUp() {
        val s = save("900", "1100", "1020")
        assertEquals(p("1020"), s.exitLevel)
        assertEquals(today.minusDays(30), s.stepUpOn)
        assertNull("closes from before the change are not judged by the new price", s.exitOn)
        assertEquals("and again", p("1030"), save("890", "1100", "1030").exitLevel)
    }

    @Test fun aHigherStepUpOrNoneStartsAgainFromTheFirstExit() {
        assertEquals(p("900"), save("900", "1200", "1000").exitLevel)
        assertEquals(p("900"), save("900", null, null).exitLevel)
    }

    @Test fun savingTheSamePricesChangesNothing() = assertEquals(p("1000"), save("900", "1100", "1000").exitLevel)
}
