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

    @Test fun rolloverSavesBothTradesTogetherAndBooksARollover() = runTest {
        trade(Side.BUY, 300, "5000")
        val pos = repo.state.first().summary.valuations.single().position
        val next = fut.expiry!!.plusDays(30)
        // Invalid: nothing saved.
        assertTrue(repo.rollover(pos, LocalDate.now().toString(), next, "", "5100", "0", "0").isNotEmpty())
        assertEquals(1, db.transactions().all().size)
        assertTrue(repo.rollover(pos, LocalDate.now().toString(), next, "5050", "5100", "40", "40").isEmpty())
        val s = repo.state.first()
        val open = s.summary.valuations.single().position
        assertEquals(next, open.instrument.expiry); assertEquals(300, open.netQty)
        assertEquals(`in`.smkt.vimana.core.portfolio.RealisedKind.ROLLOVER, s.realised.single().kind)
        assertEquals(Paise.of("15000"), s.realised.single().gross)
        assertEquals(2, db.audit().observeAll().first().count { it.detail.contains("(rollover)") })
    }

    @Test fun rollPlannerPricesNearToFar() = runTest {
        fun month(days: Long) = fut.copy(expiry = LocalDate.now(`in`.smkt.vimana.data.IST).plusDays(days))
        db.transactions().insertWithAudit(
            Transaction(0, month(7), Side.BUY, 300, Paise.of("5000"), LocalDate.now().minusDays(1)).toEntity("MANUAL", null, 1L), 1L)
        quote(month(7).key, "5000"); quote(month(35).key, "5030")
        assertEquals("no far quote: not priced with the next month", null, repo.state.first().rollovers.single().spread)
        quote(month(63).key, "5075")
        val r = repo.state.first().rollovers.single()
        assertEquals(month(63).expiry, r.farExpiry)
        assertEquals(Paise.of("75"), r.spread)
        assertEquals("75 x 300", Paise.of("22500"), r.cost)
    }

    @Test fun rollPlannerSaysWhenItsPricesAreFromDifferentTimes() = runTest {
        fun month(days: Long) = fut.copy(expiry = LocalDate.now(`in`.smkt.vimana.data.IST).plusDays(days))
        db.transactions().insertWithAudit(
            Transaction(0, month(7), Side.BUY, 300, Paise.of("5000"), LocalDate.now().minusDays(1)).toEntity("MANUAL", null, 1L), 1L)
        val t = sessionMillis()
        suspend fun at(days: Long, px: String, millis: Long) =
            db.market().upsertQuotes(listOf(QuoteEntity(month(days).key, Paise.of(px).value, null, null, null, null, "test", millis)))
        at(7, "5000", t); at(35, "5030", t); at(63, "5075", t - 15 * 60_000)
        assertTrue(repo.state.first().rollovers.single().timesDiffer)
        at(63, "5075", t - 30_000)
        assertEquals(false, repo.state.first().rollovers.single().timesDiffer)
    }

    /** A time in today's IST session, so the snapshot guard sees prices from today. */
    private fun sessionMillis() = LocalDate.now(`in`.smkt.vimana.data.IST).atTime(10, 0).atZone(`in`.smkt.vimana.data.IST).toInstant().toEpochMilli()

    @Test fun dailyMtmSnapshotIsOnePerDayAndShownInHistory() = runTest {
        trade(Side.BUY, 150, "5000")
        db.market().upsertQuotes(listOf(QuoteEntity(fut.key, Paise.of("5100").value, Paise.of("5050").value, null, null, null, "test", sessionMillis())))
        assertTrue(repo.recordDailyMtm())
        db.market().upsertQuotes(listOf(QuoteEntity(fut.key, Paise.of("5150").value, Paise.of("5050").value, null, null, null, "test", sessionMillis())))
        assertTrue(repo.recordDailyMtm())
        val h = repo.state.first().mtmHistory
        assertEquals(1, h.size)
        assertEquals(repo.state.first().summary.todayPnl, h.single().dayPnl)
    }

    /** Review 2026-12-17, finding 2: a refresh that left yesterday's prices saved yesterday's move under today. */
    @Test fun dailyMtmIsNotSavedFromPricesOlderThanTodaysSession() = runTest {
        trade(Side.BUY, 150, "5000")
        val yesterday = sessionMillis() - 24L * 3600 * 1000
        db.market().upsertQuotes(listOf(QuoteEntity(fut.key, Paise.of("5100").value, Paise.of("5050").value, null, null, null, "test", yesterday)))
        assertEquals(false, repo.recordDailyMtm())
        val preOpen = LocalDate.now(`in`.smkt.vimana.data.IST).atTime(8, 30).atZone(`in`.smkt.vimana.data.IST).toInstant().toEpochMilli()
        db.market().upsertQuotes(listOf(QuoteEntity(fut.key, Paise.of("5100").value, Paise.of("5050").value, null, null, null, "test", preOpen)))
        assertEquals(false, repo.recordDailyMtm())
        assertTrue(repo.state.first().mtmHistory.isEmpty())
    }

    @Test fun optionInNextExpiryGetsGreeksFromItsOwnChain() = runTest {
        val next = fut.expiry!!.plusDays(30)
        val ce = Instrument("HAL", InstrumentType.CALL, next, Paise.of("5000"), 150)
        db.transactions().insertWithAudit(Transaction(0, ce, Side.BUY, 150, Paise.of("100"), LocalDate.now()).toEntity("MANUAL", null, 1L), 1L)
        db.derivatives().upsertChain(listOf(
            `in`.smkt.vimana.data.db.OptionChainRowEntity("HAL", fut.expiry!!.toEpochDay(), 1, Paise.of("5000").value, 500_000, 150,
                null, null, null, null, 0.3, null, null, null, null, 0.3, "test"),
            `in`.smkt.vimana.data.db.OptionChainRowEntity("HAL", next.toEpochDay(), 1, Paise.of("5000").value, 500_000, 150,
                null, null, null, null, 0.3, null, null, null, null, 0.3, "test"),
        ))
        quote("HAL:FUTURE:$next", "5000"); quote(ce.key, "110")
        val leg = repo.state.first().legs.single { it.position.instrument.key == ce.key }
        assertNotNull(leg.gamma); assertNotNull(leg.delta)
        assertTrue(leg.theta!! < 0)
    }

    private suspend fun boughtPut(expiry: LocalDate) {
        val pe = Instrument("HAL", InstrumentType.PUT, expiry, Paise.of("4400"), 150)
        db.transactions().insertWithAudit(Transaction(0, pe, Side.BUY, 300, Paise.of("29.45"), LocalDate.now().minusDays(10)).toEntity("MANUAL", null, 1L), 1L)
    }

    @Test fun anExpiredUnsettledOptionDoesNotHideTheBooksDelta() = runTest {
        trade(Side.BUY, 300, "5760.75"); quote(fut.key, "5763")
        boughtPut(LocalDate.now().minusDays(1))
        val s = repo.state.first()
        assertEquals(2, s.legs.size)
        assertEquals(300.0, s.netDelta!!, 1e-9)
    }

    @Test fun aPutEndingBeforeTheFutureShowsAsAHedgeGapEverywhere() = runTest {
        trade(Side.BUY, 300, "5760.75"); quote(fut.key, "5763")
        val end = LocalDate.now().plusDays(5)
        boughtPut(end)
        val s = repo.state.first()
        val gap = s.hedge!!.gap!!
        assertEquals(end, gap.hedgeEnds); assertEquals(300, gap.unprotectedQty); assertEquals(fut.expiry, gap.until)
        val day = java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH)
        val text = `in`.smkt.vimana.ui.portfolio.gapSentence(gap)
        assertTrue(text, text.startsWith("Hedge gap: after ${end.format(day)}, 300 qty has no protection until ${fut.expiry!!.format(day)}."))
    }

    /** Review 2026-12-24: the nearest expiry's puts were offered for a later future, as if both ended on the same day. */
    @Test fun otherWaysToHedgeUsePutsThatLastAsLongAsTheFuture() = runTest {
        trade(Side.BUY, 300, "5000")
        quote(fut.key, "5000")
        suspend fun chain(expiry: LocalDate) = db.derivatives().upsertChain((-6..0).map { k ->
            `in`.smkt.vimana.data.db.OptionChainRowEntity("HAL", expiry.toEpochDay(), System.currentTimeMillis(), (5000L + k * 100) * 100, 500000, 150,
                1000, 1000, 0, 10, 0.25, 1000, 1000, 0, 10, 0.25, "test")
        })
        chain(fut.expiry!!.minusDays(15))
        assertTrue("only an earlier expiry is stored", repo.state.first().finder!!.alternatives.isEmpty())
        chain(fut.expiry!!)
        chain(fut.expiry!!.plusDays(28))
        val found = repo.state.first().finder!!.alternatives
        assertEquals(3, found.size)
        assertEquals(setOf(fut.expiry), found.map { it.instrument.expiry }.toSet())
    }

    /** Review 2026-12-24: one expired, unsettled leg stopped the day's P&L from being saved for every later day. */
    @Test fun dailyMtmIsSavedWhileAnExpiredLegWaitsForSettlement() = runTest {
        trade(Side.BUY, 150, "5000")
        val old = Instrument("HAL", InstrumentType.PUT, LocalDate.now(`in`.smkt.vimana.data.IST).minusDays(1), Paise.of("4400"), 150)
        db.transactions().insertWithAudit(Transaction(0, old, Side.BUY, 150, Paise.of("20"), LocalDate.now().minusDays(9)).toEntity("MANUAL", null, 1L), 1L)
        db.market().upsertQuotes(listOf(
            QuoteEntity(fut.key, Paise.of("5100").value, Paise.of("5050").value, null, null, null, "test", sessionMillis()),
            QuoteEntity(old.key, Paise.of("1").value, Paise.of("3").value, null, null, null, "test", sessionMillis() - 24L * 3600 * 1000)))
        assertTrue(repo.recordDailyMtm())
        assertEquals(Paise.of("7500"), repo.state.first().mtmHistory.single().dayPnl)
    }

    /** Review 2026-12-24: on closed days, and before the day's first prices, the last session's move was called today's. */
    @Test fun pnlSaysWhichSessionItIsFrom() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val thursday = LocalDate.of(2026, 12, 24)
        db.transactions().insertWithAudit(Transaction(0, fut.copy(expiry = LocalDate.of(2027, 2, 23)), Side.BUY, 150, Paise.of("5000"),
            thursday.minusDays(9)).toEntity("MANUAL", null, 1L), 1L)
        val close = thursday.atTime(15, 29).atZone(`in`.smkt.vimana.data.IST).toInstant().toEpochMilli()
        db.market().upsertQuotes(listOf(QuoteEntity("HAL:FUTURE:2027-02-23", 510000, 505000, null, null, null, "test", close)))
        suspend fun on(d: LocalDate) = PortfolioRepository(db, SettingsRepository(ctx), kotlinx.coroutines.flow.flowOf(d)).state.first()
        assertEquals(thursday, on(thursday).pnlDay)
        assertEquals("the weekend after", thursday, on(thursday.plusDays(2)).pnlDay)
        assertEquals(Paise.of("7500"), on(thursday.plusDays(2)).summary.todayPnl)
    }
}
