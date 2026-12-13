package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.AlertRepository
import `in`.smkt.vimana.data.PortfolioRepository
import `in`.smkt.vimana.data.TradePlanRepository
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.db.toEntity
import `in`.smkt.vimana.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** Step 4: legs, sample separation, leg-linked alerts. */
@RunWith(RobolectricTestRunner::class)
class FnoPositionsTest {
    private lateinit var db: VimanaDatabase
    private lateinit var repo: PortfolioRepository
    private lateinit var alerts: AlertRepository
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.now().plusDays(20), lotSize = 150)

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, VimanaDatabase::class.java).allowMainThreadQueries().build()
        repo = PortfolioRepository(db, SettingsRepository(ctx))
        alerts = AlertRepository(ctx, db, TradePlanRepository(db)) { false }
    }
    @After fun tearDown() = db.close()

    private suspend fun trade(side: Side, qty: Int, px: String, source: String = "MANUAL") =
        db.transactions().insertWithAudit(Transaction(0, fut, side, qty, Paise.of(px), LocalDate.now().minusDays(1)).toEntity(source, null, 1L), 1L)

    private suspend fun quote(key: String, px: String) =
        db.market().upsertQuotes(listOf(QuoteEntity(key, Paise.of(px).value, null, null, null, null, "test", System.currentTimeMillis())))

    @Test fun samplesNeverMixWithRealPositionsAndCanBeCleared() = runTest {
        trade(Side.BUY, 150, "5000")
        trade(Side.BUY, 1500, "4000", source = "SAMPLE")
        quote(fut.key, "5100")
        val s = repo.state.first()
        assertEquals(150, s.summary.valuations.single().position.netQty)
        assertEquals(Paise.of("15000"), s.summary.openPnl)
        assertEquals(1, s.samples.size)
        assertEquals(setOf("MANUAL"), s.legs.single().sources)
        assertEquals(150.0, s.netDelta!!, 1e-9)
        assertEquals(1, repo.clearSamples())
        assertTrue(repo.state.first().samples.isEmpty())
        assertEquals(150, repo.state.first().summary.valuations.single().position.netQty)
    }

    @Test fun alertsMustReferenceAnOpenLeg() = runTest {
        try { repo.addAlert(fut.key, above = false, level = Paise.of("4900"), note = ""); fail() } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("open position"))
        }
    }

    @Test fun alertFiresOnceThenIsFlaggedWhenTheLegChanges() = runTest {
        trade(Side.BUY, 300, "5000")
        val id = repo.addAlert(fut.key, above = false, level = Paise.of("4900"), note = "stop")
        quote(MarketKeys.SPOT, "4950"); assertTrue(alerts.check().none { it.kind == AlertRepository.PRICE_ALERT })
        quote(MarketKeys.SPOT, "4890")
        assertEquals(1, alerts.check().count { it.kind == AlertRepository.PRICE_ALERT })
        assertTrue("once only", alerts.check().none { it.kind == AlertRepository.PRICE_ALERT })

        trade(Side.SELL, 150, "4890") // leg reduced: the alert no longer matches
        assertEquals("Leg changed from 300 to 150", repo.state.first().alertIssues[id]) // flagged at once on screen
        alerts.check()
        val stored = db.priceAlerts().byId(id)!!
        assertNotNull(stored.orphanedAtMillis); assertEquals("Leg changed from 300 to 150", stored.orphanReason)
        assertTrue(db.audit().observeAll().first().any { it.entity == "price_alert" && it.action == "ORPHAN" })
    }

    @Test fun samplesAreNotOpenLegsForAlerts() = runTest {
        trade(Side.BUY, 150, "4000", source = "SAMPLE")
        try { repo.addAlert(fut.key, above = true, level = Paise.of("5200"), note = ""); fail() } catch (_: IllegalArgumentException) { }
    }

    @Test fun alertIgnoresAQuoteOlderThanTheAlert() = runTest {
        trade(Side.BUY, 150, "5000")
        // Price from before the alert was set (e.g. yesterday's close) already below the level.
        db.market().upsertQuotes(listOf(QuoteEntity(MarketKeys.SPOT, Paise.of("4800").value, null, null, null, null, "test",
            System.currentTimeMillis() - 86_400_000)))
        repo.addAlert(fut.key, above = false, level = Paise.of("4900"), note = "")
        assertTrue("stale quote must not fire", alerts.check().none { it.kind == AlertRepository.PRICE_ALERT })
        quote(MarketKeys.SPOT, "4850")
        assertEquals(1, alerts.check().count { it.kind == AlertRepository.PRICE_ALERT && it.title.startsWith("HAL") && !it.title.contains(":FUTURE:") })
    }

    @Test fun removingARealPositionNeverVoidsSampleRows() = runTest {
        trade(Side.BUY, 150, "5000")
        trade(Side.BUY, 150, "4000", source = "SAMPLE")
        val plan = repo.removalPlan(fut.key)
        assertEquals(1, plan.trades.size)
        assertTrue(plan.trades.none { it.source == "SAMPLE" })
    }
}
