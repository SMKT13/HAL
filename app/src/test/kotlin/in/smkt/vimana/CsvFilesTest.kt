package `in`.smkt.vimana

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.ui.common.readCsv
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/** CSV files are read off the screen thread and refused when far too large (review finding #5). */
@RunWith(RobolectricTestRunner::class)
class CsvFilesTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    private fun file(bytes: ByteArray) = File(ctx.cacheDir, "t.csv").apply { writeBytes(bytes) }.let { Uri.fromFile(it) }

    @Test fun readsTheWholeFile() = runTest {
        val text = "date,type\n2026-12-15,FUT\n"
        assertEquals(text, readCsv(ctx.contentResolver, file(text.toByteArray())))
    }

    @Test fun refusesAFileOverTheLimit() = runTest {
        val e = runCatching { readCsv(ctx.contentResolver, file(ByteArray(4096)), max = 1024) }.exceptionOrNull()
        assertTrue(e is IOException)
        assertEquals("The file is too large for a CSV import", e?.message)
    }
}
