package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.charges.FeeRates
import `in`.smkt.vimana.core.charges.FeeSegment
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.ChargesRepository
import `in`.smkt.vimana.data.db.CLEAR_SAMPLES_REASON
import `in`.smkt.vimana.data.db.PriceAlertEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** DB v7 storage: sample data, price alerts and dated charge rates. */
@RunWith(RobolectricTestRunner::class)
class TrackerStorageTest {
    private lateinit var db: VimanaDatabase
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)
    private val day = LocalDate.of(2026, 12, 1)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), VimanaDatabase::class.java)
            .allowMainThreadQueries().build()
    }
    @After fun tearDown() = db.close()

    @Test fun clearSamplesVoidsOnlySampleRowsAndAuditsEach() = runTest {
        val dao = db.transactions()
        val real = dao.insertWithAudit(Transaction(0, fut, Side.BUY, 150, Paise.of("5000"), day).toEntity("MANUAL", null, 1L), 1L)
        val broker = dao.insertWithAudit(Transaction(0, fut, Side.BUY, 150, Paise.of("5001"), day).toEntity("BROKER", "UPX-1", 1L), 1L)
        dao.insertWithAudit(Transaction(0, fut, Side.BUY, 150, Paise.of("4000"), day).toEntity("SAMPLE", null, 1L), 1L)
        dao.insertWithAudit(Transaction(0, fut, Side.SELL, 150, Paise.of("4100"), day).toEntity("SAMPLE", null, 1L), 1L)

        assertEquals(2, dao.clearSamples(5L))
        assertEquals(setOf(real, broker), dao.observeActive().first().map { it.id }.toSet())
        assertEquals("history kept", 4, dao.all().size)
        assertEquals(2, db.audit().observeAll().first().count { it.action == "VOID" && it.detail == CLEAR_SAMPLES_REASON })
        assertEquals("second clear does nothing", 0, dao.clearSamples(6L))
    }

    private fun alert(level: Long) = PriceAlertEntity(legKey = fut.key, underlying = "HAL", watchKey = "NSE_EQ|HAL", direction = "BELOW",
        levelPaise = level, note = "stop", legQuantityAtCreate = 150, createdAtMillis = 0)

    @Test fun editingAnAlertVoidsTheOldOneAndKeepsIt() = runTest {
        val dao = db.priceAlerts()
        val first = dao.save(alert(480000), replacing = null, now = 1)
        val second = dao.save(alert(475000), replacing = first, now = 2)
        val active = dao.active()
        assertEquals(listOf(second), active.map { it.id })
        assertEquals(first, active.single().replacesId)
        assertTrue(dao.byId(first)!!.voided)
        assertEquals(listOf("CREATE", "VOID", "CREATE"), db.audit().observeAll().first().map { it.action }.reversed())
    }

    @Test fun orphanFlagIsSetOnceAndAlertStaysVisible() = runTest {
        val dao = db.priceAlerts()
        val id = dao.save(alert(480000), null, 1)
        assertTrue(dao.flagOrphan(id, "Leg closed", 2))
        assertFalse(dao.flagOrphan(id, "again", 3))
        val a = dao.active().single()
        assertEquals("Leg closed", a.orphanReason); assertEquals(2L, a.orphanedAtMillis)
        assertTrue(dao.remove(id, 4)); assertTrue(dao.active().isEmpty())
    }

    @Test fun firedOnlyOnce() = runTest {
        val dao = db.priceAlerts()
        val id = dao.save(alert(480000), null, 1)
        assertEquals(1, dao.markFired(id, 10)); assertEquals(0, dao.markFired(id, 11))
        assertEquals(10L, dao.byId(id)!!.firedAtMillis)
    }

    @Test fun chargeScheduleSeedsOnceAndKeepsOldRatesWhenBrokerageChanges() = runTest {
        val repo = ChargesRepository(db) { 1L }
        assertEquals(FeeRates.DEFAULTS.size, repo.ensureSeeded())
        assertEquals(0, repo.ensureSeeded())
        val from = LocalDate.of(2026, 12, 15)
        assertEquals(2, repo.setBrokerage(0, from))
        val s = repo.schedule()
        assertEquals(2_000L, FeeRates.inForce(s, FeeSegment.FUT, from.minusDays(1))!!.brokeragePerOrderPaise)
        assertEquals(0L, FeeRates.inForce(s, FeeSegment.FUT, from)!!.brokeragePerOrderPaise)
        assertEquals("STT carried over", 500_000L, FeeRates.inForce(s, FeeSegment.FUT, from)!!.sttSellPpb)
        assertEquals(FeeRates.DEFAULTS.size + 2, db.audit().observeAll().first().count { it.entity == "fee_schedule" })
    }

    @Test fun signalAuditColumnsDefaultToNull() = runTest {
        val id = db.signals().insert(`in`.smkt.vimana.data.db.SignalEntity(ruleVersion = "v3.0", source = "PRE_MARKET", validity = "INTRADAY",
            underlying = "HAL", instrumentType = "FUTURE", expiryEpochDay = 1, strikePaise = null, lotSize = 150, side = "LONG",
            entryLowPaise = 1, entryHighPaise = 2, stopPaise = 0, target1Paise = 3, target2Paise = 4, issuedAtMillis = 1, tradeEpochDay = 1,
            regime = null, reason = "t"))
        val s = db.signals().all().single { it.id == id }
        assertNull(s.mfePaise); assertNull(s.t1HitAtMillis); assertNull(s.feesPaise)
        assertNotNull(s.issuedAtMillis)
    }
}
