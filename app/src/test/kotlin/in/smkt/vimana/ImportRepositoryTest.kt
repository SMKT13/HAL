package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.OverlapChoice
import `in`.smkt.vimana.data.backup.BackupRepository
import `in`.smkt.vimana.data.PortfolioRepository
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.SettingsRepository
import `in`.smkt.vimana.ui.portfolio.draftFor
import `in`.smkt.vimana.core.portfolio.TransactionDraft
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** Saving and undoing an import against the real database. All trades are made up. */
@RunWith(RobolectricTestRunner::class)
class ImportRepositoryTest {
    private lateinit var db: VimanaDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var repo: PortfolioRepository
    private val header = "date,type,expiry,strike,side,quantity,price,charges,lot_size,ref\n"

    /** March: -3,000 less 40. July: +1,500 less 40. */
    private val march = "2026-03-02,FUT,2026-03-30,,BUY,150,120,20,150,a1\n2026-03-10,FUT,2026-03-30,,SELL,150,100,20,150,a2\n"
    private val july = "2026-07-02,FUT,2026-07-28,,BUY,150,120,20,150,b1\n2026-07-10,FUT,2026-07-28,,SELL,150,130,20,150,b2\n"
    private val julyKey = "HAL:FUTURE:2026-07-28"
    private val lossDate = LocalDate.of(2026, 6, 1)

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, VimanaDatabase::class.java).allowMainThreadQueries().build()
        settings = SettingsRepository(ctx)
        repo = PortfolioRepository(db, settings)
    }

    @After fun tearDown() = db.close()

    private suspend fun lifetime() = repo.state.first().summary.lifetimeRealised
    private suspend fun typeIn(date: String, side: String, price: String) {
        val ok = TransactionDraft(date, "FUT", expiry = "2026-07-28", side = side, quantity = "150", price = price, charges = "20", lotSize = "150")
            .validate() as TransactionDraft.Result.Ok
        repo.add(ok.transaction)
    }

    @Test fun previewSavesNothing() = runTest {
        val p = repo.imports.preview(header + march + july)
        assertEquals(4, p.plan.rows.size)
        assertTrue(db.transactions().all().isEmpty())
        assertNull(repo.imports.latest.first())
    }

    @Test fun aLossThatIncludesTheTradesIsNotCountedTwice() = runTest {
        repo.setCarriedForwardLoss(lossDate, Paise.of("100000"), "broker total")
        val p = repo.imports.preview(header + march + july)
        assertTrue(runCatching { repo.imports.save(p, null) }.isFailure) // must be answered
        assertTrue(db.transactions().all().isEmpty())
        repo.imports.save(p, lossIncludesThem = true)
        val s = repo.state.first()
        assertEquals(Paise.of("100000"), s.lossRecovery.startingLoss)
        assertEquals(Paise.of("1460"), s.lossRecovery.recoveredSoFar)
        assertEquals(Paise.of("-98540"), s.summary.lifetimeRealised)
        assertEquals(1, s.adjustments.size)
    }

    @Test fun aLossThatLeavesThemOutStaysAsEntered() = runTest {
        repo.setCarriedForwardLoss(lossDate, Paise.of("100000"), "")
        repo.imports.save(repo.imports.preview(header + march + july), lossIncludesThem = false)
        assertEquals(Paise.of("-101580"), lifetime())
        assertEquals(Paise.of("103040"), repo.state.first().lossRecovery.startingLoss)
    }

    @Test fun undoPutsEverythingBackAndTheFileCanBeImportedAgain() = runTest {
        repo.setCarriedForwardLoss(lossDate, Paise.of("100000"), "broker total")
        typeIn("2026-07-02", "BUY", "121")
        typeIn("2026-07-10", "SELL", "129")
        val mine = db.transactions().observeActive().first()
        db.tradeTags().setWithAudit(mine[1].id, "LATE_EXIT", true, 1L)
        val before = repo.state.first()

        val first = repo.imports.preview(header + march + july)
        assertEquals(OverlapChoice.KEEP_MINE, first.plan.overlaps.single().choice)
        val p = repo.imports.preview(first.file, mapOf(julyKey to OverlapChoice.USE_FILE))
        val o = repo.imports.save(p, lossIncludesThem = true)
        assertEquals(4 to 2, o.added to o.replaced)
        assertEquals(Paise.of("-98540"), lifetime())

        val batch = repo.imports.latest.first()!!
        assertEquals(4, batch.trades)
        val u = repo.imports.undo(batch.id)
        assertEquals(listOf(4, 2, true, false), listOf(u.removed, u.restored, u.lossRestored, u.lossChangedSince))
        val after = repo.state.first()
        assertEquals(before.summary.lifetimeRealised, after.summary.lifetimeRealised)
        assertEquals(before.lossRecovery, after.lossRecovery)
        assertEquals(mine, db.transactions().observeActive().first())
        assertEquals("${LossRecovery.CARRIED_FORWARD}: broker total", after.adjustments.single().note)
        assertEquals(listOf(mine[1].id), db.tradeTags().observeAll().first().map { it.txnId })
        assertNull(repo.imports.latest.first())
        assertTrue(runCatching { repo.imports.undo(batch.id) }.isFailure)

        val again = repo.imports.preview(p.file, p.choices)
        assertEquals(p.plan, again.plan)
        assertEquals(4, repo.imports.save(again, lossIncludesThem = true).added)
        assertEquals(Paise.of("-98540"), lifetime())
    }

    @Test fun undoTakesCorrectionsWithItAndLeavesALossChangedSince() = runTest {
        repo.setCarriedForwardLoss(lossDate, Paise.of("100000"), "")
        repo.imports.save(repo.imports.preview(header + march), lossIncludesThem = true)
        val sold = db.transactions().observeActive().first().first { it.side == "SELL" }
        // Corrected twice: the second correction must be found too.
        val once = repo.edit(sold.id, (draftFor(sold).copy(price = "101").validate() as TransactionDraft.Result.Ok).transaction, "typo")
        val fixed = db.transactions().byId(once)!!
        repo.edit(once, (draftFor(fixed).copy(price = "102").validate() as TransactionDraft.Result.Ok).transaction, "typo")
        repo.setCarriedForwardLoss(lossDate, Paise.of("80000"), "new statement")
        val u = repo.imports.undo(repo.imports.latest.first()!!.id)
        assertEquals(listOf(2, false, true), listOf(u.removed, u.lossRestored, u.lossChangedSince))
        assertTrue(db.transactions().observeActive().first().isEmpty())
        assertEquals(Paise.of("-80000"), lifetime())
    }

    @Test fun undoingOneImportLeavesTheEarlierOne() = runTest {
        repo.imports.save(repo.imports.preview(header + march), null)
        repo.imports.save(repo.imports.preview(header + march + july), null)
        assertEquals(Paise.of("-1580"), lifetime())
        repo.imports.undo(repo.imports.latest.first()!!.id)
        assertEquals(Paise.of("-3040"), lifetime())
        assertEquals(2, repo.imports.latest.first()!!.trades)
    }

    @Test fun aPreviewThatIsOutOfDateIsNotSaved() = runTest {
        val p = repo.imports.preview(header + july)
        typeIn("2026-07-02", "BUY", "120")
        val e = runCatching { repo.imports.save(p, null) }.exceptionOrNull()
        assertTrue(e!!.message!!, e.message!!.startsWith("Your trades changed since the preview"))
        assertEquals(1, db.transactions().observeActive().first().size)
    }

    @Test fun everyStepIsAudited() = runTest {
        repo.setCarriedForwardLoss(lossDate, Paise.of("100000"), "")
        repo.imports.save(repo.imports.preview(header + march), lossIncludesThem = true)
        repo.imports.undo(repo.imports.latest.first()!!.id)
        val log = db.audit().observeAll().first().groupingBy { "${it.entity} ${it.action}" }.eachCount()
        assertEquals(2, log["transaction IMPORT"])
        assertEquals(2, log["transaction VOID"])
        assertEquals(2, log["adjustment CREATE"])
        assertEquals(2, log["adjustment VOID"])
        assertEquals(1, log["adjustment RESTORE"])
        assertEquals(1, log["import IMPORT_FILE"])
        assertEquals(1, log["import UNDO_IMPORT"])
    }

    @Test fun anImportCanStillBeUndoneAfterRestoringABackup() = runTest {
        repo.setCarriedForwardLoss(lossDate, Paise.of("100000"), "")
        repo.imports.save(repo.imports.preview(header + march), lossIncludesThem = true)
        val backup = BackupRepository(db, settings)
        val file = backup.export("a long password".toCharArray(), "test")
        repo.imports.undo(repo.imports.latest.first()!!.id)
        backup.restore(backup.read(file, "a long password".toCharArray()).second)
        assertEquals(2, repo.imports.latest.first()!!.trades)
        val u = repo.imports.undo(repo.imports.latest.first()!!.id)
        assertEquals(2 to true, u.removed to u.lossRestored)
        assertEquals(Paise.of("-100000"), lifetime())
    }
}
