package `in`.smkt.vimana.core.ai

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.RuleVersion
import `in`.smkt.vimana.core.signals.Signal
import `in`.smkt.vimana.core.signals.SignalSource
import `in`.smkt.vimana.core.signals.Validity
import `in`.smkt.vimana.core.strategy.Direction
import java.time.Instant
import kotlin.math.abs

sealed interface AiSend {
    data class Ready(val signal: Signal) : AiSend
    data class Refused(val reason: String) : AiSend
}

/**
 * Turns an AI plan into a tracked idea with source [SignalSource.AI]. It uses the same rule version, fills,
 * exits and costs as the rule-based ideas, so results are comparable, and it is kept in its own mode.
 */
object AiTracker {
    /** Every kind gets one session, like the rule-based ideas; a post-market idea's session is the next one (audit M12). */
    fun validity(@Suppress("UNUSED_PARAMETER") kind: BriefingKind): Validity = Validity.INTRADAY

    fun futures(plan: AiPlan, kind: BriefingKind, contract: Instrument, issuedAt: Instant, rules: RuleVersion, reason: String): AiSend =
        if (plan.side == Direction.SHORT && !rules.shortsEnabled) {
            AiSend.Refused("Short futures are not tracked under rule ${rules.id} (long only). The options plan can still be sent.")
        } else {
            AiSend.Ready(signal(plan, kind, contract, plan.side, null, issuedAt, rules, reason))
        }

    /** Buys the strike nearest the middle of the entry zone: a call for a LONG view, a put for a SHORT view. */
    fun option(
        plan: AiPlan, kind: BriefingKind, contract: Instrument, strikes: List<Paise>, issuedAt: Instant, rules: RuleVersion, reason: String,
    ): AiSend {
        val mid = (plan.entryLow.value + plan.entryHigh.value) / 2
        val strike = strikes.minByOrNull { abs(it.value - mid) }
            ?: return AiSend.Refused("No option chain is stored for ${contract.label}. Refresh on the Analysis tab first.")
        val type = if (plan.side == Direction.LONG) InstrumentType.CALL else InstrumentType.PUT
        val opt = Instrument(contract.underlying, type, contract.expiry, strike, contract.lotSize)
        return AiSend.Ready(signal(plan, kind, opt, Direction.LONG, contract, issuedAt, rules, reason))
    }

    @Suppress("LongParameterList")
    private fun signal(
        p: AiPlan, kind: BriefingKind, inst: Instrument, side: Direction, levelsOn: Instrument?, at: Instant, rules: RuleVersion, reason: String,
    ) = Signal(
        0, inst, side, p.entryLow, p.entryHigh, p.stop, p.target1, p.target2, validity(kind), SignalSource.AI, at, rules,
        reason = "AI ${kind.label}: $reason Invalidation: ${p.invalidation}", levelsOn = levelsOn, levelSide = p.side,
    )
}
