package `in`.smkt.vimana.core.ai

import `in`.smkt.vimana.core.money.Paise
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Writes a validated briefing in the same shape [AiBriefingParser] reads, so saved history is re-read with it. */
object AiBriefingEncoder {
    private const val PAISE_PER_RUPEE = 100.0

    fun encode(b: AiBriefing): String = buildJsonObject {
        put("headline", b.headline)
        put("stance", b.stance.name)
        put("conviction", b.conviction.name)
        put("summary", b.summary)
        putJsonArray("keyLevels") { b.keyLevels.forEach { add(buildJsonObject { put("label", it.label); put("price", rupees(it.price)) }) } }
        putJsonArray("legAudit") {
            b.legAudit.forEach { add(buildJsonObject { put("leg", it.leg); put("action", it.action.name); put("note", it.note) }) }
        }
        putJsonArray("riskFlags") { b.riskFlags.forEach { add(it) } }
        b.futuresPlan?.let { put("futuresPlan", planJson(it)) }
        b.optionsPlan?.let { put("optionsPlan", planJson(it)) }
        putJsonArray("actionPlan") { b.actionPlan.forEach { add(it) } }
    }.toString()

    private fun planJson(p: AiPlan) = buildJsonObject {
        put("side", p.side.name)
        put("entryLow", rupees(p.entryLow)); put("entryHigh", rupees(p.entryHigh)); put("stop", rupees(p.stop))
        put("target1", rupees(p.target1)); put("target2", rupees(p.target2))
        put("invalidation", p.invalidation)
    }

    private fun rupees(p: Paise) = p.value / PAISE_PER_RUPEE
}
