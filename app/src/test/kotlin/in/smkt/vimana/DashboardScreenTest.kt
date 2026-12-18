package `in`.smkt.vimana

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import `in`.smkt.vimana.core.signals.DashboardFilter
import `in`.smkt.vimana.core.signals.Period
import `in`.smkt.vimana.ui.signals.CompareCard
import `in`.smkt.vimana.ui.signals.DashboardCard
import `in`.smkt.vimana.ui.signals.DashboardUi
import `in`.smkt.vimana.ui.signals.LabCard
import `in`.smkt.vimana.ui.signals.LabUi
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(qualifiers = "w411dp-h2400dp")
class DashboardScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun dashboardShowsFormulaOnTapAndChangesFilter() {
        var picked: DashboardFilter? = null
        rule.setContent {
            MaterialTheme { DashboardCard(emptyList(), DashboardUi(DashboardFilter(), { picked = it }, LocalDate.of(2026, 12, 12)), emptyMap()) }
        }
        // "Win rate" is also a summary tile; the row that shows its formula is the one you can tap.
        rule.onNode(hasText("Win rate") and hasClickAction()).performClick()
        rule.onNodeWithText("Wins ÷ closed = 0 ÷ 0", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Live (paper)").performClick()
        assertEquals(`in`.smkt.vimana.core.signals.SignalSource.LIVE, picked?.source)
    }

    @Test fun compareAndLabLabels() {
        var ran: Period? = null
        rule.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CompareCard(emptyList(), DashboardUi(DashboardFilter(), {}, LocalDate.of(2026, 12, 12)))
                    LabCard(LabUi(null, false) { p, _ -> ran = p })
                }
            }
        }
        rule.onNodeWithText("Pre vs live vs post").assertIsDisplayed()
        rule.onNodeWithText("1Y").performScrollTo().performClick()
        rule.onNodeWithText("Spot proxy", substring = true).assertExists()
        rule.onNodeWithText("Run 1Y").performScrollTo().performClick()
        assertEquals(Period.Y1, ran)
    }

    @Test fun labCustomRangeShowsInlineErrorAndPassesDates() {
        var asked: Triple<String, String, `in`.smkt.vimana.core.signals.LabInterval>? = null
        rule.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    LabCard(LabUi(null, false, "Start date is after the end date.", { f, t, i -> asked = Triple(f, t, i) }) { _, _ -> })
                }
            }
        }
        rule.onNodeWithText("Custom").performScrollTo().performClick()
        rule.onNodeWithText("30 min").performScrollTo().performClick()
        rule.onNodeWithText("From (YYYY-MM-DD)").performScrollTo().performTextInput("2026-12-05")
        rule.onNodeWithText("To (YYYY-MM-DD)").performScrollTo().performTextInput("2026-12-01")
        rule.onNodeWithText("Start date is after the end date.").assertExists()
        rule.onNodeWithText("Run custom range").performScrollTo().performClick()
        assertEquals(Triple("2026-12-05", "2026-12-01", `in`.smkt.vimana.core.signals.LabInterval.M30), asked)
    }
}
