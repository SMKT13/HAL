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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import `in`.smkt.vimana.data.toOutcome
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
        assertEquals("v3.1", rows[0].ruleVersion)
        assertEquals(510000L, rows[1].strikePaise) // at the money vs previous close 5080

        now = day.atTime(LocalTime.of(15, 40)).atZone(`in`.smkt.vimana.data.IST)
        session(5030.0, 30, 5030.0, 5030.0, 4950.0, 4952.0) // stop 4953.35 hit
        repo.update()
        val f = db.signals().all().first { it.instrumentType == "FUTURE" }
        assertEquals("CLOSED", f.status); assertNotNull(f.lockedAtMillis); assertEquals("STOP", f.exitReason)
        // v3.1: NSE charges and slippage stored separately; cost = fees + slippage; net = gross − cost.
        assertTrue(f.feesPaise!! > 0); assertEquals(1_500L, f.slippagePaise) // 1 tick × 2 sides × 150
        assertEquals(f.feesPaise!! + f.slippagePaise!!, f.costPaise); assertEquals(f.grossPaise!! - f.costPaise!!, f.netPaise)
        assertNotNull(f.maePaise); assertNotNull(f.mfePaise)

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

    @Test fun liveIdeasAreOnDemandAndTrackedSeparatelyFromPreMarket() = runTest {
        seed(); repo.update()
        now = day.atTime(LocalTime.of(10, 0)).atZone(`in`.smkt.vimana.data.IST)
        // Opening range 5020–5040, then a close at 5060 above it: a live break while the pre-market ideas are still active.
        db.market().upsertCandles((0 until 45).map { i ->
            val t = ms(day, 9, 15) + 60_000L * i
            if (i < 15) c(fut.key, "1m", t, 5030.0, 5040.0, 5020.0, 5030.0) else c(fut.key, "1m", t, 5060.0, 5060.0, 5060.0, 5060.0)
        })
        repo.update()
        assertEquals("background refresh never adds live ideas", 0, db.signals().all().count { it.source == "LIVE" })
        assertEquals("Live idea added.", repo.findLive())
        assertEquals(2, db.signals().all().count { it.source == "LIVE" && it.ruleVersion == "v3.1" })
        assertEquals("one per day per kind", "No live setup right now.", repo.findLive())
    }

    /** Review 2026-12-31: a minute that is still running has no close yet, so it can't be the close that breaks the range. */
    @Test fun aMinuteStillRunningIsNotABreak() = runTest {
        seed()
        now = day.atTime(LocalTime.of(10, 0, 30)).atZone(`in`.smkt.vimana.data.IST)
        fun bars(n: Int) = (0 until n).map { i ->
            val p = if (i < 45) 5030.0 else 5060.0
            c(fut.key, "1m", ms(day, 9, 15) + 60_000L * i, 5030.0, maxOf(p, 5040.0), 5020.0, p)
        }
        db.market().upsertCandles(bars(46)) // the last one is 10:00
        assertEquals("No live setup right now.", repo.findLive())
        now = now.plusSeconds(30)
        assertEquals("Live idea added.", repo.findLive())
    }

    @Test fun findLiveRefusesOutsideHoursAndOnHolidays() = runTest {
        seed()
        now = day.atTime(LocalTime.of(15, 0)).atZone(`in`.smkt.vimana.data.IST)
        assertTrue(repo.findLive().startsWith("Live ideas can be looked for"))
        val closed = SignalRepository(db, cost = { 0L }, clock = { now }, holidays = kotlinx.coroutines.flow.flowOf(mapOf(day to "Test holiday")))
        now = day.atTime(LocalTime.of(10, 0)).atZone(`in`.smkt.vimana.data.IST)
        assertEquals("The market is closed today.", closed.findLive())
    }

    @Test fun noPreMarketIdeaOnAnExchangeHoliday() = runTest {
        seed()
        SignalRepository(db, cost = { 0L }, clock = { now }, holidays = kotlinx.coroutines.flow.flowOf(mapOf(day to "Test holiday"))).update()
        assertEquals(0, db.signals().all().size)
    }

    @Test fun ideaRationaleIncludesTheInputsUsed() = runTest {
        seed()
        db.market().upsertQuotes(listOf(QuoteEntity(MarketKeys.NIFTY_50, 2_610_000, 2_600_000, null, null, null, "test", 0)))
        repo.update()
        val r = db.signals().all().first { it.instrumentType == "FUTURE" }.reason
        assertTrue(r, r.contains("Inputs: NIFTY +0.38%"))
    }

    @Test fun postMarketIdeasAreTrackedForTheNextSession() = runTest {
        seed()
        session(5030.0, 30, 5030.0, 5030.0, 4950.0, 4952.0)
        now = day.atTime(LocalTime.of(15, 50)).atZone(`in`.smkt.vimana.data.IST)
        repo.update(); repo.update()
        val post = db.signals().all().filter { it.source == "POST_MARKET_DRAFT" }
        assertTrue("post-market idea saved", post.isNotEmpty())
        assertEquals("issued once per day", post.size, post.distinctBy { it.instrumentType }.size)
        post.forEach { assertEquals("v3.1", it.ruleVersion); assertEquals(now.toInstant().toEpochMilli(), it.issuedAtMillis) }
        assertEquals("nothing to score until the next session", setOf("WAITING"), post.map { it.status }.toSet())
    }

    /** Review 2026-12-26: on expiry day the idea was for the contract that had just ended, so it waited for good. */
    @Test fun afterTheCloseOnExpiryDayThePostMarketIdeaIsForTheNextContract() = runTest {
        seed()
        val next = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2027, 1, 25), lotSize = 150)
        db.market().upsertQuotes(listOf(QuoteEntity(next.key, 510000, null, null, null, null, "test", 0)))
        db.market().upsertCandles(listOf(fut, next).flatMap { f ->
            (0 until 375).map { i -> c(f.key, "1m", ms(expiry, 9, 15) + 60_000L * i, 5030.0, 5030.0, if (i == 30) 4950.0 else 5030.0, 5030.0) }
        })
        now = expiry.atTime(LocalTime.of(15, 50)).atZone(`in`.smkt.vimana.data.IST)
        repo.update()
        val post = db.signals().all().filter { it.source == "POST_MARKET_DRAFT" }
        assertTrue("post-market idea saved", post.isNotEmpty())
        assertEquals(setOf(next.expiry!!.toEpochDay()), post.map { it.expiryEpochDay }.toSet())
        assertEquals("the page shows the same contract", next.expiry, repo.state.first().contract?.expiry)
    }

    /** Review 2026-12-29: stock futures trade until 15:45 on expiry day too. */
    @Test fun theExpiringFutureIsUsedUntilItStopsTrading() {
        val next = Instrument("HAL", InstrumentType.FUTURE, LocalDate.of(2027, 1, 25), lotSize = 150)
        fun at(m: Int) = SignalRepository.tradableContract(listOf(fut.key, next.key), expiry.atTime(15, m).atZone(`in`.smkt.vimana.data.IST), 150)
        assertEquals(expiry, at(44)?.expiry)
        assertEquals(next.expiry, at(45)?.expiry)
    }

    /** Review 2026-12-29: working out ideas reads thousands of bars, and ran on the screen's own thread. */
    @Test fun ideasAreWorkedOutOffTheCallersThread() = runTest {
        val threads = mutableSetOf<Thread>()
        val r = SignalRepository(db, cost = { 0L }, clock = { threads += Thread.currentThread(); now })
        threads.clear() // building the repository reads the clock once, on this thread
        r.update()
        r.findLive()
        assertTrue("clock was read", threads.isNotEmpty())
        assertFalse("ran on the caller's thread", Thread.currentThread() in threads)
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
        repo.findLive()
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

    private fun manual(rule: String) = `in`.smkt.vimana.data.db.SignalEntity(ruleVersion = rule, source = "PRE_MARKET", validity = "INTRADAY",
        underlying = "HAL", instrumentType = "FUTURE", expiryEpochDay = expiry.toEpochDay(), strikePaise = null, lotSize = 150, side = "LONG",
        entryLowPaise = 500000, entryHighPaise = 501000, stopPaise = 495000, target1Paise = 506000, target2Paise = 510000,
        issuedAtMillis = ms(day, 8, 45), tradeEpochDay = day.toEpochDay(), regime = null, reason = "test")

    @Test fun stopAndTargetTwoInOneMinuteIsLockedAsAmbiguous() = runTest {
        val id = db.signals().insert(manual("v3.1"))
        now = day.atTime(LocalTime.of(15, 40)).atZone(`in`.smkt.vimana.data.IST)
        session(5005.0, 30, 5005.0, 5110.0, 4940.0, 5000.0)
        repo.update()
        val s = db.signals().all().single { it.id == id }
        assertEquals("AMBIGUOUS", s.status); assertNotNull(s.lockedAtMillis); assertEquals(null, s.netPaise)
        assertEquals(`in`.smkt.vimana.core.signals.Outcome.Ambiguous::class, s.toOutcome()::class)
    }

    @Test fun olderV30SignalsKeepTheirRulesAndFlatCost() = runTest {
        val flat = SignalRepository(db, cost = { 25_000L }, clock = { now })
        val id = db.signals().insert(manual("v3.0"))
        now = day.atTime(LocalTime.of(15, 40)).atZone(`in`.smkt.vimana.data.IST)
        session(5005.0, 30, 5005.0, 5110.0, 4940.0, 5000.0) // v3.0 reads this as stop first
        flat.update()
        val s = db.signals().all().single { it.id == id }
        assertEquals("v3.0", s.ruleVersion); assertEquals("CLOSED", s.status); assertEquals("STOP", s.exitReason)
        assertEquals(25_000L, s.feesPaise); assertEquals(0L, s.slippagePaise); assertEquals(25_000L, s.costPaise)
    }

    @Test fun manualIdeasAreImportedOncePerDayAndKind() = runTest {
        seed()
        now = day.atTime(LocalTime.of(16, 0)).atZone(`in`.smkt.vimana.data.IST)
        val csv = "date,instrument,expiry,strike,entry_low,entry_high,stop,target1,target2,validity,note\n" +
            "2026-12-10,FUT,2026-12-29,,5000,5010,4950,5060,5100,,mine\n" +
            "2026-12-10,FUT,2026-12-29,,5001,5011,4950,5060,5100,,again\n" +
            "2026-12-10,CE,2026-12-29,5100,5000,5010,4950,5060,5100,,call\n" +
            "bad,FUT,2026-12-29,,5000,5010,4950,5060,5100,,\n"
        val msg = repo.importManual(csv)
        assertTrue(msg, msg.startsWith("Imported 2 ideas."))
        assertTrue(msg, msg.contains("Line 5") && msg.contains("already had a Manual idea"))
        val rows = db.signals().all()
        assertEquals(listOf("MANUAL", "MANUAL"), rows.map { it.source })
        assertEquals(now.toInstant().toEpochMilli(), rows.first().issuedAtMillis) // today: issued when imported, not back-dated
    }

    @Test fun labWindowRunsOnStoredThirtyMinuteBars() = runTest {
        seed()
        now = day.plusDays(1).atTime(LocalTime.of(16, 0)).atZone(`in`.smkt.vimana.data.IST)
        db.market().upsertCandles((0 until 13).map { i -> c(fut.key, "30m", ms(day, 9, 15) + 1_800_000L * i, 5080.0, 5085.0, 5075.0, 5080.0) })
        val w = `in`.smkt.vimana.core.signals.LabWindow(day, day)
        val r = repo.labWindow(w, `in`.smkt.vimana.core.signals.LabInterval.M30)
        assertNotNull(r)
        assertEquals(w, r!!.window)
        assertEquals(false, r.spotProxy)
        assertEquals(day, r.replay.from)
        assertEquals("2026-12-10 to 2026-12-10", r.label)
    }
    // Bug 14 Dec 2026: no pre-market idea appeared on the phone and nothing said why. Each reason is now reported.
    private suspend fun status() = repo.state.first().issueStatus?.text.orEmpty()

    @Test fun reportsWhenTodaysIdeaIsIssuedAndOnLaterChecks() = runTest {
        seed()
        repo.update()
        assertTrue(status(), status().startsWith("Today's idea was issued at 08:45"))
        assertEquals(true, repo.state.first().issueStatus?.issued)
        repo.update()
        assertEquals("Today's idea was issued earlier today.", status())
    }

    @Test fun reportsMissingOptionChain() = runTest {
        seed()
        db.runInTransaction { db.openHelper.writableDatabase.execSQL("DELETE FROM option_chain") }
        repo.update()
        assertTrue(status(), status().contains("option chain hasn't loaded"))
        assertEquals(0, db.signals().all().size)
    }

    @Test fun reportsDailyPricesBehind() = runTest {
        seed()
        db.runInTransaction { db.openHelper.writableDatabase.execSQL("DELETE FROM candles WHERE interval = '1d' AND instrumentKey = '${fut.key}'") }
        db.market().upsertCandles(listOf(
            c(fut.key, "1d", ms(day.minusDays(2), 9, 15), 4950.0, 5100.0, 4900.0, 5080.0),
            c(fut.key, "1m", ms(day.minusDays(1), 10, 0), 5000.0, 5000.0, 5000.0, 5000.0),
        ))
        repo.update()
        assertTrue(status(), status().contains("stop at ${day.minusDays(2)}"))
    }

    @Test fun reportsNoTradeWithTheReason() = runTest {
        seed()
        // Contract closed below its pivot while spot is above its average: the signals disagree.
        db.market().upsertCandles(listOf(c(fut.key, "1d", ms(day.minusDays(1), 9, 15), 5050.0, 5100.0, 4900.0, 4910.0)))
        repo.update()
        assertTrue(status(), status().startsWith("No trade today."))
        assertEquals(0, db.signals().all().size)
    }

    @Test fun reportsClosedMarketAndEarlyChecks() = runTest {
        seed()
        now = LocalDate.of(2026, 12, 12).atTime(LocalTime.of(9, 0)).atZone(`in`.smkt.vimana.data.IST)
        repo.update()
        assertTrue(status(), status().startsWith("Market closed today"))
        now = day.atTime(LocalTime.of(7, 30)).atZone(`in`.smkt.vimana.data.IST)
        repo.update()
        assertEquals("Today's idea is worked out from 08:15.", status())
    }
}

@RunWith(RobolectricTestRunner::class)
class BriefingInputsRepoTest {
    @Test fun sampleTradesAreNotCountedAsOpenPositions() {
        fun t(src: String, side: String, q: Int) = `in`.smkt.vimana.data.db.TransactionEntity(instrumentKey = "HAL:FUTURE:2026-12-29", underlying = "HAL",
            instrumentType = "FUTURE", expiryEpochDay = 1, strikePaise = null, lotSize = 150, side = side, quantity = q, pricePaise = 1, tradeEpochDay = 1,
            chargesPaise = 0, kind = "TRADE", notes = "", tradePlanId = null, source = src, externalRef = null, createdAtMillis = 0)
        val inp = `in`.smkt.vimana.data.buildInputs(emptyList(), emptyList(), emptyList(), listOf(t("SAMPLE", "BUY", 150), t("MANUAL", "BUY", 300)))
        assertEquals("HAL FUT 29 DEC +300", inp.items.single { it.label == "Your open positions" }.value)
    }

}
