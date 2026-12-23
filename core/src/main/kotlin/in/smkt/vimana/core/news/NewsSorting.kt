package `in`.smkt.vimana.core.news

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** What a headline is about. [description] is what the model is told; [event] marks news that commonly moves the stock. */
enum class NewsType(val label: String, val description: String, val event: Boolean = false) {
    ORDER("Order", "HAL wins, signs, expects or loses an order, contract or delivery deal", event = true),
    RESULTS("Results", "HAL's quarterly or annual results, revenue, profit or guidance", event = true),
    DIVIDEND("Dividend", "HAL dividend, bonus, split, record date or a board meeting to decide one", event = true),
    COMPANY("Company", "other news about HAL itself: management, production, accident, regulator, stake sale, partnership"),
    ANALYST("Analyst view", "a broker, analyst or website giving a rating, target price or stock tip"),
    PRICE("Price move", "a report that HAL's share price rose, fell or traded at some level"),
    OTHER("Other", "the market in general, a list of many stocks, or another company"),
}

/** [importance] is the model's probability, 0 to 1, that the headline is real company news and not routine. */
data class NewsLabel(val type: NewsType, val importance: Double) {
    /** Leans towards showing: only headlines the model is fairly sure are routine are kept quiet. */
    val important: Boolean get() = importance >= IMPORTANT_FROM

    companion object { const val IMPORTANT_FROM = 0.4 }
}

/**
 * Asks Gemini Decision to sort headlines. Only the public headline text is sent. The answers describe the text;
 * they say nothing about where the price will go, and no figure in the app is worked out from them.
 */
object NewsSorting {
    const val MODEL = "gemini-decision-2"

    /** Headlines per request: many share one call, so a refresh needs only a few. */
    const val BATCH = 10
    private const val MAX_TITLE = 300

    fun request(titles: List<String>): String {
        require(titles.size in 1..BATCH)
        return buildJsonObject {
            put("model", MODEL)
            put("input", titles.mapIndexed { i, t -> "Headline ${i + 1}: ${clean(t)}" }.joinToString("\n"))
            putJsonObject("questions") {
                titles.indices.forEach { i ->
                    putJsonObject("t$i") {
                        put("type", "choice")
                        put("instructions", "HAL is Hindustan Aeronautics Ltd, an Indian aircraft maker. What is Headline ${i + 1} mainly about?")
                        putJsonObject("criteria") { NewsType.entries.forEach { put(it.name.lowercase(), it.description) } }
                    }
                    putJsonObject("m$i") {
                        put("type", "noul")
                        put("instructions", "Does Headline ${i + 1} report a new, specific event at Hindustan Aeronautics Ltd (HAL) " +
                            "that a shareholder should know about?")
                        putJsonObject("criteria") {
                            put("true_description", "a concrete new event at HAL, such as an order, results, dividend, accident, " +
                                "regulator action or stake sale")
                            put("false_description", "routine commentary: price moves, target prices, stock tips, lists of stocks, " +
                                "or news about others")
                        }
                    }
                }
            }
        }.toString()
    }

    /** One label per headline, in order; null where the answer is missing or not usable (nothing is guessed). */
    fun parse(body: String, count: Int): List<NewsLabel?> {
        val answers = (Json.parseToJsonElement(body) as? JsonObject)?.get("answers") as? JsonObject
        return List(count) { i ->
            val name = ((answers?.get("t$i") as? JsonObject)?.get("choice") as? JsonPrimitive)?.contentOrNull
            val type = NewsType.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
            val p = ((answers?.get("m$i") as? JsonObject)?.get("noul") as? JsonPrimitive)?.doubleOrNull?.takeIf { it in 0.0..1.0 }
            if (type != null && p != null) NewsLabel(type, p) else null
        }
    }

    /** One line per headline, so a headline can't pose as another one. */
    private fun clean(t: String) = t.replace(Regex("\\s+"), " ").trim().take(MAX_TITLE)
}
