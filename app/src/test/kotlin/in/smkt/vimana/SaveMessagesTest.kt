package `in`.smkt.vimana

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.ui.analysis.AnalysisViewModel
import `in`.smkt.vimana.ui.saveOutcome
import `in`.smkt.vimana.ui.settings.SettingsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate

/** Saving a backup or a trade always says what happened (review 2026-12-24). */
@RunWith(RobolectricTestRunner::class)
class SaveMessagesTest {
    private lateinit var db: VimanaDatabase
    private lateinit var app: Application
    private lateinit var container: AppContainer

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).allowMainThreadQueries().build()
        container = AppContainer(app) { db }
    }

    @After fun tearDown() { settleAfterScreenClosed(); db.close() }

    @Test fun aBackupWhosePasswordWasLostSaysItWasNotSaved() = runBlocking {
        // A new view model with no password is what is left when Android closed the app while the file was being chosen.
        val vm = SettingsViewModel(container)
        vm.writeBackup(Uri.parse("content://files/backup"), app.contentResolver, "test").join()
        assertTrue(vm.backupMessage.value.orEmpty(), vm.backupMessage.value.orEmpty().startsWith("Backup not saved"))
    }

    @Test fun leavingTheFilePickerWithoutAFileSaysNothing() = runBlocking {
        val vm = SettingsViewModel(container)
        vm.prepareExport("password")
        vm.writeBackup(null, app.contentResolver, "test").join()
        assertNull(vm.backupMessage.value)
    }

    @Test fun aTradeSavedFromMarketSaysSo() = runBlocking {
        val vm = AnalysisViewModel(container)
        val d = LocalDate.now()
        val draft = TransactionDraft(date = d.toString(), type = "FUT", underlying = "HAL", expiry = d.plusDays(30).toString(), strike = "",
            side = "BUY", quantity = "150", price = "5000", lotSize = "150")
        assertEquals(emptyList<String>(), vm.addTrade(draft))
        assertEquals("Trade saved in Portfolio", nextMessage(vm))
        assertEquals(1, db.transactions().observeActive().first().size)
    }

    /** Keeps the main thread running while waiting: the view model finishes its save there. */
    private fun nextMessage(vm: AnalysisViewModel): String? {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            vm.messages.tryReceive().getOrNull()?.let { return it }
            Thread.sleep(20)
        }
        return null
    }

    @Test fun aFailedSaveSaysWhyAndCancellationStillStops() {
        assertEquals("Not saved: disk full", runBlocking { saveOutcome("Saved") { error("disk full") } })
        assertThrows(CancellationException::class.java) { runBlocking { saveOutcome("Saved") { throw CancellationException("left") } } }
    }
}
