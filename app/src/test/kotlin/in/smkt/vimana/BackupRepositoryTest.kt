package `in`.smkt.vimana

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.core.backup.BackupException
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.PortfolioRepository
import `in`.smkt.vimana.data.backup.BackupRepository
import `in`.smkt.vimana.data.db.ChatMessageEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class BackupRepositoryTest {
    private lateinit var db: VimanaDatabase
    private lateinit var portfolio: PortfolioRepository
    private lateinit var backup: BackupRepository
    private val expiry = LocalDate.now().plusYears(1).withDayOfMonth(28)
    private val csv = """
        date,type,expiry,strike,side,quantity,price,lot_size
        ${LocalDate.now()},FUT,$expiry,,BUY,300,4927.35,150
        ${LocalDate.now()},PE,$expiry,4400,BUY,300,29.45,150
    """.trimIndent()
    private val pw = "backup-pass-1".toCharArray()

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, VimanaDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(ctx)
        portfolio = PortfolioRepository(db, settings)
        backup = BackupRepository(db, settings)
    }
    @After fun tearDown() = db.close()

    @Test fun roundTripRestoresRecordsAndPnl() = runTest {
        portfolio.import(csv)
        portfolio.addAdjustment(LocalDate.now(), Paise.of("-43900"), "History")
        db.chat().insert(ChatMessageEntity(conversationId = 1, role = "USER", text = "hi", mode = "STANDARD", provider = "LOCAL", sharedPortfolio = false, atMillis = 1))
        db.market().upsertQuotes(listOf(
            QuoteEntity("HAL:FUTURE:$expiry", 480520, null, null, null, null, "test", 1L),
            QuoteEntity("HAL:PUT:$expiry:440000", 1000, null, null, null, null, "test", 1L),
        ))
        val before = portfolio.state.first { it.summary.openPnl != null }.summary
        val file = backup.export(pw, "test")

        // Change data after the backup: void a trade and add another.
        portfolio.void(portfolio.state.first().transactions.first().id, "mistake")
        db.chat().deleteAll()

        val (preview, root) = backup.read(file, pw)
        assertEquals(2, preview.counts["transactions"])
        assertEquals(1, preview.counts["realised_adjustments"])
        assertEquals(1, preview.counts["chat_messages"])
        backup.restore(root)

        val after = portfolio.state.first { it.summary.openPnl != null }.summary
        assertEquals(Paise.of("-42480"), after.openPnl)
        assertEquals(before.lifetimeNet, after.lifetimeNet)
        assertEquals(2, portfolio.state.first().transactions.size)
        assertEquals(1, db.chat().observeConversation(1).first().size)
        assertTrue("restore is audited", db.audit().observeAll().first().any { it.action == "RESTORE" })
        assertEquals("market data is not part of a backup but is left alone", 2, db.market().observeQuotes().first().size)
    }

    /** Review 2026-12-17, finding 13: restore keeps this phone's own audit history instead of replacing it. */
    @Test fun restoreKeepsAuditEntriesMadeAfterTheBackupWithoutDuplicates() = runTest {
        portfolio.import(csv)
        val file = backup.export(pw, "test")
        val atBackup = db.audit().observeAll().first().size
        portfolio.void(portfolio.state.first().transactions.first().id, "mistake after backup")
        backup.restore(backup.read(file, pw).second)
        val log = db.audit().observeAll().first()
        assertTrue("the void made after the backup is still in the log", log.any { it.action == "VOID" && it.detail == "mistake after backup" })
        assertEquals("backup entries + the later void + the restore entry, nothing doubled", atBackup + 2, log.size)
        assertEquals(2, portfolio.state.first().transactions.size)
    }

    @Test fun aFileOverTheLimitIsRefusedBeforeItIsAllRead() {
        val big = java.io.ByteArrayInputStream(ByteArray(2048))
        val e = runCatching { BackupRepository.readLimited(big, max = 1024) }.exceptionOrNull()
        assertTrue(e is `in`.smkt.vimana.core.backup.BackupException)
        assertEquals(10, BackupRepository.readLimited(java.io.ByteArrayInputStream(ByteArray(10)), max = 1024).size)
    }

    @Test fun restoreClearsALossCapTheBackupDidNotHave() = runTest {
        val s = SettingsRepository(ApplicationProvider.getApplicationContext())
        s.setMonthlyLossCap(null); s.setRecoveryTarget(null)
        portfolio.import(csv)
        val file = backup.export(pw, "test") // made with the cap and target off
        s.setMonthlyLossCap(5_000_000); s.setRecoveryTarget(LocalDate.now().plusMonths(6).toEpochDay())
        backup.restore(backup.read(file, pw).second)
        assertEquals(null, s.settings.first().monthlyLossCapPaise)
        assertEquals(null, s.settings.first().recoveryTargetEpochDay)
    }

    @Test fun closingLevelsAndRulesRoundTripAndAnOlderBackupLeavesThemAlone() = runTest {
        val s = SettingsRepository(ApplicationProvider.getApplicationContext())
        val levels = `in`.smkt.vimana.core.strategy.ClosingLevels(Paise.of("900"), Paise.of("1100"), Paise.of("1000"), LocalDate.of(2026, 6, 1),
            steppedUpOn = LocalDate.of(2026, 5, 20))
        try {
            s.setClosingLevels(levels); s.setMyRules("Two lots at most\nOne put per lot")
            portfolio.import(csv)
            val file = backup.export(pw, "test")
            s.setClosingLevels(null); s.setMyRules(null)
            assertEquals(null, s.settings.first().closingLevels)
            val root = backup.read(file, pw).second
            backup.restore(root)
            assertEquals(levels, s.settings.first().closingLevels)
            assertEquals("Two lots at most\nOne put per lot", s.settings.first().myRules)
            val old = kotlinx.serialization.json.JsonObject(root + ("settings" to kotlinx.serialization.json.JsonObject(emptyMap())))
            backup.restore(old)
            assertEquals("a backup from before 1.21.0 must not switch the alert off", levels, s.settings.first().closingLevels)
        } finally { s.setClosingLevels(null); s.setMyRules(null) }
    }

    @Test fun sizingSettingsRoundTripThroughABackup() = runTest {
        val s = SettingsRepository(ApplicationProvider.getApplicationContext())
        s.setSizing(1_000_000_00, 150) // ₹10 lakh, 1.5%
        portfolio.import(csv)
        val file = backup.export(pw, "test")
        s.setSizing(null, 100)
        backup.restore(backup.read(file, pw).second)
        assertEquals(1_000_000_00L, s.settings.first().tradingCapitalPaise)
        assertEquals(150, s.settings.first().riskPerTradeBps)
        s.setSizing(5L, 9_999)
        assertEquals("risk is capped at 5%", 500, s.settings.first().riskPerTradeBps)
    }

    @Test fun showExtraToolsRoundTripsThroughABackup() = runTest {
        val s = SettingsRepository(ApplicationProvider.getApplicationContext())
        try {
            s.setShowExtras(true)
            portfolio.import(csv)
            val file = backup.export(pw, "test")
            s.setShowExtras(false)
            backup.restore(backup.read(file, pw).second)
            assertEquals(true, s.settings.first().showExtras)
        } finally { s.setShowExtras(false) }
    }

    @Test fun settingsFailingAfterTheRecordsSaySoInsteadOfNothingChanged() = runTest {
        portfolio.import(csv)
        val file = backup.export(pw, "test")
        portfolio.void(portfolio.state.first().transactions.first().id, "mistake")
        backup.settingsWriter = { error("disk full") }
        val e = runCatching { backup.restore(backup.read(file, pw).second) }.exceptionOrNull()
        assertTrue(e?.message.orEmpty(), e?.message.orEmpty().startsWith("Records were restored, but settings could not be"))
        assertEquals("the records themselves were restored", 2, portfolio.state.first().transactions.size)
    }

    @Test fun signalLedgerAndYourTradesSurviveARestore() = runTest {
        val sig = `in`.smkt.vimana.data.db.SignalEntity(ruleVersion = "v3.0", source = "PRE_MARKET", validity = "INTRADAY", underlying = "HAL",
            instrumentType = "FUTURE", expiryEpochDay = expiry.toEpochDay(), strikePaise = null, lotSize = 150, side = "LONG",
            entryLowPaise = 500000, entryHighPaise = 501000, stopPaise = 495000, target1Paise = 506000, target2Paise = 510000,
            issuedAtMillis = 1, tradeEpochDay = 1, regime = "Ranging", reason = "test", status = "CLOSED", netPaise = 12345, lockedAtMillis = 2)
        val id = db.signals().insert(sig)
        db.signalTakes().record(`in`.smkt.vimana.data.db.SignalTakeEntity(signalId = id, entryTimeMillis = 1, entryPaise = 500500, quantity = 150,
            exitTimeMillis = 2, exitPaise = 509000, chargesPaise = 10000, createdAtMillis = 0), 3)
        val file = backup.export(pw, "test")
        db.openHelper.writableDatabase.execSQL("DELETE FROM signal_takes")
        db.openHelper.writableDatabase.execSQL("DELETE FROM signals")
        val (preview, root) = backup.read(file, pw)
        assertEquals(1, preview.counts["signals"]); assertEquals(1, preview.counts["signal_takes"])
        backup.restore(root)
        val restored = db.signals().all().single()
        assertEquals(12345L, restored.netPaise); assertEquals(2L, restored.lockedAtMillis)
        assertEquals(509000L, db.signalTakes().active(id).single().exitPaise)
    }

    @Test fun journalTagsSurviveARestore() = runTest {
        db.tradeTags().setWithAudit(42, "NO_STOP", true, 1)
        db.tradeTags().setWithAudit(42, "FOMO", true, 2)
        val file = backup.export(pw, "test")
        db.openHelper.writableDatabase.execSQL("DELETE FROM trade_tags")
        val (preview, root) = backup.read(file, pw)
        assertEquals(2, preview.counts["trade_tags"])
        backup.restore(root)
        assertEquals(setOf("NO_STOP", "FOMO"), db.tradeTags().observeAll().first().map { it.tag }.toSet())
    }

    @Test fun priceAlertsChargeRatesAndSlippageSurviveARestore() = runTest {
        val alertId = db.priceAlerts().save(`in`.smkt.vimana.data.db.PriceAlertEntity(legKey = "HAL:FUTURE:$expiry", underlying = "HAL",
            watchKey = "NSE_EQ|HAL", direction = "BELOW", levelPaise = 480000, note = "stop", legQuantityAtCreate = 150, createdAtMillis = 0), null, 1)
        db.priceAlerts().flagOrphan(alertId, "Leg closed", 2)
        `in`.smkt.vimana.data.ChargesRepository(db) { 1L }.ensureSeeded()
        val settings = SettingsRepository(ApplicationProvider.getApplicationContext())
        settings.setSlippageTicks(3)
        val file = backup.export(pw, "test")
        db.openHelper.writableDatabase.execSQL("DELETE FROM price_alerts")
        db.openHelper.writableDatabase.execSQL("DELETE FROM fee_schedule")
        settings.setSlippageTicks(1)
        val (preview, root) = backup.read(file, pw)
        assertEquals(1, preview.counts["price_alerts"])
        assertEquals(`in`.smkt.vimana.core.charges.FeeRates.DEFAULTS.size, preview.counts["fee_schedule"])
        backup.restore(root)
        val a = db.priceAlerts().active().single()
        assertEquals(480000L, a.levelPaise); assertEquals("Leg closed", a.orphanReason)
        assertEquals(`in`.smkt.vimana.core.charges.FeeRates.DEFAULTS.size, db.feeSchedule().all().size)
        assertEquals(3, settings.settings.first().slippageTicks)
    }

    @Test fun wrongPasswordChangesNothing() = runTest {
        portfolio.import(csv)
        val file = backup.export(pw, "test")
        try { backup.read(file, "not-the-password".toCharArray()); fail() } catch (e: BackupException) { assertTrue(e.message!!.contains("Wrong password")) }
        assertEquals(2, portfolio.state.first().transactions.size)
    }
}
