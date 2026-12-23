package `in`.smkt.vimana.ui.lock

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether the app needs unlocking. Locked when the app starts and after [GRACE_MS] or more in the background, so a
 * quick look at the broker app or the file picker does not ask again. Lives as long as the process.
 * This hides the screens; the database is encrypted separately, whether or not the lock is on.
 */
class AppLock(private val now: () -> Long = SystemClock::elapsedRealtime) {
    var locked by mutableStateOf(true)
        private set
    private var leftAt: Long? = null

    fun onLeave() { leftAt = now() }

    fun onReturn() {
        leftAt?.let { if (now() - it >= GRACE_MS) locked = true }
        leftAt = null
    }

    fun unlock() {
        locked = false
        leftAt = null
    }

    companion object { const val GRACE_MS = 60_000L }
}
