package `in`.smkt.vimana

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.analysis.PriceHistory
import `in`.smkt.vimana.core.analysis.EventStudy
import `in`.smkt.vimana.ui.signals.PastDaysCard
import `in`.smkt.vimana.core.analysis.VersusIndex
import `in`.smkt.vimana.core.analysis.WindowMoves
import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.ui.analysis.HistoryCard
import `in`.smkt.vimana.ui.plan.PaceRealityRows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(qualifiers = "w411dp-h2400dp")
class HistoryPaceScreenTest {
    @get:Rule val rule = createComposeRule()

    /** 300 weekdays from 2 Jan 2024: up to 200, down 25% to 150, and not back yet. */
    private val history: PriceHistory = run {
        val days = generateSequence(LocalDate.of(2024, 1, 2)) { it.plusDays(1) }.filter { it.dayOfWeek.value <= 5 }.take(300).toList()
        val closes = days.indices.map { i -> if (i < 150) 100.0 + i * 100.0 / 149 else 200.0 - (i - 149) * 50.0 / 150 }
        PriceHistory.of(days.zip(closes) { d, c -> Candle(d.atStartOfDay(IST).toInstant(), c, c, c, c, 1) }, IST)!!
    }

    @Test fun historyCardShowsTheOpenFallAndYears() {
        rule.setContent { MaterialTheme { Column { HistoryCard(history) } } }
        rule.onNodeWithText("Deepest fall").assertExists()
        rule.onNodeWithText("Not yet").assertExists()
        rule.onNodeWithText("2025*").assertExists()
        rule.onNodeWithText("Monthly returns").assertExists()
    }

    @Test fun niftyTableShowsBetaAndDownDays() {
        val nifty = history.bars.mapIndexed { i, b -> b.copy(close = 20_000.0 + (i % 5) * 300.0) }
        val vs = VersusIndex.of(history.bars, nifty)!!
        rule.setContent { MaterialTheme { Column { HistoryCard(history, vs) } } }
        rule.onNodeWithText("Against Nifty 50").assertExists()
        rule.onNodeWithText("LAST YEAR").assertExists()
        rule.onNodeWithText("Beta").assertExists()
        rule.onAllNodesWithText("${vs.all.indexDownDays} days").onFirst().assertExists()
        rule.onNodeWithText("so a Nifty hedge covers market falls", substring = true).assertExists()
    }

    @Test fun pastDaysCardShowsHitRatesAndFlagsTheLastDay() {
        // Day 280 has ten times the volume and the price is lower ten sessions later; the last day also spikes.
        val bars = history.bars.mapIndexed { i, b -> if (i == 280 || i == history.bars.lastIndex) b.copy(volume = 10) else b }
        val e = EventStudy.of(bars)
        rule.setContent { MaterialTheme { Column { PastDaysCard(e) } } }
        rule.onNodeWithText("Heavy volume").assertExists()
        rule.onNodeWithText("1 day. 10 sessions later HAL was higher 0% of the time", substring = true).assertExists()
        rule.onNodeWithText("Last day").assertExists()
        rule.onNodeWithText("Ideas stay paper-only", substring = true).assertExists()
    }

    @Test fun historyCardUsesTheMovesItIsGiven() {
        // Review finding (1.8.0): the card worked out typical moves again on its own; Market now passes the shared ones.
        val given = MoveRanges(150.0, 4.0, -3.0, WindowMoves(1, listOf(9.9)), WindowMoves(21, listOf(12.3)))
        rule.setContent { MaterialTheme { Column { HistoryCard(history, null, given) } } }
        rule.onNodeWithText("±9.9%").assertExists()
        rule.onNodeWithText("±12.3%").assertExists()
    }

    @Test fun historyCardWithoutEnoughDataSaysWhy() {
        rule.setContent { MaterialTheme { Column { HistoryCard(null) } } }
        rule.onNodeWithText("Needs about a year of daily prices", substring = true).assertExists()
    }

    private val moves = MoveRanges(5000.0, null, null, WindowMoves(1, listOf(0.5, 1.0, 1.5, 2.0, 3.0)), WindowMoves(21, listOf(5.0, 10.0, 20.0, 45.0)))

    @Test fun paceIsShownAsTheMoveItNeedsWithOneLot() {
        rule.setContent { MaterialTheme { Column { PaceRealityRows(Paise.ofRupees(15_000L), Paise.ofRupees(315_000L), 150, moves) } } }
        rule.onNodeWithText("Is this pace realistic?").assertExists()
        rule.onNodeWithText("100-point move (2.0%)", substring = true).assertExists()
        rule.onNodeWithText("40% of days", substring = true).assertExists()
        rule.onNodeWithText("With 1 lot (150 shares)", substring = true).assertExists()
    }

    @Test fun paceWithoutALotSizeSaysWhatIsMissing() {
        rule.setContent { MaterialTheme { Column { PaceRealityRows(Paise.ofRupees(15_000L), Paise.ofRupees(315_000L), null, moves) } } }
        rule.onNodeWithText("Needs the HAL lot size", substring = true).assertExists()
    }
}
