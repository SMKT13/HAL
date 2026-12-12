package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.data.SignalRepository
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.OptionChainRowEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class SignalRepositoryTest {
    private lateinit var db: VimanaDatabase
    private val day = LocalDate.of(2026, 12, 10) // Thursday
    private val expiry = LocalDate.of(2026, 12, 29)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, expiry, lotSize = 150)
    private var now: ZonedDateTime = day.atTime(LocalTime.of(8, 45)).atZone(`in`.smkt.vimana.data.IST)
    private lateinit var repo: SignalRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), VimanaDatabase::class.java).allowMainThreadQueries().build()
        repo = SignalRepository(db, cost = { 0L }, clock = { now })
    }
    @After fun tearDown() = db.close()

    private fun ms(d: LocalDate, h: Int, m: Int) = d.atTime(LocalTime.of(h, m)).atZone(`in`.smkt.vimana.data.IST).toInstant().toEpochMilli()
    private fun c(key: String, interval: String, t: Long, o: Double, h: Double, l: Double, cl: Double) =
        CandleEntity(key, interval, t, o, h, l, cl, 100, null, "test", 0)

    private suspend fun seed() {
        db.market().upsertQuotes(listOf(QuoteEntity(fut.key, 508000, null, null, null, null, "test", 0)))
        db.derivatives().upsertChain(listOf(4900L, 5000L, 5100L).map {
            OptionChainRowEntity("HAL", expiry.toEpochDay(), 1, it * 100, 508000, 150, null, null, null, null, null, null, null, null, null, null, "test")
        })
        val spot = (0 until 30).map { i -> c(MarketKeys.SPOT, "1d", ms(day.minusDays(30L - i), 9, 15), 4500.0 + i * 10, 4510.0 + i * 10, 4490.0 + i * 10, 4505.0 + i * 10) }
        db.market().upsertCandles(spot + c(fut.key, "1d", ms(day.minusDays(1), 9, 15), 4950.0, 5100.0, 4900.0, 5080.0))
    }

    /** A full session at [price] with one bar at [index] replaced. */
    private suspend fun session(price: Double, index: Int, o: Double, h: Double, l: Double, cl: Double) {
        db.market().upsertCandles((0 until 375).map { i ->
            val t = ms(day, 9, 15) + 60_000L * i
            if (i == index) c(fut.key, "1m", t, o, h, l, cl) else c(fut.key, "1m", t, price, price, price, price)
        })
    }

    @Test fun issuesOncePerDayThenLocksResultForGood() = runTest {
        seed()
        repo.update(); repo.update()
        val rows = db.signals().all()
        assertEquals(listOf("FUTURE", "CALL"), rows.map { it.instrumentType })
        assertEquals("v3.0", rows[0].ruleVersion)
        assertEquals(510000L, rows[1].strikePaise) // at the money vs previous close 5080

        now = day.atTime(LocalTime.of(15, 40)).atZone(`in`.smkt.vimana.data.IST)
        session(5030.0, 30, 5030.0, 5030.0, 4950.0, 4952.0) // stop 4953.35 hit
        repo.update()
        val f = db.signals().all().first { it.instrumentType == "FUTURE" }
        assertEquals("CLOSED", f.status); assertNotNull(f.lockedAtMillis); assertEquals("STOP", f.exitReason)

        // New bars that would change the result must not re-score a locked signal.
        session(5030.0, 30, 5030.0, 5300.0, 5030.0, 5290.0)
        repo.update()
        assertEquals(f, db.signals().all().first { it.instrumentType == "FUTURE" })
        // Option has no bars of its own, so it cannot be valued honestly.
        assertEquals("UNSCORED", db.signals().all().first { it.instrumentType == "CALL" }.status)
    }

    @Test fun nothingIssuedOnWeekendOrAfterCutoff() = runTest {
        seed()
        now = day.atTime(LocalTime.of(15, 25)).atZone(`in`.smkt.vimana.data.IST)
        repo.update()
        now = LocalDate.of(2026, 12, 12).atTime(LocalTime.of(9, 0)).atZone(`in`.smkt.vimana.data.IST)
        repo.update()
        assertEquals(0, db.signals().all().size)
    }

    @Test fun tookItEditIsVoidAndReplaceWithAudit() = runTest {
        seed(); repo.update()
        val id = db.signals().all().first { it.instrumentType == "FUTURE" }.id
        val t0 = java.time.Instant.parse("2026-12-10T04:00:00Z")
        repo.recordTake(`in`.smkt.vimana.core.signals.YourTrade(id, t0, `in`.smkt.vimana.core.money.Paise.of("5040"), 150, null, null,
            `in`.smkt.vimana.core.money.Paise.ZERO))
        repo.recordTake(`in`.smkt.vimana.core.signals.YourTrade(id, t0, `in`.smkt.vimana.core.money.Paise.of("5040"), 150, t0.plusSeconds(600),
            `in`.smkt.vimana.core.money.Paise.of("5100"), `in`.smkt.vimana.core.money.Paise.of("120")))
        val active = db.signalTakes().active(id)
        assertEquals(1, active.size)
        assertEquals(510000L, active.single().exitPaise)
        assertNotNull(active.single().replacesId)
        val audit = db.audit().observeAll().first().filter { it.entity == "signal_take" }.map { it.action }
        assertEquals(listOf("CREATE", "VOID", "CREATE"), audit.reversed())
        repo.removeTake(id)
        assertEquals(0, db.signalTakes().active(id).size)
    }

    @Test fun liveSignalWaitsWhileThePreMarketSignalIsActive() = runTest {
        seed(); repo.update()
        now = day.atTime(LocalTime.of(10, 0)).atZone(`in`.smkt.vimana.data.IST)
        // Opening range 5020–5040, then a close at 5060 above it: a live break, but pre-market signals are still active.
        db.market().upsertCandles((0 until 45).map { i ->
            val t = ms(day, 9, 15) + 60_000L * i
            if (i < 15) c(fut.key, "1m", t, 5030.0, 5040.0, 5020.0, 5030.0) else c(fut.key, "1m", t, 5060.0, 5060.0, 5060.0, 5060.0)
        })
        repo.update()
        assertEquals(0, db.signals().all().count { it.source == "LIVE" })
    }

    @Test fun liveSignalStartsWhenFoundNotAtTheEarlierBreakBar() = runTest {
        seed()
        // Previous day closed below its pivot: no pre-market signal, so the live rule may issue.
        db.market().upsertCandles(listOf(c(fut.key, "1d", ms(day.minusDays(1), 9, 15), 5080.0, 5100.0, 4900.0, 4950.0)))
        now = day.atTime(LocalTime.of(10, 0)).atZone(`in`.smkt.vimana.data.IST)
        db.market().upsertCandles((0 until 45).map { i ->
            val t = ms(day, 9, 15) + 60_000L * i
            if (i < 15) c(fut.key, "1m", t, 5030.0, 5040.0, 5020.0, 5030.0) else c(fut.key, "1m", t, 5060.0, 5060.0, 5060.0, 5060.0)
        })
        repo.update()
        val live = db.signals().all().filter { it.source == "LIVE" }
        assertEquals(listOf("FUTURE", "CALL"), live.map { it.instrumentType })
        live.forEach { assertEquals(now.toInstant().toEpochMilli(), it.issuedAtMillis) } // break was at 09:30, found at 10:00
    }

    @Test fun noSignalWhenDailyDataIsBehindTheMinuteBars() = runTest {
        seed()
        // Minute bars exist for the previous session but its daily bar is missing.
        db.market().upsertCandles(listOf(c(fut.key, "1d", ms(day.minusDays(2), 9, 15), 4950.0, 5100.0, 4900.0, 5080.0)))
        db.runInTransaction { db.openHelper.writableDatabase.execSQL("DELETE FROM candles WHERE interval = '1d' AND instrumentKey = '${fut.key}' AND timeMillis = ${ms(day.minusDays(1), 9, 15)}") }
        db.market().upsertCandles(listOf(c(fut.key, "1m", ms(day.minusDays(1), 10, 0), 5000.0, 5000.0, 5000.0, 5000.0)))
        repo.update()
        assertEquals(0, db.signals().all().size)
    }
}
