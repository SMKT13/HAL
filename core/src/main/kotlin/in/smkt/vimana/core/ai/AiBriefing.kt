package `in`.smkt.vimana.core.ai

import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction

/** Which briefing the user asked for. */
enum class BriefingKind(val label: String) {
    PRE_MARKET("Pre-market"),
    LIVE_CHECK("Live check"),
    POST_MARKET("Post-market wrap"),
}

enum class Stance { BULLISH, BEARISH, NEUTRAL }

enum class Conviction { LOW, MEDIUM, HIGH }

/** What the AI suggests for one of the user's open legs. Never acted on automatically. */
enum class LegAction { HOLD, WATCH, HEDGE, ADJUST }

data class KeyLevel(val label: String, val price: Paise)

data class LegAudit(val leg: String, val action: LegAction, val note: String)

/**
 * A plan card. For [AiBriefing.optionsPlan] the levels are on the near future's price: LONG means buy the
 * ATM call, SHORT means buy the ATM put (bought options only).
 */
data class AiPlan(
    val side: Direction,
    val entryLow: Paise,
    val entryHigh: Paise,
    val stop: Paise,
    val target1: Paise,
    val target2: Paise,
    val invalidation: String,
) {
    /** Reward to Target 2 over risk to the stop, both from the worst end of the entry zone. Computed here, never taken from the AI. */
    val rewardRisk: Double
        get() {
            val long = side == Direction.LONG
            val risk = if (long) entryHigh.value - stop.value else stop.value - entryLow.value
            val reward = if (long) target2.value - entryHigh.value else entryLow.value - target2.value
            return reward.toDouble() / risk
        }
}

/** A validated AI briefing. Every price in it was checked against the reference price it was given. */
data class AiBriefing(
    val kind: BriefingKind,
    val headline: String,
    val stance: Stance,
    val conviction: Conviction,
    val summary: String,
    val keyLevels: List<KeyLevel>,
    val legAudit: List<LegAudit>,
    val riskFlags: List<String>,
    val futuresPlan: AiPlan?,
    val optionsPlan: AiPlan?,
    val actionPlan: List<String>,
)

/**
 * What the reply is checked against: the reference price (near future, else spot) and the exact labels
 * of the open legs that were shared. Null [reference] and [legs] skip those checks; that is used only when
 * re-reading a briefing that was already validated and saved.
 */
data class Grounding(val reference: Paise?, val legs: Set<String>?) {
    companion object {
        val SAVED = Grounding(null, null)
    }
}
