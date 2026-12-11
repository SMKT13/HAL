package `in`.smkt.halatlas

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.halatlas.core.accounting.CostMethod
import `in`.smkt.halatlas.core.accounting.PortfolioSummary
import `in`.smkt.halatlas.core.accounting.Side
import `in`.smkt.halatlas.core.accounting.Transaction
import `in`.smkt.halatlas.core.market.Instrument
import `in`.smkt.halatlas.core.market.InstrumentType
import `in`.smkt.halatlas.core.money.Paise
import `in`.smkt.halatlas.data.db.AtlasDatabase
import `in`.smkt.halatlas.data.db.RealisedAdjustmentEntity
import `in`.smkt.halatlas.data.db.toCore
import `in`.smkt.halatlas.data.db.toEntity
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
class DatabaseTest {
    private lateinit var db: AtlasDatabase
    private val expiry = LocalDate.of(2026, 12, 29)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, expiry, lotSize = 150)
    private val put = Instrument("HAL", InstrumentType.PUT, expiry, Paise.of("4400"), 150)
    private val day = LocalDate.of(2026, 12, 1)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AtlasDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After fun tearDown() = db.close()

    @Test fun fixtureRoundTripsThroughDatabase() = runTest {
        val dao = db.transactions()
        dao.insertWithAudit(Transaction(0, fut, Side.BUY, 300, Paise.of("4927.35"), day).toEntity("MANUAL", null, 1L), 1L)
        dao.insertWithAudit(Transaction(0, put, Side.BUY, 300, Paise.of("29.45"), day).toEntity("MANUAL", null, 1L), 1L)
        db.adjustments().insert(RealisedAdjustmentEntity(epochDay = day.minusDays(30).toEpochDay(), amountPaise = -4_390_000, note = "History", createdAtMillis = 1L))

        val txns = dao.observeActive().first().map { it.toCore() }
        val adjs = db.adjustments().observeActive().first().map { it.toCore() }
        val s = PortfolioSummary.compute(txns, adjs, CostMethod.FIFO, mapOf(fut.key to Paise.of("4805.20"), put.key to Paise.of("10")))
        assertEquals(Paise.of("-42480"), s.openPnl)
        assertEquals(Paise.of("-86380"), s.lifetimeNet)
        assertEquals(2, db.audit().observeAll().first().size)
    }

    @Test fun voidingKeepsHistoryAndAudits() = runTest {
        val dao = db.transactions()
        val id = dao.insertWithAudit(Transaction(0, fut, Side.BUY, 150, Paise.of("5000"), day).toEntity("MANUAL", null, 1L), 1L)
        assertTrue(dao.voidWithAudit(id, "Entered twice", 2L))
        assertTrue(dao.observeActive().first().isEmpty())
        val all = dao.all()
        assertEquals(1, all.size)
        assertEquals("Entered twice", all[0].voidReason)
        assertEquals(listOf("VOID", "CREATE"), db.audit().observeAll().first().map { it.action })
    }

    @Test fun duplicateBrokerImportIsSkipped() = runTest {
        val dao = db.transactions()
        val e = Transaction(0, fut, Side.BUY, 150, Paise.of("5000"), day).toEntity("BROKER", "UPX-123", 1L)
        val first = dao.insertIgnoringDuplicates(listOf(e, e.copy(externalRef = "UPX-124")))
        val second = dao.insertIgnoringDuplicates(listOf(e))
        assertTrue(first.all { it > 0 })
        assertEquals(listOf(-1L), second)
        assertEquals(2, dao.all().size)
    }
}
