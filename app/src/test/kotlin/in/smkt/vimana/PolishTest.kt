package `in`.smkt.vimana

import android.app.Application
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import `in`.smkt.vimana.data.db.VimanaDatabase
import `in`.smkt.vimana.data.settings.ThemeMode
import `in`.smkt.vimana.ui.VimanaUi
import `in`.smkt.vimana.ui.common.ErrorText
import `in`.smkt.vimana.ui.theme.VimanaTheme
import `in`.smkt.vimana.ui.vimanaViewModelFactory
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Step 7 polish: tablet navigation rail and announced error messages. */
@RunWith(RobolectricTestRunner::class)
class PolishTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private var db: VimanaDatabase? = null
    /**
     * Destroys the activity, lets the work it started finish, then closes the database. Work still running from the
     * destroyed screen (a cancelled flow mid-query on Dispatchers.Default, "mark all read" on leaving Alerts) used to hit
     * a closed or reset database and fail the next test (seen in 1.9.1 and 1.12.1).
     */
    @After fun tearDown() {
        rule.activityRule.scenario.close()
        settleAfterScreenClosed()
        db?.close()
    }

    private fun showApp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val d = Room.inMemoryDatabaseBuilder(app, VimanaDatabase::class.java).build().also { db = it }
        val container = AppContainer(app) { d }
        rule.setContent { VimanaTheme(ThemeMode.DARK) { VimanaUi(vimanaViewModelFactory(container)) } }
        rule.waitForIdle()
    }

    @Config(qualifiers = "w840dp-h1200dp")
    @Test fun tabletShowsNavigationRail() {
        showApp()
        rule.onNodeWithTag("tab_rail").assertIsDisplayed()
        rule.onNodeWithText("Market").assertIsDisplayed()
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test fun phoneKeepsBottomBar() {
        showApp()
        assertTrue(rule.onAllNodesWithTag("tab_rail").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Market").assertIsDisplayed()
    }

    @Test fun errorTextIsAPoliteLiveRegion() {
        rule.setContent { VimanaTheme(ThemeMode.DARK) { ErrorText("Stop must be below entry") } }
        rule.onNodeWithText("Stop must be below entry")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }
}
