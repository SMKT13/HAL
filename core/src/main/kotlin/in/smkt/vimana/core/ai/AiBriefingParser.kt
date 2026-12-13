package `in`.smkt.vimana.core.ai

import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs
import kotlin.math.roundToLong

sealed interface ParsedBriefing {
    data class Ok(val briefing: AiBriefing) : ParsedBriefing
    /** The reply was not usable. Nothing from it is shown as data. */
    data class Rejected(val reason: String) : ParsedBriefing
}

/**
 * Strict reader for the AI briefing JSON. Anything malformed, out of range or not grounded in the data
 * that was sent rejects the whole reply: a partly-checked briefing is never shown.
 */
object AiBriefingParser {
    /** Prices must be within this fraction of the reference price. */
    const val PRICE_BAND = 0.25
    private const val TICK_PAISE = 5L
    private const val PAISE_PER_RUPEE = 100.0
    private const val MAX_TEXT = 600
    private const val MAX_SHORT = 160
    private const val MAX_ITEMS = 8

    private class Reject(msg: String) : Exception(msg)

    fun parse(text: String, kind: BriefingKind, g: Grounding): ParsedBriefing = try {
        ParsedBriefing.Ok(read(objectOf(text), kind, g))
    } catch (e: Reject) {
        ParsedBriefing.Rejected(e.message ?: "Invalid reply")
    } catch (e: IllegalArgumentException) {
        ParsedBriefing.Rejected("Not valid JSON (${e.javaClass.simpleName})")
    }

    private fun objectOf(text: String): JsonObject {
        val body = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        return Json.parseToJsonElement(body) as? JsonObject ?: throw Reject("The reply is not a JSON object")
    }

    private fun read(o: JsonObject, kind: BriefingKind, g: Grounding): AiBriefing {
        val audit = list(o, "legAudit").map { leg(it, g) }
        return AiBriefing(
            kind = kind,
            headline = str(o, "headline", MAX_SHORT),
            stance = enumOf<Stance>(o, "stance"),
            conviction = enumOf<Conviction>(o, "conviction"),
            summary = str(o, "summary", MAX_TEXT),
            keyLevels = list(o, "keyLevels").map { e ->
                val l = e as? JsonObject ?: throw Reject("A key level is not an object")
                KeyLevel(str(l, "label", MAX_SHORT), price(l, "price", g))
            },
            legAudit = audit,
            riskFlags = strings(o, "riskFlags"),
            futuresPlan = plan(o["futuresPlan"], "futuresPlan", g),
            optionsPlan = plan(o["optionsPlan"], "optionsPlan", g),
            actionPlan = strings(o, "actionPlan"),
        )
    }

    private fun leg(e: JsonElement, g: Grounding): LegAudit {
        val l = e as? JsonObject ?: throw Reject("A leg audit entry is not an object")
        val name = str(l, "leg", MAX_SHORT)
        if (g.legs != null && name !in g.legs) throw Reject("The reply refers to a position that was not shared: $name")
        return LegAudit(name, enumOf<LegAction>(l, "action"), str(l, "note", MAX_TEXT))
    }

    private fun plan(e: JsonElement?, name: String, g: Grounding): AiPlan? {
        if (e == null || e is JsonNull) return null
        val p = e as? JsonObject ?: throw Reject("$name is not an object")
        val plan = AiPlan(
            side = enumOf<Direction>(p, "side"),
            entryLow = price(p, "entryLow", g), entryHigh = price(p, "entryHigh", g), stop = price(p, "stop", g),
            target1 = price(p, "target1", g), target2 = price(p, "target2", g),
            invalidation = str(p, "invalidation", MAX_TEXT),
        )
        val long = plan.side == Direction.LONG
        val zoneOk = plan.entryLow <= plan.entryHigh
        val stopOk = if (long) plan.stop < plan.entryLow else plan.stop > plan.entryHigh
        val targetsOk = if (long) plan.target1 > plan.entryHigh && plan.target2 >= plan.target1
        else plan.target1 < plan.entryLow && plan.target2 <= plan.target1
        if (!(zoneOk && stopOk && targetsOk)) throw Reject("$name levels are out of order for a ${plan.side.name.lowercase()} plan")
        return plan
    }

    private fun price(o: JsonObject, key: String, g: Grounding): Paise {
        val x = (o[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        if (x == null || !x.isFinite() || x <= 0.0) throw Reject("$key is missing or not a positive number")
        val paise = (x * PAISE_PER_RUPEE / TICK_PAISE).roundToLong() * TICK_PAISE
        val ref = g.reference?.value
        if (ref != null && abs(paise - ref) > ref * PRICE_BAND) throw Reject("$key ($x) is too far from the current price")
        return Paise(paise)
    }

    private fun str(o: JsonObject, key: String, max: Int): String {
        val s = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
        if (s.isNullOrEmpty()) throw Reject("$key is missing")
        return if (s.length > max) s.take(max - 1) + "…" else s
    }

    private fun list(o: JsonObject, key: String): List<JsonElement> = when (val e = o[key]) {
        null, is JsonNull -> emptyList()
        is JsonArray -> e.take(MAX_ITEMS)
        else -> throw Reject("$key is not a list")
    }

    private fun strings(o: JsonObject, key: String): List<String> = list(o, key).map { e ->
        val s = (e as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
        if (s.isNullOrEmpty()) throw Reject("$key holds an empty or non-text entry")
        if (s.length > MAX_TEXT) s.take(MAX_TEXT - 1) + "…" else s
    }

    private inline fun <reified E : Enum<E>> enumOf(o: JsonObject, key: String): E {
        val s = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.uppercase()
        return enumValues<E>().firstOrNull { it.name == s } ?: throw Reject("$key has an unknown value: $s")
    }
}
