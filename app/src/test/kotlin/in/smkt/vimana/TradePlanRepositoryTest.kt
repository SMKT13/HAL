package `in`.smkt.vimana

import `in`.smkt.vimana.data.db.toEntity
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.accounting.CostMethod
import kotlinx.coroutines.flow.flowOf
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Compliance
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.core.strategy.ExitReason
import `in`.smkt.vimana.core.strategy.StrategyVersion
import `in`.smkt.vimana.core.strategy.TradePlan
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.TradePlanRepository
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class TradePlanRepositoryTest {
    private lateinit var db: VimanaDatabase
    private lateinit var repo: TradePlanRepository
    private val start = LocalDate.of(2026, 12, 1)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2026, 12, 29), lotSize = 150)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), VimanaDatabase::class.java).allowMainThreadQueries().build()
        repo = TradePlanRepository(db)
    }

    @After fun tearDown() = db.close()

    private fun day(d: LocalDate, o: Double, h: Double, l: Double, c: Double) =
        CandleEntity(fut.key, "1d", d.atStartOfDay(IST).toInstant().toEpochMilli(), o, h, l, c, 1000, null, "test", 0)

    @Test fun t1FallbackExitIsCompliantAndReported() = runTest {
        val plan = TradePlan(0, StrategyVersion.ORIGINAL_V1, "Breakout", Direction.LONG, Paise.of("4900"), Paise.of("4800"), Paise.of("5000"), Paise.of("5100"), Instant.EPOCH)
        val id = repo.create(plan, fut, start, 150, Paise.ZERO, "")
        db.market().upsertCandles(listOf(
            day(start.plusDays(1), 4900.0, 5010.0, 4890.0, 5005.0),   // reaches T1, closes above
            day(start.plusDays(2), 5005.0, 5020.0, 4980.0, 4985.0),   // falls back below T1 -> exit at T1
        ))
        val v = repo.state.first().plans.single { it.entity.id == id }
        assertEquals(Compliance.OPEN, v.evaluation.compliance)
        assertEquals(ExitReason.TARGET_1_FALLBACK, v.evaluation.expected!!.reason)

        repo.recordExit(v, start.plusDays(2), Paise.of("4998"), 150, Paise.ZERO)
        val s = repo.state.first()
        val closed = s.plans.single()
        assertEquals(0, closed.openQty)
        assertEquals(Paise.of("14700"), closed.realised) // (4998-4900)*150
        assertEquals(Compliance.COMPLIANT, closed.evaluation.compliance)
        assertEquals(1, s.report.overall.trades)
        assertEquals(100.0, s.report.overall.compliancePct!!, 0.0)
    }

    @Test fun planPnlFollowsChosenCostMethod() = runTest {
        // Two buys at 4800 and 5000 outside/inside the plan, then the plan's exit of 150 at 5100.
        // FIFO matches the exit with the older 4800 lot; weighted average uses 4900.
        val other = Transaction(0, fut, `in`.smkt.vimana.core.accounting.Side.BUY, 150, Paise.of("4800"), start)
        db.transactions().insertWithAudit(other.toEntity("MANUAL", null, 0), 0)
        val plan = TradePlan(0, StrategyVersion.ORIGINAL_V1, "Breakout", Direction.LONG, Paise.of("5000"), null, null, null, Instant.EPOCH)
        val fifo = TradePlanRepository(db, flowOf(CostMethod.FIFO))
        val id = fifo.create(plan, fut, start.plusDays(1), 150, Paise.ZERO, "")
        fifo.recordExit(fifo.state.first().plans.single { it.entity.id == id }, start.plusDays(2), Paise.of("5100"), 150, Paise.ZERO)
        assertEquals(Paise.of("45000"), fifo.state.first().plans.single().realised)
        val wa = TradePlanRepository(db, flowOf(CostMethod.WEIGHTED_AVERAGE))
        assertEquals(Paise.of("30000"), wa.state.first().plans.single().realised)
    }

    private val plan = TradePlan(0, StrategyVersion.ORIGINAL_V1, "Breakout", Direction.LONG, Paise.of("4900"), Paise.of("4800"), Paise.of("5000"),
        Paise.of("5100"), Instant.EPOCH)

    private suspend fun sell(qty: Int, price: String, day: Long) = db.transactions().insertWithAudit(
        Transaction(0, fut, `in`.smkt.vimana.core.accounting.Side.SELL, qty, Paise.of(price), start.plusDays(day)).toEntity("MANUAL", null, 0), 0)

    @Test fun closingThePositionOutsideThePlanClosesThePlan() = runTest {
        repo.create(plan, fut, start, 150, Paise.ZERO, "")
        sell(150, "4950", 2) // "Close position" on the card: the sale has no plan link
        val s = repo.state.first()
        assertEquals(0, s.plans.single().openQty)
        assertEquals(Paise.of("7500"), s.plans.single().realised)
        assertEquals(1, s.report.overall.trades)
    }

    @Test fun reducingThePositionOutsideThePlansClosesTheOldestPlanFirst() = runTest {
        val old = repo.create(plan, fut, start, 150, Paise.ZERO, "")
        val new = repo.create(plan, fut, start.plusDays(1), 150, Paise.ZERO, "")
        sell(200, "4950", 2)
        val open = repo.state.first().plans.associate { it.entity.id to it.openQty }
        assertEquals(mapOf(old to 0, new to 100), open)
    }

    @Test fun weightedAverageClosesThePlanWithoutGuessingItsPnl() = runTest {
        val wa = TradePlanRepository(db, flowOf(CostMethod.WEIGHTED_AVERAGE))
        wa.create(plan, fut, start, 150, Paise.ZERO, "")
        sell(150, "4950", 2)
        assertEquals(0, wa.state.first().plans.single().openQty)
        assertEquals(null, wa.state.first().plans.single().realised)
    }
}
