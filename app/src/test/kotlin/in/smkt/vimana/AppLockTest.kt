package `in`.smkt.vimana

import android.app.Application
import android.app.KeyguardManager
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.data.settings.SettingsRepository
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.lock.AppLock
import `in`.smkt.vimana.ui.lock.LockGate
import `in`.smkt.vimana.ui.lock.deviceHasScreenLock
import `in`.smkt.vimana.ui.theme.VimanaTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The optional app lock (1.15.0): when it locks, and that nothing private is drawn while it is locked. */
@RunWith(RobolectricTestRunner::class)
class AppLockTest {
    @get:Rule val rule = createComposeRule()
    private var now = 1_000_000L
    private val lock = AppLock { now }

    @Test fun startsLockedAndOpensAfterUnlock() {
        assertTrue(lock.locked)
        lock.unlock()
        assertFalse(lock.locked)
    }

    @Test fun aShortTripToAnotherAppDoesNotLock() {
        lock.unlock()
        lock.onLeave(); now += AppLock.GRACE_MS - 1; lock.onReturn()
        assertFalse(lock.locked)
    }

    @Test fun oneMinuteAwayLocks() {
        lock.unlock()
        lock.onLeave(); now += AppLock.GRACE_MS; lock.onReturn()
        assertTrue(lock.locked)
    }

    @Test fun shortTripsDoNotAddUp() {
        lock.unlock()
        repeat(3) { lock.onLeave(); now += AppLock.GRACE_MS / 2; lock.onReturn(); now += AppLock.GRACE_MS }
        assertFalse(lock.locked)
    }

    @Test fun aSlowPinEntryDoesNotLockAgain() {
        // On older phones the PIN screen is another app: leave, unlock, then return.
        lock.onLeave(); now += 2 * AppLock.GRACE_MS; lock.unlock(); lock.onReturn()
        assertFalse(lock.locked)
    }

    private fun gate(enabled: Boolean?, screenLock: Boolean = true, onUnlock: () -> Unit = {}) = rule.setContent {
        VimanaTheme(ThemeMode.DARK) { LockGate(enabled, lock, { screenLock }, null, onUnlock) { Text("Open P&L") } }
    }

    @Test fun lockedShowsNoPrivateContentUntilUnlocked() {
        var asked = 0
        gate(enabled = true) { asked++ }
        rule.onNodeWithText("Open P&L").assertDoesNotExist()
        rule.onNodeWithText("Vimana is locked").assertIsDisplayed()
        rule.waitForIdle()
        assertEquals("asks once by itself", 1, asked)
        rule.onNodeWithText("Unlock").performClick()
        assertEquals(2, asked)
        rule.runOnIdle { lock.unlock() }
        rule.onNodeWithText("Open P&L").assertIsDisplayed()
    }

    @Test fun nothingPrivateIsDrawnBeforeTheSettingIsRead() {
        gate(enabled = null)
        rule.onNodeWithText("Open P&L").assertDoesNotExist()
        rule.onNodeWithText("Vimana is locked").assertDoesNotExist()
    }

    @Test fun switchedOffOpensStraightAway() {
        gate(enabled = false)
        rule.onNodeWithText("Open P&L").assertIsDisplayed()
    }

    @Test fun removingThePhonesScreenLockDoesNotShutTheOwnerOut() {
        gate(enabled = true, screenLock = false)
        rule.onNodeWithText("Open P&L").assertIsDisplayed()
    }

    @Test fun lockingKeepsWhatWasOnScreen() {
        lock.unlock()
        rule.setContent {
            VimanaTheme(ThemeMode.DARK) {
                LockGate(true, lock, { true }, null, {}) {
                    var n by rememberSaveable { mutableIntStateOf(0) }
                    Button({ n++ }) { Text("Count $n") }
                }
            }
        }
        rule.onNodeWithText("Count 0").performClick()
        rule.runOnIdle { lock.onLeave(); now += AppLock.GRACE_MS; lock.onReturn() }
        rule.onNodeWithText("Count 1").assertDoesNotExist()
        rule.runOnIdle { lock.unlock() }
        rule.onNodeWithText("Count 1").assertIsDisplayed()
    }

    @Test fun offByDefaultAndRemembered() = runTest {
        val s = SettingsRepository(ApplicationProvider.getApplicationContext())
        assertFalse(s.settings.first().appLock)
        try {
            s.setAppLock(true)
            assertTrue(s.settings.first().appLock)
        } finally { s.setAppLock(false) }
    }

    @Test fun knowsWhetherThePhoneHasAScreenLock() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
        keyguard.setIsDeviceSecure(false)
        assertFalse(deviceHasScreenLock(app))
        keyguard.setIsDeviceSecure(true)
        assertTrue(deviceHasScreenLock(app))
    }
}
