package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.PortfolioRepository
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class PortfolioRepositoryTest {
    private lateinit var db: VimanaDatabase
    private lateinit var repo: PortfolioRepository
    // An expiry safely in the future so positions are not treated as expired.
    private val expiry = LocalDate.now().plusYears(1).withDayOfMonth(28)

    private val csv = """
        date,type,expiry,strike,side,quantity,price,lot_size
        ${LocalDate.now()},FUT,$expiry,,BUY,300,4927.35,150
        ${LocalDate.now()},PE,$expiry,4400,BUY,300,29.45,150
    """.trimIndent()

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, VimanaDatabase::class.java).allowMainThreadQueries().build()
        repo = PortfolioRepository(db, SettingsRepository(ctx))
    }

    @After fun tearDown() = db.close()

    @Test fun importIsIdempotentAndHedgeMatchesFixture() = runTest {
        val first = repo.import(csv)
        assertEquals(2, first.added)
        val second = repo.import(csv)
        assertEquals(0, second.added)
        assertEquals(2, second.duplicates)

        db.market().upsertQuotes(listOf(
            QuoteEntity("HAL:FUTURE:$expiry", 480520, null, null, null, null, "test", 1L),
            QuoteEntity("HAL:PUT:$expiry:440000", 1000, null, null, null, null, "test", 1L),
        ))
        val s = repo.state.first { it.summary.openPnl != null }
        assertEquals(Paise.of("-42480"), s.summary.openPnl)
        assertEquals(100.0, s.hedge!!.coveragePct!!, 0.0)
        assertEquals(listOf(Paise.of("4956.80")), s.hedge!!.breakEvens)
        assertTrue(s.stress != null)
    }

    @Test fun voidRemovesFromPnlButKeepsAudit() = runTest {
        repo.import(csv)
        val id = repo.state.first().transactions.first().id
        assertTrue(repo.void(id, "test"))
        assertEquals(1, repo.state.first().transactions.size)
        assertTrue(db.audit().observeAll().first().any { it.action == "VOID" })
    }

    @Test fun historicalAdjustmentCountsInLifetime() = runTest {
        repo.addAdjustment(LocalDate.now(), Paise.of("-43900"), "History")
        assertEquals(Paise.of("-43900"), repo.state.first().summary.lifetimeRealised)
    }
}
