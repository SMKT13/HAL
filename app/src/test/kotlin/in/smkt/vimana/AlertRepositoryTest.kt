package `in`.smkt.vimana

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.core.strategy.StrategyVersion
import `in`.smkt.vimana.core.strategy.TradePlan
import `in`.smkt.vimana.data.AlertRepository
import `in`.smkt.vimana.data.TradePlanRepository
import `in`.smkt.vimana.data.db.AnnouncementEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Instant
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class AlertRepositoryTest {
    private lateinit var db: VimanaDatabase
    private lateinit var plans: TradePlanRepository
    private lateinit var alerts: AlertRepository
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.now().plusDays(20), lotSize = 150)

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, VimanaDatabase::class.java).allowMainThreadQueries().build()
        plans = TradePlanRepository(db)
        alerts = AlertRepository(ctx, db, plans) { false }
    }
    @After fun tearDown() = db.close()

    private suspend fun price(rupees: String) =
        db.market().upsertQuotes(listOf(QuoteEntity(fut.key, Paise.of(rupees).value, null, null, null, null, "test", System.currentTimeMillis())))

    private suspend fun longPlan() = plans.create(
        TradePlan(0, StrategyVersion.ORIGINAL_V1, "Breakout", Direction.LONG, Paise.of("5000"), Paise.of("4900"), Paise.of("5150"), Paise.of("5300"), Instant.EPOCH),
        fut, LocalDate.now().minusDays(1), 150, Paise.ZERO, "",
    )

    @Test fun stopLossAlertOnceOnly() = runTest {
        longPlan()
        price("5050"); assertTrue(alerts.check().isEmpty())
        price("4890")
        val a = alerts.check()
        assertEquals(1, a.size)
        assertTrue(a[0].title, a[0].title.contains("Stop-loss hit"))
        assertTrue("no duplicate", alerts.check().isEmpty())
        assertEquals(1, db.notifications().observeUnread().first())
    }

    @Test fun t1ThenFallBack() = runTest {
        longPlan()
        price("5160"); assertTrue(alerts.check().single().title.contains("T1 reached"))
        price("5200"); assertTrue(alerts.check().isEmpty())
        price("5140"); assertTrue(alerts.check().single().title.contains("Fell back below T1"))
    }

    /** Review 2026-12-26: leaving the app stops the check; what it had stored was then never shown on the phone. */
    @Test fun aCheckThatIsStoppedHasAlreadyShownWhatItStored() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val phone = shadowOf(app.getSystemService(NotificationManager::class.java))
        val stopped = AlertRepository(app, db, plans, trend = { throw CancellationException("left the app") }) { true }
        longPlan()
        price("4890")
        runCatching { stopped.check() }
        assertEquals("stored", 1, db.notifications().observeUnread().first())
        assertEquals("and on the phone", 1, phone.size())
        runCatching { stopped.check() }
        assertEquals("once only", 1, phone.size())
    }

    @Test fun closedPlanGivesNoAlerts() = runTest {
        val id = longPlan()
        val view = plans.state.first().plans.single { it.entity.id == id }
        plans.recordExit(view, LocalDate.now(), Paise.of("5010"), 150, Paise.ZERO)
        price("4800")
        assertTrue(alerts.check().isEmpty())
    }

    @Test fun recentNewsOnceInApp() = runTest {
        val now = System.currentTimeMillis()
        db.announcements().insertNew(listOf(
            AnnouncementEntity("n1", "HAL wins order", null, "Upstox News", 4, null, now - 3_600_000, false, now),
            AnnouncementEntity("n2", "Old item", null, "Upstox News", 4, null, now - 3 * 86_400_000L, false, now),
        ))
        val a = alerts.check(now)
        assertEquals(listOf("HAL wins order"), a.map { it.title })
        assertTrue(alerts.check(now).isEmpty())
    }

    @Test fun quoteOlderThanPlanEntryGivesNoAlert() = runTest {
        // A price stored two days ago, below the stop-loss, must not trigger an alert for a plan entered yesterday.
        db.market().upsertQuotes(listOf(QuoteEntity(fut.key, Paise.of("4800").value, null, null, null, null, "test",
            System.currentTimeMillis() - 2 * 24 * 3600 * 1000L)))
        longPlan()
        assertTrue(alerts.check().isEmpty())
        price("4800")
        assertEquals(1, alerts.check().size)
    }

    @Test fun planAlertsSurvivePruningSoTheyDoNotRepeat() = runTest {
        longPlan()
        price("4890")
        val old = System.currentTimeMillis() - 120L * 24 * 3600 * 1000
        assertEquals(1, alerts.check(old).size) // stored with a 120-day-old timestamp
        assertTrue("pruning keeps plan alerts, so no repeat", alerts.check().isEmpty())
    }

    @Test fun trendExitAlertIsStoredOncePerCross() = runTest {
        val d0 = LocalDate.of(2026, 1, 1)
        val closes = List(100) { 100.0 + it } + List(60) { 199.0 - 2 * it }
        val bars = closes.mapIndexed { i, c -> `in`.smkt.vimana.core.analysis.DayBar(d0.plusDays(i.toLong()), c, c + 1, c - 1, c, 1) }
        val signal = `in`.smkt.vimana.core.strategy.TrendSignal.of(bars, `in`.smkt.vimana.core.strategy.TrendSignal.Exposure.LONG)
        val withTrend = AlertRepository(ApplicationProvider.getApplicationContext(), db, plans, trend = { signal }) { false }
        val first = withTrend.check().filter { it.kind == AlertRepository.TREND_ALERT }
        assertEquals(1, first.size)
        assertEquals("HAL exit signal: trend turned down", first.single().title)
        assertEquals(0, withTrend.check().count { it.kind == AlertRepository.TREND_ALERT })
        assertEquals("Trend signal", `in`.smkt.vimana.ui.notifications.kindLabel(AlertRepository.TREND_ALERT))
        assertEquals("Price alert", `in`.smkt.vimana.ui.notifications.kindLabel(AlertRepository.PRICE_ALERT))
    }

    /** 1.21.0: made-up levels. The alert fires once for the day, on the phone too, and comes from a stored daily close. */
    @Test fun aCloseBelowYourExitAlertsOnceOnThePhone() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val phone = shadowOf(app.getSystemService(NotificationManager::class.java))
        val today = LocalDate.now(`in`.smkt.vimana.data.IST)
        fun day(back: Long, close: Double) = `in`.smkt.vimana.data.db.CandleEntity(`in`.smkt.vimana.core.market.MarketKeys.SPOT, "1d",
            today.minusDays(back).atStartOfDay(`in`.smkt.vimana.data.IST).toInstant().toEpochMilli(), close, close, close, close, 1, null, "test", 0)
        `in`.smkt.vimana.data.PortfolioRepository(db, `in`.smkt.vimana.data.settings.SettingsRepository(app)).import(
            "date,type,expiry,strike,side,quantity,price,lot_size\n${today.minusDays(5)},FUT,${today.plusDays(20)},,BUY,150,1000,150")
        val levels = `in`.smkt.vimana.core.strategy.ClosingLevels(Paise.of("900"), null, null, today.minusDays(5))
        val a = AlertRepository(app, db, plans, closing = { `in`.smkt.vimana.data.closingStatus(db, levels, today) }) { true }
        db.market().upsertCandles(listOf(day(2, 910.0)))
        assertEquals(0, a.check().size)
        db.market().upsertCandles(listOf(day(1, 895.0)))
        val fired = a.check().single()
        assertEquals(AlertRepository.CLOSE_ALERT, fired.kind)
        assertEquals("HAL closed below your exit", fired.title)
        assertEquals(1, phone.size())
        assertTrue("once only", a.check().isEmpty())
        assertEquals("Closing price", `in`.smkt.vimana.ui.notifications.kindLabel(AlertRepository.CLOSE_ALERT))
    }
}
