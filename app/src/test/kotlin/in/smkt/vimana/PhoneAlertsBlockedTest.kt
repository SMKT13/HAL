package `in`.smkt.vimana

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.data.AlertBlock
import `in`.smkt.vimana.data.AlertRepository
import `in`.smkt.vimana.data.PhoneAlerts
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.VimanaUi
import `in`.smkt.vimana.ui.common.ALERTS_BLOCKED_TITLE
import `in`.smkt.vimana.ui.common.OPEN_ALERT_SETTINGS
import `in`.smkt.vimana.ui.theme.VimanaTheme
import `in`.smkt.vimana.ui.vimanaViewModelFactory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The app says so when Android drops its phone alerts (Android skills check, 2026-12-26). */
@RunWith(RobolectricTestRunner::class)
class PhoneAlertsBlockedTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var app: Application
    private lateinit var db: VimanaDatabase
    private lateinit var container: AppContainer
    private val manager get() = app.getSystemService(NotificationManager::class.java)

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        db = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).build()
        container = AppContainer(app) { db }
        runBlocking { container.settings.setPhoneAlerts(true) }
    }

    @After fun tearDown() {
        rule.activityRule.scenario.close()
        settleAfterScreenClosed()
        runBlocking { container.settings.setPhoneAlerts(true) }
        db.close()
    }

    private fun open() {
        rule.setContent { VimanaTheme(ThemeMode.DARK) { VimanaUi(vimanaViewModelFactory(container)) } }
        rule.waitUntil(WAIT) { rule.onAllNodesWithText("Still to recover").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun allow() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    @Test fun todayWarnsAndOpensAndroidsNotificationSettings() {
        open()
        rule.waitUntil(WAIT) { rule.onAllNodesWithText(ALERTS_BLOCKED_TITLE).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(OPEN_ALERT_SETTINGS).performClick()
        val intent = shadowOf(rule.activity).nextStartedActivity
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(app.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test fun theWarningGoesOnceYouComeBackHavingAllowedThem() {
        open()
        rule.waitUntil(WAIT) { rule.onAllNodesWithText(ALERTS_BLOCKED_TITLE).fetchSemanticsNodes().isNotEmpty() }
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        allow()
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitUntil(WAIT) { rule.onAllNodesWithText(ALERTS_BLOCKED_TITLE).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun noWarningWhenYouSwitchedPhoneAlertsOff() {
        runBlocking { container.settings.setPhoneAlerts(false) }
        open()
        rule.waitForIdle()
        rule.onAllNodesWithText(ALERTS_BLOCKED_TITLE).assertCountEquals(0)
    }

    @Test fun settingsSaysSoUnderTheSwitch() {
        open()
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitUntil(WAIT) { rule.onAllNodesWithText("Your rules").fetchSemanticsNodes().isNotEmpty() }
        // The list says so already, and the page under it says what to do.
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Blocked"))
        rule.onNodeWithText("Alerts and widget").performClick()
        rule.waitUntil(WAIT) { rule.onAllNodesWithText("Phone notifications").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Android is blocking", substring = true))
        rule.onNode(hasText("Android is blocking", substring = true)).assertExists()
    }

    @Test fun blockIsTheAppTheCategoryOrNothing() {
        assertEquals(AlertBlock.APP, PhoneAlerts.block(app))
        allow()
        assertNull(PhoneAlerts.block(app))
        shadowOf(manager).setNotificationsEnabled(false)
        assertEquals(AlertBlock.APP, PhoneAlerts.block(app))
        shadowOf(manager).setNotificationsEnabled(true)
        manager.createNotificationChannel(NotificationChannel(AlertRepository.CHANNEL, "Trade plan alerts", NotificationManager.IMPORTANCE_NONE))
        assertEquals(AlertBlock.CHANNEL, PhoneAlerts.block(app))
    }

    private companion object { const val WAIT = 15_000L }
}
