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

    @Test fun editVoidsOriginalAndInsertsCorrection() = runTest {
        repo.import(csv)
        val fut = db.transactions().observeActive().first().first { it.instrumentType == "FUTURE" }
        val corrected = `in`.smkt.vimana.ui.portfolio.draftFor(fut).copy(price = "4900").validate()
            as `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Ok
        repo.edit(fut.id, corrected.transaction, "wrong price")
        val active = db.transactions().observeActive().first()
        assertEquals(2, active.size)
        assertEquals(490000L, active.first { it.instrumentType == "FUTURE" }.pricePaise)
        val old = db.transactions().byId(fut.id)!!
        assertTrue(old.voided)
        assertEquals("Edited: wrong price", old.voidReason)
    }

    @Test fun removePositionVoidsOnlyTheOpenCycle() = runTest {
        val k = "HAL:FUTURE:$expiry"
        val d = LocalDate.now().minusDays(10)
        repo.import("""
            date,type,expiry,strike,side,quantity,price,lot_size
            $d,FUT,$expiry,,BUY,150,4000,150
            ${d.plusDays(1)},FUT,$expiry,,SELL,150,4100,150
            ${d.plusDays(2)},FUT,$expiry,,BUY,300,4200,150
            ${d.plusDays(3)},FUT,$expiry,,SELL,300,4150,150
            ${d.plusDays(4)},FUT,$expiry,,BUY,300,4300,150
        """.trimIndent())
        val realisedBefore = repo.state.first().summary.lifetimeRealised
        assertEquals(Paise.of("0"), realisedBefore) // +15,000 then -15,000
        val plan = repo.removalPlan(k)
        assertEquals(1, plan.trades.size)
        assertEquals(4, plan.keptEarlier)
        assertTrue(plan.realising.isEmpty())
        assertEquals(1, repo.removePosition(plan, "entered by mistake", confirmRealising = false))
        val s = repo.state.first()
        assertTrue(s.summary.valuations.none { it.position.instrument.key == k })
        assertEquals(realisedBefore, s.summary.lifetimeRealised)
        assertEquals(4, s.transactions.count { it.instrumentKey == k })
    }

    @Test fun removalOfCycleWithPartialCloseNeedsConfirmation() = runTest {
        val k = "HAL:FUTURE:$expiry"
        val d = LocalDate.now().minusDays(5)
        repo.import("""
            date,type,expiry,strike,side,quantity,price,lot_size
            $d,FUT,$expiry,,BUY,300,4000,150
            ${d.plusDays(1)},FUT,$expiry,,SELL,150,4100,150
        """.trimIndent())
        val plan = repo.removalPlan(k)
        assertEquals(2, plan.trades.size)
        assertEquals(1, plan.realising.size)
        assertTrue(runCatching { repo.removePosition(plan, "mistake", confirmRealising = false) }.isFailure)
        assertEquals(2, db.transactions().observeActive().first().size)
        assertEquals(2, repo.removePosition(plan, "mistake", confirmRealising = true))
        assertEquals(Paise.ZERO, repo.state.first().summary.lifetimeRealised)
    }

    @Test fun editKeepsSameDayOrder() = runTest {
        val d = LocalDate.now().minusDays(2)
        repo.import("""
            date,type,expiry,strike,side,quantity,price,lot_size
            $d,FUT,$expiry,,BUY,150,4000,150
            $d,FUT,$expiry,,SELL,150,4100,150
        """.trimIndent())
        val open = db.transactions().observeActive().first().first { it.side == "BUY" }
        val ok = `in`.smkt.vimana.ui.portfolio.draftFor(open).copy(price = "4010").validate() as `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Ok
        repo.edit(open.id, ok.transaction, "typo")
        val s = repo.state.first()
        assertEquals(Paise.of("13500"), s.summary.lifetimeRealised) // (4100 - 4010) x 150, still long-then-close
        assertTrue(s.summary.valuations.isEmpty())
        assertEquals(open.id, db.transactions().observeActive().first().first { it.side == "BUY" }.orderKey)
    }

    @Test fun settlementCannotBeEdited() = runTest {
        val past = LocalDate.now().minusDays(3)
        repo.import("""
            date,type,expiry,strike,side,quantity,price,lot_size
            ${past.minusDays(5)},PE,$past,4400,BUY,150,20,150
        """.trimIndent())
        val pos = repo.state.first().expiredOpen.single()
        repo.settleExpiry(pos, Paise.of("4500"))
        val settlement = db.transactions().observeActive().first().first { it.kind != "TRADE" }
        val draft = `in`.smkt.vimana.ui.portfolio.draftFor(settlement).validate() as `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Ok
        assertTrue(runCatching { repo.edit(settlement.id, draft.transaction, "x") }.isFailure)
        assertTrue(!db.transactions().byId(settlement.id)!!.voided)
    }

    /** Review 2026-12-17, finding 11: settlement charges (e.g. STT on exercise) are recorded and count in realised P&L. */
    /** Review 2026-12-17, finding 12: re-importing a row whose trade was removed says so instead of "already imported". */
    @Test fun reimportOfARemovedTradeIsReportedApart() = runTest {
        val csv = "date,type,expiry,side,quantity,price,lot_size\n${LocalDate.now().minusDays(2)},FUT,${LocalDate.now().plusDays(20)},BUY,150,100,150\n" +
            "${LocalDate.now().minusDays(1)},FUT,${LocalDate.now().plusDays(20)},BUY,150,101,150\n"
        assertEquals(2, repo.import(csv).added)
        val first = db.transactions().observeActive().first().first()
        repo.void(first.id, "wrong row")
        val again = repo.import(csv)
        assertEquals(0, again.added)
        assertEquals(1, again.duplicates)
        assertEquals(1, again.matchedRemoved)
    }

    @Test fun settlementChargesCountInRealisedPnl() = runTest {
        val past = LocalDate.now().minusDays(3)
        repo.import("""
            date,type,expiry,strike,side,quantity,price,lot_size
            ${past.minusDays(5)},PE,$past,4400,BUY,150,20,150
        """.trimIndent())
        val pos = repo.state.first().expiredOpen.single()
        repo.settleExpiry(pos, Paise.of("4300"), Paise.of("22.50")) // intrinsic 100 per unit
        val s = repo.state.first()
        assertEquals(Paise.of("12000") - Paise.of("22.50"), s.summary.lifetimeRealised) // (100 - 20) x 150 - charges
        assertEquals(Paise.of("22.50").value, db.transactions().observeActive().first().single { it.kind != "TRADE" }.chargesPaise)
    }

    @Test fun carriedLossReplacementKeepsGivenDateAndIsAtomic() = runTest {
        val start = LocalDate.now().minusMonths(2)
        repo.setCarriedForwardLoss(start, Paise.of("100000"), "")
        // Amount-only change: the dialog passes the original date back.
        repo.setCarriedForwardLoss(start, Paise.of("120000"), "")
        var r = repo.state.first().lossRecovery
        assertEquals(start, r.startDate)
        assertEquals(Paise.of("120000"), r.startingLoss)
        // Date-only change.
        repo.setCarriedForwardLoss(start.minusMonths(1), Paise.of("120000"), "")
        r = repo.state.first().lossRecovery
        assertEquals(start.minusMonths(1), r.startDate)
        assertEquals(1, db.adjustments().activeOnce().size)
        // Other historical P&L entries are untouched by replacement.
        repo.addAdjustment(start.minusMonths(6), Paise.of("-5000"), "older account")
        repo.setCarriedForwardLoss(start, Paise.of("90000"), "")
        assertEquals(2, db.adjustments().activeOnce().size)
        assertEquals(Paise.of("-95000"), repo.state.first().summary.lifetimeRealised)
    }

    @Test fun carriedForwardLossIsTrackedAndReplaced() = runTest {
        repo.setCarriedForwardLoss(LocalDate.now().minusDays(3), Paise.of("250000"), "to date")
        var r = repo.state.first().lossRecovery
        assertEquals(Paise.of("250000"), r.startingLoss)
        assertEquals(Paise.of("250000"), r.remainingRealised)
        repo.setCarriedForwardLoss(LocalDate.now().minusDays(3), Paise.of("200000"), "")
        r = repo.state.first().lossRecovery
        assertEquals(Paise.of("200000"), r.startingLoss)
        assertEquals(1, db.adjustments().observeActive().first().size)
    }

    @Test fun removingALossEntryKeepsItsReasonAndOneAuditRecord() = runTest {
        val id = repo.addAdjustment(LocalDate.now().minusDays(2), Paise.of("-4000"), "typo")
        assertEquals(true, repo.voidAdjustment(id, "Entered twice"))
        assertEquals(false, repo.voidAdjustment(id, "again"))
        val row = db.query("SELECT voided, voidReason FROM realised_adjustments WHERE id = ?", arrayOf(id)).use { c ->
            c.moveToFirst(); c.getInt(0) to c.getString(1)
        }
        assertEquals(1 to "Entered twice", row)
        val audits = db.audit().observeAll().first().filter { it.entity == "adjustment" && it.entityId == id && it.action == "VOID" }
        assertEquals(listOf("Entered twice"), audits.map { it.detail })
    }

    @Test fun tagsAreAuditedIgnoreDuplicatesAndNeverChangePnl() = runTest {
        repo.import(csv)
        val before = repo.state.first().summary
        val fut = db.transactions().observeActive().first().first { it.instrumentType == "FUTURE" }
        val tags = db.tradeTags()
        assertTrue(tags.setWithAudit(fut.id, "NO_STOP", true, 1L))
        assertEquals(false, tags.setWithAudit(fut.id, "NO_STOP", true, 2L)) // already there: no change, no audit
        assertTrue(tags.setWithAudit(fut.id, "FOMO", true, 3L))
        assertEquals(setOf("NO_STOP", "FOMO"), tags.observeAll().first().map { it.tag }.toSet())
        assertTrue(tags.setWithAudit(fut.id, "FOMO", false, 4L))
        assertEquals(false, tags.setWithAudit(fut.id, "FOMO", false, 5L))
        assertEquals(listOf("NO_STOP"), tags.observeAll().first().map { it.tag })
        val audit = db.audit().observeAll().first().filter { it.entity == "trade_tag" }
        assertEquals(listOf("TAG", "TAG", "UNTAG"), audit.sortedBy { it.atMillis }.map { it.action })
        val after = repo.state.first().summary
        assertEquals(before.lifetimeRealised, after.lifetimeRealised)
        assertEquals(before.valuations.map { it.position }, after.valuations.map { it.position })
    }

    @Test fun editingATradeKeepsItsTagsOnTheCorrectedTrade() = runTest {
        repo.import(csv)
        val fut = db.transactions().observeActive().first().first { it.instrumentType == "FUTURE" }
        db.tradeTags().setWithAudit(fut.id, "LATE_EXIT", true, 1L)
        val corrected = `in`.smkt.vimana.ui.portfolio.draftFor(fut).copy(price = "4900").validate()
            as `in`.smkt.vimana.core.portfolio.TransactionDraft.Result.Ok
        val newId = repo.edit(fut.id, corrected.transaction, "wrong price")
        val rows = db.tradeTags().observeAll().first()
        assertTrue(rows.any { it.txnId == newId && it.tag == "LATE_EXIT" })
    }
}
