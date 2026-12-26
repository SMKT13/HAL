package `in`.smkt.vimana.core.ask

/** What the app holds right now, used only to choose which questions to suggest. */
data class AskFacts(
    val hasPositions: Boolean = false,
    val hasHedge: Boolean = false,
    val lossLeft: Boolean = false,
    val hasPlans: Boolean = false,
    val hasChain: Boolean = false,
)

/** The screen Ask was opened from, so the first suggestions are about what you were looking at. */
enum class AskPage { TODAY, POSITION, MARKET, JOURNAL, OTHER }

/**
 * Suggested questions for Ask. Every suggestion is worded so [AskEngine.topicsFor] finds the topic it is about,
 * so a tap is answered from the same data as a typed question. Questions about your own data are only offered
 * when that data exists.
 */
object AskSuggestions {
    const val MAX = 6

    /** Questions about [page] first, then the general ones. */
    fun starters(f: AskFacts, page: AskPage): List<String> =
        (about[page].orEmpty().filter { ownData(it, f) } + starters(f)).distinct().take(MAX)

    fun starters(f: AskFacts): List<String> = buildList {
        if (f.hasPositions) { add(OPEN_PNL); add(EXIT) }
        if (f.hasHedge) add(HEDGE)
        if (f.lossLeft) add(RECOVERY)
        if (f.hasPlans) add(PLANS)
        add(PRICE)
        add(TECHNICALS)
        if (f.hasChain) add(CHAIN)
        add(OUTLOOK)
        add(NEWS)
    }.take(MAX)

    /** Next questions after [lastQuestion], skipping any already asked in this chat. */
    fun followUps(lastQuestion: String, asked: Collection<String>, f: AskFacts): List<String> {
        val topics = AskEngine.topicsFor(lastQuestion, AskMode.STANDARD)
        val seen = (asked + lastQuestion).map { it.trim().lowercase() }.toSet()
        return topics.flatMap { next[it].orEmpty() }
            .filter { q -> ownData(q, f) && q.lowercase() !in seen }
            .distinct()
            .ifEmpty { starters(f).filter { it.lowercase() !in seen } }
            .take(MAX)
    }

    private fun ownData(q: String, f: AskFacts) = when (q) {
        OPEN_PNL, FALL_5, FALL_10, RISE_5, BREAKEVEN, EXIT -> f.hasPositions
        HEDGE -> f.hasHedge
        RECOVERY -> f.lossLeft
        PLANS -> f.hasPlans
        CHAIN -> f.hasChain
        else -> true
    }

    const val OPEN_PNL = "What is my open P&L?"
    const val FALL_5 = "What if HAL falls 5%?"
    const val EXIT = "Should I exit or re-enter HAL now?"
    const val FALL_10 = "What if HAL falls 10%?"
    const val RISE_5 = "What if HAL rises 5%?"
    const val BREAKEVEN = "What is my break-even and max loss?"
    const val HEDGE = "Is my hedge enough?"
    const val RECOVERY = "How much loss is left to recover?"
    const val PLANS = "Am I following my trade plans?"
    const val PRICE = "What is HAL trading at?"
    const val TECHNICALS = "What do RSI and MACD say?"
    const val LEVELS = "Where are support and resistance?"
    const val CHAIN = "What is the PCR and OI build-up?"
    const val OUTLOOK = "What is the outlook for HAL?"
    const val NEWS = "Any news on HAL?"
    const val VALUATION = "Is the valuation stretched (P/E)?"
    const val FALLS = "What is HAL's deepest drawdown in its history?"
    const val BETA = "What is HAL's beta and correlation to Nifty?"

    private val about: Map<AskPage, List<String>> = mapOf(
        AskPage.TODAY to listOf(RECOVERY, OPEN_PNL, EXIT, NEWS),
        AskPage.POSITION to listOf(OPEN_PNL, EXIT, BREAKEVEN, FALL_5, HEDGE, PLANS),
        AskPage.MARKET to listOf(OUTLOOK, TECHNICALS, LEVELS, CHAIN, NEWS, BETA),
        AskPage.JOURNAL to listOf(RECOVERY, PLANS, OPEN_PNL),
    )

    private val next: Map<Topic, List<String>> = mapOf(
        Topic.PRICE to listOf(TECHNICALS, OUTLOOK, OPEN_PNL),
        Topic.TECHNICALS to listOf(LEVELS, OUTLOOK, CHAIN),
        Topic.ASSESSMENT to listOf(TECHNICALS, CHAIN, NEWS),
        Topic.DERIVATIVES to listOf(OUTLOOK, BREAKEVEN, HEDGE),
        Topic.FUNDAMENTALS to listOf(NEWS, OUTLOOK),
        Topic.NEWS to listOf(OUTLOOK, VALUATION),
        Topic.HISTORY to listOf(BETA, FALLS, OUTLOOK),
        Topic.PORTFOLIO to listOf(EXIT, BREAKEVEN, FALL_5, HEDGE, RECOVERY),
        Topic.HEDGE to listOf(FALL_10, BREAKEVEN),
        Topic.STRESS to listOf(RISE_5, FALL_10, HEDGE),
        Topic.RECOVERY to listOf(OPEN_PNL, PLANS),
        Topic.PLANS to listOf(RECOVERY, OPEN_PNL),
        Topic.TREND to listOf(FALL_5, HEDGE, OPEN_PNL),
    )
}
