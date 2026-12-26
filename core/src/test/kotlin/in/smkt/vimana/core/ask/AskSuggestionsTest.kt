package `in`.smkt.vimana.core.ask

import `in`.smkt.vimana.core.ask.AskSuggestions.FALL_5
import `in`.smkt.vimana.core.ask.AskSuggestions.OPEN_PNL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AskSuggestionsTest {
    private val all = AskFacts(hasPositions = true, hasHedge = true, lossLeft = true, hasPlans = true, hasChain = true)

    @Test fun startersNeverOfferQuestionsAboutDataYouDoNotHave() {
        val s = AskSuggestions.starters(AskFacts())
        assertTrue(s.none { AskEngine.needsPrivateData(AskEngine.topicsFor(it, AskMode.STANDARD)) }, "$s")
        assertFalse(AskSuggestions.CHAIN in s)
        assertEquals(listOf(OPEN_PNL, AskSuggestions.EXIT), AskSuggestions.starters(all).take(2))
        assertTrue(AskSuggestions.starters(all).size <= AskSuggestions.MAX)
    }

    @Test fun everySuggestionIsRoutedToATopic() {
        val starters = AskSuggestions.starters(all)
        val every = (starters + starters.flatMap { AskSuggestions.followUps(it, emptyList(), all) }).distinct()
        assertTrue(every.size >= 10, "$every")
        every.forEach { q -> assertTrue(AskEngine.topicsFor(q, AskMode.STANDARD).isNotEmpty(), "no topic for: $q") }
    }

    @Test fun followUpsComeFromTheLastQuestionAndSkipWhatWasAsked() {
        val f = AskSuggestions.followUps("What is my open P&L?", listOf(AskSuggestions.BREAKEVEN), all)
        assertFalse(AskSuggestions.BREAKEVEN in f)
        assertFalse(OPEN_PNL in f)
        assertTrue(FALL_5 in f && AskSuggestions.HEDGE in f, "$f")
    }

    @Test fun followUpsAboutYourDataNeedThatData() {
        val f = AskSuggestions.followUps("What if HAL falls 10%?", emptyList(), AskFacts())
        assertTrue(f.none { AskEngine.needsPrivateData(AskEngine.topicsFor(it, AskMode.STANDARD)) }, "$f")
        assertTrue(f.isNotEmpty())
    }

    @Test fun `questions about the open screen come first and never about data you do not have`() {
        assertEquals(AskSuggestions.OUTLOOK, AskSuggestions.starters(all, AskPage.MARKET).first())
        assertEquals(OPEN_PNL, AskSuggestions.starters(all, AskPage.POSITION).first())
        assertEquals(AskSuggestions.starters(all), AskSuggestions.starters(all, AskPage.OTHER))
        val none = AskPage.entries.flatMap { AskSuggestions.starters(AskFacts(), it) }
        assertTrue(none.none { it in listOf(OPEN_PNL, AskSuggestions.EXIT, AskSuggestions.HEDGE, AskSuggestions.RECOVERY, AskSuggestions.PLANS, AskSuggestions.CHAIN) })
        AskPage.entries.forEach { p ->
            val s = AskSuggestions.starters(all, p)
            assertEquals(s.distinct(), s)
            assertTrue(s.size <= AskSuggestions.MAX)
        }
    }
}
