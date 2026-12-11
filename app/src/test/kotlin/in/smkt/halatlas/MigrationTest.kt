package `in`.smkt.halatlas

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import `in`.smkt.halatlas.data.db.AtlasDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Every schema version must upgrade to the current one without losing transaction history. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AtlasDatabase::class.java)

    @Test fun v1ToCurrentPreservesTransactions() {
        helper.createDatabase("migration-test", 1).apply {
            execSQL(
                "INSERT INTO transactions (instrumentKey, underlying, instrumentType, expiryEpochDay, strikePaise, lotSize, side, quantity, pricePaise, tradeEpochDay, chargesPaise, kind, notes, tradePlanId, source, externalRef, createdAtMillis, voided, voidReason) " +
                    "VALUES ('HAL:FUTURE:2026-12-29', 'HAL', 'FUTURE', 20816, NULL, 150, 'BUY', 300, 492735, 20788, 0, 'TRADE', '', NULL, 'MANUAL', NULL, 1, 0, NULL)"
            )
            close()
        }
        val db = helper.runMigrationsAndValidate("migration-test", AtlasDatabase.VERSION, true, *AtlasDatabase.MIGRATIONS)
        db.query("SELECT quantity, pricePaise FROM transactions").use { c ->
            c.moveToFirst()
            assertEquals(300, c.getInt(0))
            assertEquals(492735L, c.getLong(1))
        }
    }
}
