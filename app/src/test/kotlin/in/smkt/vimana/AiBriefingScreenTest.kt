package `in`.smkt.vimana

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import `in`.smkt.vimana.core.ai.AiBriefingEncoder
import `in`.smkt.vimana.core.ai.AiBriefingParser
import `in`.smkt.vimana.core.ai.BriefingKind
import `in`.smkt.vimana.core.ai.Grounding
import `in`.smkt.vimana.core.ai.ParsedBriefing
import `in`.smkt.vimana.data.ask.ShareChoice
import `in`.smkt.vimana.data.db.AiBriefingEntity
import `in`.smkt.vimana.ui.signals.AiBriefingCard
import `in`.smkt.vimana.ui.signals.AiBriefingItem
import `in`.smkt.vimana.ui.signals.AiBriefingUi
import `in`.smkt.vimana.ui.signals.defaultKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(qualifiers = "w411dp-h2400dp")
class AiBriefingScreenTest {
    @get:Rule val rule = createComposeRule()

    private val json = """{"headline":"Above pivot","stance":"BULLISH","conviction":"HIGH","summary":"Holding above EMA20.","keyLevels":[],
        "legAudit":[],"riskFlags":["Results on Friday"],"futuresPlan":{"side":"LONG","entryLow":5070,"entryHigh":5090,"stop":5040,
        "target1":5150,"target2":5200,"invalidation":"Close below 5,040"},"optionsPlan":null,"actionPlan":[]}"""

    private fun item(sentFutures: Long?): AiBriefingItem {
        val b = (AiBriefingParser.parse(json, BriefingKind.PRE_MARKET, Grounding.SAVED) as ParsedBriefing.Ok).briefing
        return AiBriefingItem(AiBriefingEntity(1, 0, "PRE_MARKET", 0, "gemini-test", AiBriefingEncoder.encode(b), false, null, sentFutures), b)
    }

    @Test fun showsCheckedPlanWithReward2RiskAndSends() {
        var sent: Pair<Long, Boolean>? = null
        rule.setContent {
            MaterialTheme { AiBriefingCard(AiBriefingUi(listOf(item(null)), false, null, null, { _, _, _ -> }, {}) { i, o -> sent = i.row.id to o }) }
        }
        rule.onNodeWithText("Above pivot").assertIsDisplayed()
        rule.onNodeWithText("1 : 2.20").assertIsDisplayed() // (5200 − 5090) ÷ (5090 − 5040)
        rule.onNodeWithText("Send to Trade Tracker").performClick()
        assertEquals(1L to false, sent)
    }

    @Test fun sentPlanCannotBeSentAgain() {
        rule.setContent { MaterialTheme { AiBriefingCard(AiBriefingUi(listOf(item(7)), false, null, null, { _, _, _ -> }, {}) { _, _ -> }) } }
        rule.onNodeWithText("Sent to Trade Tracker").assertIsNotEnabled()
    }

    @Test fun consentDialogOffersShareOnceOrWithout() {
        var choice: ShareChoice? = null
        rule.setContent {
            MaterialTheme {
                AiBriefingCard(AiBriefingUi(emptyList(), false, null, BriefingKind.LIVE_CHECK to "", { _, _, c -> choice = c }, {}) { _, _ -> })
            }
        }
        rule.onNodeWithText("Without positions").performClick()
        assertEquals(ShareChoice.WITHOUT_PORTFOLIO, choice)
        assertEquals(1, rule.onAllNodesWithText("Share once").fetchSemanticsNodes().size)
    }

    @Test fun defaultBriefingFollowsTheSession() {
        assertEquals(BriefingKind.PRE_MARKET, defaultKind(LocalTime.of(8, 30)))
        assertEquals(BriefingKind.LIVE_CHECK, defaultKind(LocalTime.of(11, 0)))
        assertEquals(BriefingKind.LIVE_CHECK, defaultKind(LocalTime.of(15, 44)))
        assertEquals(BriefingKind.POST_MARKET, defaultKind(LocalTime.of(15, 45)))
    }
}
