package `in`.smkt.vimana

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import `in`.smkt.vimana.core.analysis.DayBar
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.core.strategy.TrendSignal.Exposure
import `in`.smkt.vimana.ui.portfolio.TrendCard
import `in`.smkt.vimana.ui.portfolio.TrendView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(qualifiers = "w320dp-h2400dp")
class TrendCardTest {
    @get:Rule val rule = createComposeRule()

    private val d0 = LocalDate.of(2026, 1, 1)
    private fun bars(closes: List<Double>) = closes.mapIndexed { i, c -> DayBar(d0.plusDays(i.toLong()), c, c + 1, c - 1, c, 1) }
    private val up = List(120) { 5000.0 + 5 * it }
    private val down = up + List(60) { 5595.0 - 10 * it }

    @Test fun exposureFallsBackToFuturesWhenAnOptionHasNoDelta() {
        assertEquals(Exposure.LONG to false, TrendView.exposure(150.0, true, 0))
        assertEquals(Exposure.SHORT to true, TrendView.exposure(null, true, -150))
        assertEquals(Exposure.FLAT to true, TrendView.exposure(null, true, 0))
        assertEquals(Exposure.FLAT to false, TrendView.exposure(null, false, 0))
    }

    @Test fun longInAnUptrendShowsHoldTheExitRuleAndRupeesToTheWarningLine() {
        val s = TrendSignal.of(bars(up), Exposure.LONG)!!
        rule.setContent { MaterialTheme { Column { TrendCard(s, 150.0, false) } } }
        rule.onNodeWithText("Hold the long: HAL's trend is up").assertExists()
        rule.onNodeWithText("Exit when the 20-day average closes below the 50-day.").assertExists()
        // Each true range is 6 (close +5 a day, ±1 range), so the line is 5595 − 18 = 5577 and 150 units lose 18 × 150 = ₹2,700.
        rule.onNodeWithText("₹5,577.00", substring = true).assertExists()
        rule.onNodeWithText("−₹2,700", substring = true).assertExists()
        rule.onNodeWithText("On stored HAL history", substring = true).assertExists()
    }

    @Test fun longInADowntrendSaysExitAndHowToReEnter() {
        val s = TrendSignal.of(bars(down), Exposure.LONG)!!
        rule.setContent { MaterialTheme { Column { TrendCard(s, 150.0, true) } } }
        rule.onNodeWithText("Exit signal: HAL's trend turned down").assertExists()
        rule.onNodeWithText("Re-enter long when the 20-day average closes back above the 50-day.").assertExists()
        rule.onNodeWithText("only futures and shares set the direction", substring = true).assertExists()
    }

    @Test fun flatInADowntrendWaits() {
        val s = TrendSignal.of(bars(down), Exposure.FLAT)!!
        assertTrue(TrendView.headline(s).startsWith("Wait"))
        assertTrue(TrendView.reason(s).contains("below the 50-day"))
    }

    @Test fun sizingLineShowsSharesAndWhatOneLotRisks() {
        // Close 5595, warning line 5577: 18 rupees a share. ₹10 lakh at 1% = ₹10,000 → 555 shares; a lot of 150 risks ₹2,700.
        val s = TrendSignal.of(bars(up), Exposure.FLAT)!!
        val sizing = `in`.smkt.vimana.ui.portfolio.Sizing(1_000_000.0, 1.0, 150)
        rule.setContent { MaterialTheme { Column { TrendCard(s, null, false, sizing) } } }
        rule.onNodeWithText("about 555 shares", substring = true).assertExists()
        rule.onNodeWithText("One lot (150) risks ₹2,700, 0.3% of capital, so up to 3 lots fits.", substring = true).assertExists()
        rule.onNodeWithText("Change capital or risk").assertExists()
    }

    @Test fun withoutCapitalTheCardOffersToSetIt() {
        val s = TrendSignal.of(bars(down), Exposure.FLAT)!!
        rule.setContent { MaterialTheme { Column { TrendCard(s, null, false) } } }
        rule.onNodeWithText("Set your capital to size a trade").assertExists()
        assertEquals("No size while the trend is down: the rule has no long entry.",
            TrendView.size(s, null, capitalSet = true))
    }

    @Test fun onPositionsTheCardPointsToRiskForSizing() {
        val s = TrendSignal.of(bars(up), Exposure.LONG)!!
        rule.setContent { MaterialTheme { Column { TrendCard(s, 150.0, false, showSizing = false) } } }
        rule.onNodeWithText("Position size for this rule: Risk, Size a trade.").assertExists()
        assertTrue(rule.onAllNodesWithText("Set your capital to size a trade").fetchSemanticsNodes().isEmpty())
    }

    @Test fun sharesUseIndianGrouping() {
        val s = TrendSignal.of(bars(up), Exposure.FLAT)!!
        val r = `in`.smkt.vimana.core.strategy.RiskSize(1e9, 1.0, 1e7, 100.0, 81.0, 123_456, null, null, null, null)
        val text = TrendView.size(s, r, capitalSet = true)!!
        assertTrue(text, text.contains("about 1,23,456 shares"))
    }
}
