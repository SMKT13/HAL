package `in`.smkt.vimana

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import `in`.smkt.vimana.core.analysis.DayBar
import `in`.smkt.vimana.core.ask.Topic
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.ask.AskContext
import `in`.smkt.vimana.ui.plan.TodayTrendCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(qualifiers = "w320dp-h900dp")
class AskTrendTest {
    @get:Rule val rule = createComposeRule()
    private val d0 = LocalDate.of(2026, 1, 1)
    private val down = (List(100) { 100.0 + it } + List(60) { 199.0 - 2 * it })
        .mapIndexed { i, c -> DayBar(d0.plusDays(i.toLong()), c, c + 1, c - 1, c, 1) }

    @Test fun askGetsTheCardsWordsAndNoPositionMeansFlat() {
        val s = AskContext.trend(down, null)!!
        assertEquals(Topic.TREND, s.topic)
        // 1.12.1: with the portfolio not loaded the direction is unknown, so Ask must not claim there is no position.
        assertEquals("Your HAL book: not loaded yet; the signal below is for no position", s.lines.first())
        assertTrue(s.lines.any { it == "Signal: Wait: HAL's trend is down, no long re-entry yet" })
        assertTrue(s.lines.any { it.startsWith("Re-enter long when") })
        assertNull(AskContext.trend(null, null))
        assertNull("too few closes", AskContext.trend(down.take(50), null))
    }

    @Test fun todayShowsTheSignalAndOpensPortfolio() {
        var opened = false
        val s = TrendSignal.of(down, TrendSignal.Exposure.LONG)!!
        rule.setContent { MaterialTheme { Column { TodayTrendCard(s) { opened = true } } } }
        rule.onNodeWithText("Exit signal: HAL's trend turned down").assertExists()
        rule.onNodeWithText("Exit").assertExists()
        rule.onNodeWithText("Open in Portfolio ›").performClick()
        assertTrue(opened)
    }
}
