package `in`.smkt.vimana

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Review 2026-12-29: a refresh reads and works out thousands of prices, and ran on the screen's own thread when started by hand. */
@RunWith(RobolectricTestRunner::class)
class RefreshThreadTest {
    private class Stop : IllegalStateException("test stops here, before any network call")

    @Test fun aRefreshDoesNotRunOnTheCallersThread() = runTest {
        var usedBy: Thread? = null
        val c = AppContainer(ApplicationProvider.getApplicationContext<Application>()) { usedBy = Thread.currentThread(); throw Stop() }
        try { c.refreshNow() } catch (_: Stop) { /* expected: the database is refused */ }
        assertNotNull("the refresh reads the database", usedBy)
        assertNotSame(Thread.currentThread(), usedBy)
    }
}
