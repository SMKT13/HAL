package `in`.smkt.vimana.core.ask

/**
 * Ask Vimana's local engine. It never computes or guesses a number: every value it shows comes
 * from a [Section] that the app built from stored data and the shared engines. When a topic
 * has no data the answer says so.
 */
enum class Topic(val title: String, val private: Boolean) {
    PRICE("Prices", false),
    TECHNICALS("Technicals", false),
    ASSESSMENT("Daily assessment", false),
    DERIVATIVES("Futures and options", false),
    FUNDAMENTALS("Fundamentals", false),
    NEWS("News", false),
    HISTORY("Price history", false),
    PORTFOLIO("Your portfolio", true),
    HEDGE("Your hedge", true),
    STRESS("Stress test", true),
    RECOVERY("Recovery", true),
    PLANS("Trade plans", true),
    /** The exit and re-entry signal for your open HAL book: private, because it says which way you hold. */
    TREND("Exit and re-entry", true),
}

enum class AskMode { STANDARD, DEEP_RESEARCH }

/** A block of facts about one topic, with where and when they came from. */
data class Section(val topic: Topic, val lines: List<String>, val stamp: String? = null)

object AskEngine {
    /** Up to this length a keyword must stand alone: "sma" is not in "small". */
    private const val SHORT_WORD = 3
    /** "-10%" or "+5 %": a what-if. A plain "2%" can be about anything. */
    private val SIGNED_MOVE = Regex("""\s[-+\u2212]\s?\d+(\.\d+)?\s?%""")
    private val keywords: Map<Topic, List<String>> = mapOf(
        Topic.PRICE to listOf("price", "quote", "trading at", "ltp", "spot", "nifty", "vix", "today", "now", "level", "cmp", "close"),
        Topic.TECHNICALS to listOf("rsi", "macd", "ema", "sma", "moving average", "support", "resistance", "trend", "momentum", "technical", "volume", "indicator", "chart", "breakout"),
        Topic.ASSESSMENT to listOf("bull", "bear", "neutral", "outlook", "view", "assessment", "bias", "should i", "buy", "sell", "hold", "direction", "sentiment"),
        Topic.DERIVATIVES to listOf("future", "option", "oi", "open interest", "pcr", "put call", "iv", "volatility", "basis", "premium", "chain", "max pain", "expiry", "f&o", "fno", "strike", "build"),
        Topic.FUNDAMENTALS to listOf("fundamental", "p/e", "pe ratio", "valuation", "earnings", "revenue", "profit", "roe", "roce", "result", "quarter", "margin", "book value"),
        Topic.NEWS to listOf("news", "announcement", "order", "contract", "headline", "update", "event"),
        Topic.HISTORY to listOf(
            "history", "historical", "drawdown", "deepest", "fallen", "in the past", "beta", "correlation", "typical move", "how often",
            "52-week", "52 week", "all-time", "all time", "record high", "year by year", "monthly return", "seasonal", "atr", "since 2021",
            "heavy volume",
        ),
        Topic.PORTFOLIO to listOf("my position", "portfolio", "p&l", "pnl", "profit and loss", "loss", "gain", "holding", "my trade", "open position", "realised", "realized", "lifetime", "charges", "i hold", "i have", "i own", "am i"),
        Topic.HEDGE to listOf("hedge", "protect", "coverage", "break-even", "breakeven", "break even", "max loss", "maximum loss", "downside", "put protection", "worst case"),
        Topic.STRESS to listOf("stress", "scenario", "what if", "falls", "drops", "crash", "rally", "rises", "move"),
        Topic.RECOVERY to listOf("recover", "recovery", "get back", "breakeven price", "make back", "back to zero"),
        Topic.TREND to listOf(
            "exit", "re-enter", "reenter", "re-entry", "reentry", "get out", "buy back", "when to sell", "when should i sell",
            "trailing", "warning line", "position size", "how many shares", "how many lots",
        ),
        Topic.PLANS to listOf("plan", "stop loss", "stoploss", "sl", "target", "t1", "t2", "compliance", "discipline", "strategy", "journal", "violation"),
    )

    /** Topics the question is about. Deep research covers every topic. */
    fun topicsFor(question: String, mode: AskMode): Set<Topic> {
        if (mode == AskMode.DEEP_RESEARCH) return Topic.entries.toSet()
        val q = " " + question.lowercase() + " "
        fun asks(w: String) = if (w.length <= SHORT_WORD) Regex("\\b${Regex.escape(w)}\\b").containsMatchIn(q) else w in q
        val named = keywords.filter { (_, words) -> words.any(::asks) }.keys
        val hit = if (SIGNED_MOVE.containsMatchIn(q)) named + Topic.STRESS else named
        return hit.ifEmpty { setOf(Topic.PRICE, Topic.ASSESSMENT) }
    }

    fun needsPrivateData(topics: Set<Topic>) = topics.any { it.private }

    /** Answer built only from the given sections. */
    fun localAnswer(question: String, mode: AskMode, sections: Map<Topic, Section>): String {
        val topics = topicsFor(question, mode).sortedBy { it.ordinal }
        val sb = StringBuilder()
        if (mode == AskMode.DEEP_RESEARCH) sb.append("Full review of everything stored in the app.\n\n")
        for (t in topics) {
            val s = sections[t]
            sb.append("**").append(t.title).append("**")
            if (s?.stamp != null) sb.append("  (").append(s.stamp).append(')')
            sb.append('\n')
            if (s == null || s.lines.isEmpty()) sb.append("- Not available: ").append(missing(t)).append('\n')
            else s.lines.forEach { sb.append("- ").append(it).append('\n') }
            sb.append('\n')
        }
        sb.append("_Answered on this device from stored data. Not investment advice._")
        return sb.toString().trim()
    }

    private fun missing(t: Topic) = when (t) {
        Topic.PRICE -> "no quotes stored yet. Refresh market data."
        Topic.TECHNICALS, Topic.ASSESSMENT -> "not enough daily candles stored to calculate this."
        Topic.DERIVATIVES -> "no option chain or futures data stored yet."
        Topic.FUNDAMENTALS -> "no fundamentals stored yet."
        Topic.NEWS -> "no news stored yet."
        Topic.HISTORY -> "needs about a year of stored daily prices."
        Topic.PORTFOLIO -> "no transactions recorded."
        Topic.HEDGE -> "no open futures exposure with priced legs."
        Topic.STRESS -> "needs open positions and a current underlying price."
        Topic.RECOVERY -> "needs a lifetime loss and an open futures position."
        Topic.PLANS -> "no trade plans recorded."
        Topic.TREND -> "needs at least 51 stored daily HAL prices."
    }

    const val SYSTEM_PROMPT = """You are Vimana, an analytical assistant for one user who trades Hindustan Aeronautics Ltd (HAL) on NSE.
Rules:
- Use ONLY the numbers in the DATA block for prices, positions, P&L, indicators, option data, fundamentals and news. Never invent or estimate any of these.
- If something needed is not in DATA, say it is not available. Do not guess.
- Keep facts and interpretation separate: label interpretation as such.
- You are not a broker. Never place, suggest placing via the app, or simulate orders. Give analysis, not personalised investment advice.
- Use Indian number formatting with the ₹ sign. Be concise; use short bullet points."""

    /** Prompt for an external model. Private sections must already be filtered out unless the user consented. */
    fun externalPrompt(question: String, mode: AskMode, sections: List<Section>): String {
        val sb = StringBuilder("DATA (from the user's app; timestamps in IST):\n")
        if (sections.isEmpty()) sb.append("(none)\n")
        sections.sortedBy { it.topic.ordinal }.forEach { s ->
            sb.append("## ").append(s.topic.title)
            s.stamp?.let { sb.append(" [").append(it).append(']') }
            sb.append('\n')
            s.lines.forEach { sb.append("- ").append(it).append('\n') }
        }
        sb.append('\n')
        if (mode == AskMode.DEEP_RESEARCH) sb.append("MODE: Deep research. Cover technicals, derivatives, fundamentals, recent news and, if present, the portfolio and hedge. Web search results may add context such as news, but must be cited and must never replace DATA values.\n")
        sb.append("QUESTION: ").append(question.trim())
        return sb.toString()
    }
}
