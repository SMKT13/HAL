package `in`.smkt.vimana

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import `in`.smkt.vimana.data.db.VimanaDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Every schema version must upgrade to the current one without losing transaction history. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), VimanaDatabase::class.java)

    @Test fun v1ToCurrentPreservesTransactions() {
        helper.createDatabase("migration-test", 1).apply {
            execSQL(
                "INSERT INTO transactions (instrumentKey, underlying, instrumentType, expiryEpochDay, strikePaise, lotSize, side, quantity, pricePaise, tradeEpochDay, chargesPaise, kind, notes, tradePlanId, source, externalRef, createdAtMillis, voided, voidReason) " +
                    "VALUES ('HAL:FUTURE:2026-12-29', 'HAL', 'FUTURE', 20816, NULL, 150, 'BUY', 300, 492735, 20788, 0, 'TRADE', '', NULL, 'MANUAL', NULL, 1, 0, NULL)"
            )
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-test", VimanaDatabase.VERSION, true, *VimanaDatabase.MIGRATIONS)
        db.query("SELECT quantity, pricePaise FROM transactions").use { c ->
            c.moveToFirst()
            assertEquals(300, c.getInt(0))
            assertEquals(492735L, c.getLong(1))
        }
    }

    @Test fun v10ToV11KeepsLossEntriesAndAddsEmptyVoidReason() {
        helper.createDatabase("migration-11", 10).apply {
            execSQL("INSERT INTO realised_adjustments (epochDay, amountPaise, note, createdAtMillis, voided) VALUES (20800, -50000000, 'Carried-forward loss', 1, 0)")
            execSQL("INSERT INTO realised_adjustments (epochDay, amountPaise, note, createdAtMillis, voided) VALUES (20801, 1000, 'old', 2, 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-11", 11, true, *VimanaDatabase.MIGRATIONS)
        db.query("SELECT amountPaise, voided, voidReason FROM realised_adjustments ORDER BY id").use { c ->
            c.moveToFirst()
            assertEquals(-50000000L, c.getLong(0))
            assertEquals(0, c.getInt(1))
            assertEquals(true, c.isNull(2))
            c.moveToNext()
            assertEquals(1, c.getInt(1))
        }
    }

    @Test fun v11ToV12KeepsTradesAndAddsAnEmptyTagTableThatRejectsDuplicates() {
        helper.createDatabase("migration-12", 11).apply {
            execSQL("INSERT INTO realised_adjustments (epochDay, amountPaise, note, createdAtMillis, voided) VALUES (20800, -50000000, 'Carried-forward loss', 1, 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-12", 12, true, *VimanaDatabase.MIGRATIONS)
        db.query("SELECT amountPaise FROM realised_adjustments").use { c -> c.moveToFirst(); assertEquals(-50000000L, c.getLong(0)) }
        db.query("SELECT COUNT(*) FROM trade_tags").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.execSQL("INSERT INTO trade_tags (txnId, tag, createdAtMillis) VALUES (7, 'NO_STOP', 1)")
        db.execSQL("INSERT OR IGNORE INTO trade_tags (txnId, tag, createdAtMillis) VALUES (7, 'NO_STOP', 2)")
        db.query("SELECT COUNT(*) FROM trade_tags").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
    }
}
