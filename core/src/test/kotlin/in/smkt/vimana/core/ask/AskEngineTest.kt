package `in`.smkt.vimana.core.ask

import kotlin.test.*

class AskEngineTest {
    @Test fun routesQuestions() {
        assertEquals(setOf(Topic.TECHNICALS), AskEngine.topicsFor("What is the RSI?", AskMode.STANDARD))
        assertTrue(Topic.HEDGE in AskEngine.topicsFor("What is my break-even with the hedge?", AskMode.STANDARD))
        assertTrue(Topic.DERIVATIVES in AskEngine.topicsFor("PCR and OI build-up?", AskMode.STANDARD))
        assertEquals(setOf(Topic.PRICE, Topic.ASSESSMENT), AskEngine.topicsFor("hello", AskMode.STANDARD))
        assertEquals(Topic.entries.toSet(), AskEngine.topicsFor("x", AskMode.DEEP_RESEARCH))
    }

    @Test fun historyQuestionsRouteToPriceHistoryAndStayPublic() {
        assertTrue(Topic.HISTORY in AskEngine.topicsFor("What is HAL's deepest drawdown in its history?", AskMode.STANDARD))
        assertTrue(Topic.HISTORY in AskEngine.topicsFor("What is HAL's beta and correlation to Nifty?", AskMode.STANDARD))
        assertFalse(AskEngine.needsPrivateData(AskEngine.topicsFor(AskSuggestions.FALLS, AskMode.STANDARD)))
        assertFalse(Topic.HISTORY in AskEngine.topicsFor("What is the RSI?", AskMode.STANDARD))
    }

    @Test fun shortKeywordsMatchWholeWords() {
        assertFalse(Topic.DERIVATIVES in AskEngine.topicsFor("Tell me about the business", AskMode.STANDARD), "'oi' inside a word must not match")
        assertFalse(Topic.PLANS in AskEngine.topicsFor("Is it a slow day", AskMode.STANDARD))
    }

    @Test fun privacyFlag() {
        assertTrue(AskEngine.needsPrivateData(AskEngine.topicsFor("my P&L", AskMode.STANDARD)))
        assertFalse(AskEngine.needsPrivateData(AskEngine.topicsFor("RSI", AskMode.STANDARD)))
    }

    @Test fun localAnswerNeverInventsMissingData() {
        val a = AskEngine.localAnswer("RSI and price", AskMode.STANDARD, mapOf(Topic.PRICE to Section(Topic.PRICE, listOf("HAL spot ₹4,805.20"), "Upstox, 11 Dec 10:15")))
        assertContains(a, "HAL spot ₹4,805.20")
        assertContains(a, "Upstox, 11 Dec 10:15")
        assertContains(a, "Technicals**\n- Not available")
    }

    @Test fun externalPromptContainsOnlyGivenSections() {
        val p = AskEngine.externalPrompt("Outlook?", AskMode.STANDARD, listOf(Section(Topic.PRICE, listOf("HAL spot ₹4,805.20"))))
        assertContains(p, "HAL spot ₹4,805.20")
        assertFalse("portfolio" in p.lowercase())
        assertTrue(p.endsWith("QUESTION: Outlook?"))
    }

    /** Review 2026-12-31: "%" was a keyword that could never match. Only a signed move is a what-if; "up 2% today" asks for the price. */
    @Test fun aSignedPercentageIsAStressQuestion() {
        for (q in listOf("What happens at -10%?", "My P&L at +5 %", "P&L at \u22127.5%")) assertTrue(Topic.STRESS in AskEngine.topicsFor(q, AskMode.STANDARD), q)
        assertFalse(Topic.STRESS in AskEngine.topicsFor("Is HAL up 2% today?", AskMode.STANDARD))
    }

    @Test fun exitAndReEntryQuestionsReachThePrivateTrendTopic() {
        listOf("Should I exit HAL now?", "When to re-enter HAL?", "How many shares should I buy for my position size?").forEach { q ->
            kotlin.test.assertTrue(Topic.TREND in AskEngine.topicsFor(q, AskMode.STANDARD), q)
        }
        kotlin.test.assertTrue(Topic.TREND.private, "it says which way you hold, so it needs consent before Gemini")
    }
}
