package `in`.smkt.vimana

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import `in`.smkt.vimana.core.fundamentals.Peers
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.data.PeersData
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.FundamentalEntity
import `in`.smkt.vimana.data.db.PeerRatioEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.analysis.FinancialsCard
import `in`.smkt.vimana.ui.analysis.PeersCard
import `in`.smkt.vimana.ui.analysis.ShareholdingCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(qualifiers = "w411dp-h2400dp")
class PeersFinancialsScreenTest {
    @get:Rule val rule = createComposeRule()
    private val today = LocalDate.of(2026, 12, 13)

    private val view = PeersData.build(
        quotes = listOf(
            QuoteEntity(MarketKeys.SPOT, 550_000, 500_000, null, null, null, "Upstox", 1),
            QuoteEntity(MarketKeys.peerKey("BEL"), 40_000, 40_400, null, null, null, "Upstox", 2),
        ),
        ratios = listOf(PeerRatioEntity("BEL", "P/E", 50.0, "Upstox", 3)),
        fund = listOf(FundamentalEntity("P/E", "Latest", 35.0, "×", "Upstox", 0), FundamentalEntity("ROE", "Latest", 26.0, "%", "Upstox", 0)),
        daily = mapOf(MarketKeys.SPOT to listOf(
            CandleEntity(MarketKeys.SPOT, "1d", today.minusDays(366).atStartOfDay(`in`.smkt.vimana.data.IST).toInstant().toEpochMilli(),
                4400.0, 4400.0, 4400.0, 4400.0, 1, null, "Upstox", 0),
        )),
        today = today,
    )

    @Test fun peersTableUsesOnlyStoredValues() {
        val hal = view.rows.single { it.isHal }
        assertEquals(10.0, hal.dayPct!!, 1e-9)
        assertEquals(25.0, hal.yearPct!!, 1e-9)
        assertEquals(35.0, hal.pe)
        assertNull(hal.marketCapCr)
        val bel = view.rows.single { it.symbol == "BEL" }
        assertEquals(-0.990, bel.dayPct!!, 1e-3)
        assertNull(bel.roe)
        assertEquals(Peers.SYMBOLS.size, view.rows.size)
        assertEquals(3L, view.asOfMillis)
    }

    @Test fun sortStateIsAnnouncedAndUnavailableShown() {
        rule.setContent { MaterialTheme { PeersCard(view) } }
        fun state(s: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, s)
        rule.onNodeWithText("1Y % ↓").assert(state("Sorted descending"))
        rule.onNodeWithText("P/E").performScrollTo().performClick()
        rule.onNodeWithText("P/E ↓").assert(state("Sorted descending")).performScrollTo().performClick()
        rule.onNodeWithText("P/E ↑").assert(state("Sorted ascending"))
        rule.onNodeWithText("1Y %").assert(state("Not sorted"))
        assert(rule.onAllNodesWithText("Unavailable").fetchSemanticsNodes().size >= Peers.SYMBOLS.size) // market cap column at least
    }

    @Test fun financialsAndShareholdingCards() {
        val f = listOf(
            FundamentalEntity("Revenue (₹ cr, quarterly)", "2026-09", 5000.0, "", "Upstox", 0),
            FundamentalEntity("Operating profit (₹ cr, quarterly)", "2026-09", 1250.0, "", "Upstox", 0),
            FundamentalEntity("Shareholding: Promoters (%)", "2026-09", 71.64, "%", "Upstox", 0),
        )
        rule.setContent { MaterialTheme { Column { FinancialsCard(f); ShareholdingCard(f) } } }
        rule.onNodeWithText("Revenue, Sep 26").assertExistsAndText("₹5,000 cr")
        rule.onNodeWithText("Operating margin").performClick()
        // The tapped table row is marked selected and shows the latest period's figure in the table's own format.
        rule.onNode(
            androidx.compose.ui.test.hasText("Operating margin") and androidx.compose.ui.test.isSelected() and androidx.compose.ui.test.hasText("25.0%"),
        ).assertExists()
        rule.onNodeWithText("Operating margin, Sep 26").assertExistsAndText("25.0%")
        rule.onNodeWithText("EPS (basic)").performClick()
        rule.onNodeWithText("EPS is reported annually only. Choose Annual.").assertExists()
        rule.onNodeWithText("71.64%").assertExists()
        rule.onNodeWithText("Order book").assertExists()
    }

    /** The labelled row itself must carry [value]; the same figure can also sit in the financials table. */
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsAndText(value: String) {
        assertExists()
        assert(androidx.compose.ui.test.hasText(value))
    }
}
