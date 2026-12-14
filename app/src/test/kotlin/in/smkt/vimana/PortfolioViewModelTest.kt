package `in`.smkt.vimana

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.ui.portfolio.PortfolioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** What the Portfolio screen tells the owner after each action. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PortfolioViewModelTest {
    private lateinit var db: VimanaDatabase
    private lateinit var c: AppContainer
    private lateinit var vm: PortfolioViewModel

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).allowMainThreadQueries().build()
        c = AppContainer(app) { db }
        vm = PortfolioViewModel(c)
    }

    @After fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun nextMessage() = runBlocking { withTimeout(5_000) { vm.messages.receive() } }

    @Test fun alertNeedsAPositivePrice() {
        assertEquals("Enter a price such as 4850 or 4850.50", vm.addAlert("HAL:FUTURE:2026-12-29", true, "abc", ""))
        assertEquals("Enter a price such as 4850 or 4850.50", vm.addAlert("HAL:FUTURE:2026-12-29", true, "0", ""))
    }

    @Test fun alertWithoutAnOpenPositionIsRejectedWithTheReason() {
        assertNull(vm.addAlert("HAL:FUTURE:2026-12-29", true, "4850.50", "breakout"))
        assertEquals("Not saved: Alerts must be linked to an open position", nextMessage())
    }

    @Test fun removingALossEntryTwiceSaysItWasAlreadyRemoved() {
        val id = runBlocking { c.portfolio.addAdjustment(LocalDate.now().minusDays(1), Paise.of("-2500"), "typo") }
        vm.voidAdjustment(id, "Entered twice")
        assertEquals("Entry removed (kept in audit log)", nextMessage())
        vm.voidAdjustment(id, "again")
        assertEquals("That entry was already removed", nextMessage())
    }

    @Test fun carriedLossMustBePositive() {
        vm.setCarriedLoss(LocalDate.now(), Paise.of("-100"), "")
        assertEquals("Not saved: Enter the loss as a positive amount", nextMessage())
    }
}
