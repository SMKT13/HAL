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
import `in`.smkt.vimana.ui.portfolio.TrendTone
import `in`.smkt.vimana.ui.portfolio.TrendView
import `in`.smkt.vimana.ui.portfolio.trendTone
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
        assertEquals("never \"no position\" with options open", Exposure.UNKNOWN to true, TrendView.exposure(null, true, 0))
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

    @Test fun aShortInADowntrendIsNotEndorsed() {
        val s = TrendSignal.of(bars(down), Exposure.SHORT)!!
        assertEquals("Trend is down, but this rule was never tested for shorts", TrendView.headline(s))
    }

    @Test fun sizingLineShowsSharesAndWhatOneLotRisks() {
        // ATR 6, so 18 rupees a share. ₹10 lakh at 1% = ₹10,000 → 555 shares, but at 5,595 the capital covers only 178.
        val s = TrendSignal.of(bars(up), Exposure.FLAT)!!
        val sizing = `in`.smkt.vimana.ui.portfolio.Sizing(1_000_000.0, 1.0, 150)
        rule.setContent { MaterialTheme { Column { TrendCard(s, null, false, sizing) } } }
        rule.onNodeWithText("if HAL falls ₹18.00 (3 × ATR): about 178 shares. Limited so the position is not worth more", substring = true).assertExists()
        rule.onNodeWithText("One lot (150) risks ₹2,700, 0.3% of capital, so up to 1 lot fits.", substring = true).assertExists()
        rule.onNodeWithText("Change capital or risk").assertExists()
    }

    @Test fun withoutCapitalTheCardOffersToSetIt() {
        val s = TrendSignal.of(bars(down), Exposure.FLAT)!!
        rule.setContent { MaterialTheme { Column { TrendCard(s, null, false) } } }
        rule.onNodeWithText("Set your capital to size a trade").assertExists()
        assertEquals("No size while the trend is down: the rule has no long entry.",
            TrendView.size(s, null, capitalSet = true))
    }

    @Test fun theCardPointsToItsOwnPageForSizing() {
        val s = TrendSignal.of(bars(up), Exposure.LONG)!!
        rule.setContent { MaterialTheme { Column { TrendCard(s, 150.0, false, showSizing = false) } } }
        rule.onNodeWithText("Position size for this rule: Position, Size a new trade.").assertExists()
        assertTrue(rule.onAllNodesWithText("Set your capital to size a trade").fetchSemanticsNodes().isEmpty())
    }

    @Test fun sharesUseIndianGrouping() {
        val s = TrendSignal.of(bars(up), Exposure.FLAT)!!
        val r = `in`.smkt.vimana.core.strategy.RiskSize(1e9, 1.0, 1e7, 81.0, 123_456, false, null, null, null, null)
        val text = TrendView.size(s, r, capitalSet = true)!!
        assertTrue(text, text.contains("about 1,23,456 shares"))
    }

    @Test fun sizingSaysTheLossCanBeLargerThanPlanned() {
        val s = TrendSignal.of(bars(up), Exposure.FLAT)!!
        val text = TrendView.size(s, `in`.smkt.vimana.core.strategy.RiskSize.of(s, 1e6, 1.0, 150), capitalSet = true)!!
        assertTrue(text, text.contains("The loss can be larger") && text.contains("2.6 times the planned risk"))
        assertTrue(text, text.contains("any hedge are not counted"))
    }

    @Test fun onlyATestedSignalIsColouredGood() {
        fun tone(closes: List<Double>, e: Exposure, stale: Boolean = false) = trendTone(TrendSignal.of(bars(closes), e, stale)!!)
        assertEquals(TrendTone.GOOD, tone(up, Exposure.LONG))
        assertEquals(TrendTone.EXIT, tone(down, Exposure.LONG))
        assertEquals(TrendTone.CAUTION, tone(down, Exposure.SHORT))
        assertEquals(TrendTone.CAUTION, tone(up, Exposure.UNKNOWN))
        assertEquals(TrendTone.CAUTION, tone(up, Exposure.LONG, stale = true))
    }

    @Test fun oldPricesAreCalledOutOfDateWithTheirDate() {
        val b = bars(up) // ends 30 Apr 2026
        val fresh = `in`.smkt.vimana.ui.portfolio.trendOf(b, Exposure.LONG, LocalDate.of(2026, 5, 1), emptyMap())!!
        assertTrue(TrendView.headline(fresh).startsWith("Hold the long"))
        val old = `in`.smkt.vimana.ui.portfolio.trendOf(b, Exposure.LONG, LocalDate.of(2026, 5, 6), emptyMap())!!
        assertTrue(TrendView.headline(old), TrendView.headline(old).startsWith("Out of date: the last daily price is from 30 Apr"))
        assertEquals("No size: HAL's daily prices are out of date.", TrendView.size(old, null, capitalSet = true))
        rule.setContent { MaterialTheme { Column { `in`.smkt.vimana.ui.plan.TrendRow(old) {} } } }
        rule.onNodeWithText("Trend rule: out of date").assertExists()
        rule.onNodeWithText("the last daily price is from 30 Apr", substring = true).assertExists()
    }

    @Test fun theBackgroundBackupRunsOnlyWhenHalsDailyPricesAreMissing() {
        fun failed(vararg p: String) = `in`.smkt.vimana.data.upstox.RefreshResult(java.time.Instant.EPOCH, emptyList(), p.toSet())
        val hal = failed(`in`.smkt.vimana.data.upstox.RefreshResult.HAL_DAILY)
        assertTrue(hal.needsDailyBackup(includeSlow = false, stale = true))
        assertTrue(!hal.needsDailyBackup(includeSlow = false, stale = false))
        assertTrue(!failed("Signal daily").needsDailyBackup(includeSlow = false, stale = true))
        assertTrue(failed("Daily prices").needsDailyBackup(includeSlow = true, stale = false))
    }

    @Test fun theCardSaysTheRulesTimingIsNotProven() {
        val s = TrendSignal.of(bars(up), Exposure.LONG)!!
        rule.setContent { MaterialTheme { Column { TrendCard(s, 150.0, false) } } }
        rule.onNodeWithText("Its timing is not proven", substring = true).assertExists()
        assertTrue(rule.onAllNodesWithText("steadiest", substring = true).fetchSemanticsNodes().isEmpty())
    }
}
