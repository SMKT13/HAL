package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketClock.Session
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.planning.ActionKind
import `in`.smkt.vimana.core.planning.PlanningReport
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.PlanningRepository
import `in`.smkt.vimana.data.PortfolioRepository
import `in`.smkt.vimana.data.TradePlanRepository
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.AppSettings
import `in`.smkt.vimana.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalDateTime

/** What Today says about the market and the price's age on open days, holidays and long weekends (review 2026-12-24). */
@RunWith(RobolectricTestRunner::class)
class PlanningRepositoryTest {
    private lateinit var db: VimanaDatabase
    private lateinit var settings: SettingsRepository
    private val christmas = mapOf(LocalDate.of(2026, 12, 25) to "Christmas")

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, VimanaDatabase::class.java).allowMainThreadQueries().build()
        settings = SettingsRepository(ctx)
    }

    @After fun tearDown() = db.close()

    private suspend fun report(now: String, priceAt: String, holidays: Map<LocalDate, String>? = christmas): PlanningReport {
        fun at(t: String) = LocalDateTime.parse(t).atZone(IST)
        db.market().upsertQuotes(listOf(QuoteEntity(MarketKeys.SPOT, 550000, 545000, null, null, null, "test", at(priceAt).toInstant().toEpochMilli())))
        val portfolio = PortfolioRepository(db, settings, flowOf(at(now).toLocalDate())).state
        return PlanningRepository(db, portfolio, TradePlanRepository(db).state, flowOf(AppSettings(holidays = holidays))) { at(now) }.report.first()
    }

    /** Review 2026-12-29: with weighted average the two buys become one lot, and the warning was lost. */
    @Test fun addingToALosingPositionIsFlaggedWithTheWeightedAverageMethod() = runTest {
        settings.setCostMethod(CostMethod.WEIGHTED_AVERAGE)
        val today = LocalDate.of(2026, 12, 24)
        val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2027, 1, 25), lotSize = 150)
        val portfolio = PortfolioRepository(db, settings, flowOf(today))
        listOf("5600" to 5L, "5500" to 1L).forEach { (price, daysAgo) ->
            portfolio.add(Transaction(0, fut, Side.BUY, 150, Paise.of(price), today.minusDays(daysAgo), Paise.ZERO))
        }
        db.market().upsertQuotes(listOf(QuoteEntity(fut.key, 540000, null, null, null, null, "test", today.atTime(11, 0).atZone(IST).toInstant().toEpochMilli())))
        val r = PlanningRepository(db, portfolio.state, TradePlanRepository(db).state, flowOf(AppSettings(holidays = christmas))) {
            today.atTime(11, 0).atZone(IST)
        }.report.first()
        assertTrue("${r.actions}", r.actions.any { it.kind == ActionKind.ADDED_TO_LOSER })
    }

    private val PlanningReport.stale get() = actions.any { it.kind == ActionKind.STALE_PRICE }

    @Test fun anExchangeHolidayIsClosedAndYesterdaysPriceIsNotStale() = runTest {
        val r = report("2026-12-25T11:00", priceAt = "2026-12-24T15:30")
        assertEquals(Session.CLOSED, r.session)
        assertFalse(r.stale)
    }

    @Test fun anOldPriceOnAnOpenDayIsStale() = runTest {
        val r = report("2026-12-24T11:00", priceAt = "2026-12-24T10:30")
        assertEquals(Session.OPEN, r.session)
        assertTrue(r.stale)
        assertFalse(report("2026-12-24T11:00", priceAt = "2026-12-24T10:50").stale)
    }

    @Test fun theLastCloseIsNotStaleOverALongWeekend() = runTest {
        assertFalse("Monday 08:00, last session was Thursday", report("2026-12-28T08:00", priceAt = "2026-12-24T15:30").stale)
        assertTrue("a whole session was missed", report("2026-12-29T08:00", priceAt = "2026-12-24T15:30").stale)
    }
}
