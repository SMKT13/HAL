package `in`.smkt.vimana

import android.os.Looper
import org.robolectric.Shadows.shadowOf

/**
 * After a test's activity is destroyed, runs what it posted to the main thread and gives background database reads and
 * writes it had already started a moment to end, so the test can close its in-memory database safely.
 */
internal fun settleAfterScreenClosed(waitMillis: Long = SETTLE_MS) {
    shadowOf(Looper.getMainLooper()).idle()
    Thread.sleep(waitMillis)
    shadowOf(Looper.getMainLooper()).idle()
}

private const val SETTLE_MS = 300L
