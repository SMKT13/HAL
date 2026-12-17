package `in`.smkt.vimana

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.ui.common.DatabaseProblemScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Review 2026-12-17, finding 6: an unreadable database shows a recovery screen instead of crashing every launch. */
@RunWith(RobolectricTestRunner::class)
class DatabaseRecoveryTest {
    @get:Rule val compose = createComposeRule()
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test fun aFailedOpenIsReportedAndTriedAgainLater() {
        var calls = 0
        val good = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).allowMainThreadQueries().build()
        val c = AppContainer(app) { if (calls++ == 0) throw javax.crypto.AEADBadTagException("Tag mismatch") else good }
        val problem = c.databaseProblem()
        assertNotNull(problem)
        assertTrue(problem is javax.crypto.AEADBadTagException)
        assertNull("after setting the files aside, the next open is tried again", c.databaseProblem())
        good.close()
    }

    @Test fun settingAsideRenamesTheDatabaseAndKeyWithoutDeletingThem() {
        val db = app.getDatabasePath(VimanaDatabase.NAME).apply { parentFile?.mkdirs(); writeText("old data") }
        val wal = File(db.path + "-wal").apply { writeText("wal") }
        val key = File(app.noBackupFilesDir, "db.key").apply { parentFile?.mkdirs(); writeText("wrapped") }
        val suffix = AppContainer(app) { error("unused") }.setAsideUnreadableDatabase(nowMillis = 42)
        assertEquals(".unreadable-42", suffix)
        assertFalse(db.exists()); assertFalse(wal.exists()); assertFalse(key.exists())
        assertEquals("old data", File(db.path + suffix).readText())
        assertEquals("wal", File(wal.path + suffix).readText())
        assertEquals("wrapped", File(key.path + suffix).readText())
    }

    @Test fun startingEmptyNeedsAConfirmation() {
        var started = 0
        compose.setContent { DatabaseProblemScreen("AEADBadTagException") { started++ } }
        compose.onNodeWithText("Start with an empty app").performClick()
        assertEquals(0, started)
        compose.onNodeWithText("Start empty").performClick()
        assertEquals(1, started)
    }
}
