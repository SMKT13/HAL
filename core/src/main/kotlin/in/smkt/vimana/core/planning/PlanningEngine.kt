package `in`.smkt.vimana.core.planning

import `in`.smkt.vimana.core.accounting.AccountingEngine
import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.RecoveryPlanner
import `in`.smkt.vimana.core.accounting.PortfolioSummary
import `in`.smkt.vimana.core.accounting.PositionValuation
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.analysis.TechnicalSnapshot
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketClock
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.Settlement
import `in`.smkt.vimana.core.strategy.ClosingStatus
import `in`.smkt.vimana.core.strategy.Direction
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** An open trade plan with the latest price of its instrument (null when unknown). */
data class OpenPlanInput(
    val planId: Long,
    val instrumentKey: String,
    val label: String,
    val direction: Direction,
    val stopLoss: Paise?,
    val target1: Paise?,
    val target2: Paise?,
    val lastPrice: Paise?,
)

/** Spot price of the underlying with whether it is stale; null when nothing is stored. */
data class SpotInput(val price: Paise, val source: String, val stale: Boolean)

data class PlanningInput(
    val today: LocalDate,
    val session: MarketClock.Session,
    val summary: PortfolioSummary,
    val recovery: LossRecovery,
    val openPlans: List<OpenPlanInput>,
    val spot: SpotInput?,
    val technicals: TechnicalSnapshot?,
    /** Highest high in the stored daily candles; the app does not know the true all-time high. */
    val storedHigh: Double?,
    /** Optional monthly loss cap (positive amount); null when off. */
    val monthlyLossCap: Paise?,
    /** Optional date by which the owner wants the loss recovered. */
    val targetDate: LocalDate?,
    /** The buys (or sells) still open on each contract, by instrument key; see [entriesOf]. Positions not listed use their lots. */
    val entries: Map<String, List<Pair<LocalDate, Double>>> = emptyMap(),
    /** HAL's closes against the owner's own exit price; null without one or without a long position. */
    val closing: ClosingStatus? = null,
) {
    companion object {
        /**
         * When and at what price each open position was entered. Matched first in, first out whatever the cost method, because
         * weighted average merges the entries into one and hides an entry added at a worse price.
         */
        fun entriesOf(txns: List<Transaction>): Map<String, List<Pair<LocalDate, Double>>> =
            AccountingEngine(CostMethod.FIFO).process(txns).openPositions
                .associate { p -> p.instrument.key to p.lots.map { it.openDate to it.avgPriceRupees } }
    }
}

enum class Severity { ALERT, WARN, INFO }

enum class ActionKind {
    MONTHLY_CAP_HIT, MONTHLY_CAP_NEAR, NO_STOP_PLAN, NAKED_SHORT_OPTION, ADDED_TO_LOSER,
    NEAR_STOP, NEAR_TARGET, EXPIRY_NEAR, EXPIRED_UNSETTLED, UNPRICED, STALE_PRICE, CLOSE_EXIT,
}

data class ActionItem(val kind: ActionKind, val severity: Severity, val title: String, val detail: String, val instrumentKey: String? = null)

data class RecoveryGap(
    val remainingRealised: Paise,
    val openPnl: Paise?,
    /** Remaining if open positions were closed now, net of opening charges; null if unpriced. */
    val remainingIncludingOpen: Paise?,
    val goalReached: Boolean,
    /** Whole months from this month to the target month, inclusive of this month; null without a target. */
    val monthsToTarget: Int?,
    /** Realised profit needed per month to reach zero by the target (realised basis, rounded up to the rupee); null without a target. */
    val neededPerMonth: Paise?,
    val averageMonthly: Paise?,
    /** True when the recent average meets the needed pace; null if either is unknown. */
    val onPace: Boolean?,
    /** [neededPerMonth] per trading day (about 21 a month), rounded up to the rupee; null without a target. */
    val neededPerSession: Paise? = null,
)

enum class GuardStatus { OFF, OK, NEAR, HIT }

data class MonthGuard(val month: YearMonth, val realisedThisMonth: Paise, val cap: Paise?, val status: GuardStatus) {
    /** How much more can be lost this month before the cap; null when off. */
    val roomLeft: Paise? get() = cap?.let { Paise(maxOf(0L, it.value + minOf(0L, realisedThisMonth.value))) }
}

data class PriceZone(val low: Double?, val high: Double?, val title: String, val scenario: String, val current: Boolean)

data class PlanningReport(
    val gap: RecoveryGap,
    val guard: MonthGuard,
    val session: MarketClock.Session,
    val actions: List<ActionItem>,
    val zones: List<PriceZone>,
    /** Why zones are missing, when they are. */
    val zonesUnavailable: String?,
    val closing: ClosingStatus? = null,
)

/**
 * Turns stored portfolio and market data into a planning view. Pure arithmetic and fixed rules:
 * it never forecasts prices, never places orders, and reports missing data instead of guessing.
 */
object PlanningEngine {
    const val NEAR_PCT = 2.0
    const val CAP_NEAR_FRACTION = 0.75
    const val EXPIRY_DAYS = 3L
    internal const val PERCENT = 100.0

    fun build(input: PlanningInput): PlanningReport {
        val guard = guard(input)
        return PlanningReport(
            gap = gap(input),
            guard = guard,
            session = input.session,
            actions = actions(input, guard).sortedBy { it.severity.ordinal },
            zones = PriceZones.zones(input.spot, input.technicals, input.storedHigh),
            zonesUnavailable = when {
                input.spot == null -> "No HAL price stored yet. Refresh on the Market tab."
                input.technicals == null -> "Not enough daily history to find support and resistance."
                input.technicals.supports.none { it.price < input.spot.price.rupees } &&
                    input.technicals.resistances.none { it.price > input.spot.price.rupees } && (input.storedHigh ?: 0.0) <= input.spot.price.rupees ->
                    "No support or resistance found around the current price in stored history."
                else -> null
            },
            closing = input.closing,
        )
    }

    fun gap(input: PlanningInput): RecoveryGap {
        val r = input.recovery
        val remaining = r.remainingRealised
        val months = input.targetDate?.let {
            val n = ChronoUnit.MONTHS.between(YearMonth.from(input.today), YearMonth.from(it)) + 1
            n.toInt().coerceAtLeast(1)
        }
        // One formula for the pace everywhere: RecoveryPlanner (review finding 9).
        val needed = months?.let { RecoveryPlanner.perMonth(remaining, it) ?: Paise.ZERO }
        val perSession = months?.let { RecoveryPlanner.perSession(remaining, it) ?: Paise.ZERO }
        val onPace = if (needed != null && r.averageMonthly != null) r.averageMonthly.value >= needed.value else null
        return RecoveryGap(remaining, input.summary.openPnl, r.remainingIncludingOpen, r.goalReached, months, needed, r.averageMonthly, onPace, perSession)
    }

    fun guard(input: PlanningInput): MonthGuard {
        val month = YearMonth.from(input.today)
        val realised = Paise(
            input.summary.realisedEvents
                .filter { YearMonth.from(it.date) == month && !LossRecovery.isCarriedForward(it.note) }
                .sumOf { it.amount.value },
        )
        val cap = input.monthlyLossCap?.takeIf { it.value > 0 }
        val status = when {
            cap == null -> GuardStatus.OFF
            -realised.value >= cap.value -> GuardStatus.HIT
            -realised.value >= cap.value * CAP_NEAR_FRACTION -> GuardStatus.NEAR
            else -> GuardStatus.OK
        }
        return MonthGuard(month, realised, cap, status)
    }

    fun actions(input: PlanningInput, guard: MonthGuard = guard(input)): List<ActionItem> {
        // An expired contract can no longer be traded: it only needs settling, so no other rule applies to it.
        val (expired, open) = input.summary.valuations.filter { it.position.isOpen }
            .partition { it.position.instrument.expiry?.isBefore(input.today) == true }
        val withStop = input.openPlans.filter { it.stopLoss != null }.map { it.instrumentKey }.toSet()
        return listOfNotNull(input.closing?.let(RuleChecks::closeExit)) +
            guardActions(guard) +
            expired.map(::expiredAction) +
            open.flatMap { positionActions(it, withStop, input) } +
            RuleChecks.nakedShorts(open) +
            input.openPlans.mapNotNull(::planAction) +
            listOfNotNull(input.spot?.takeIf { it.stale }?.let {
                ActionItem(ActionKind.STALE_PRICE, Severity.INFO, "HAL price is stale",
                    "Last stored price ${IndianFormat.price(it.price)} from ${it.source}. Refresh before acting on zones.")
            })
    }

    private fun guardActions(guard: MonthGuard): List<ActionItem> = when (guard.status) {
        GuardStatus.HIT -> listOf(ActionItem(ActionKind.MONTHLY_CAP_HIT, Severity.ALERT, "Monthly loss cap reached",
            "Realised this month: −${rs(Paise(-guard.realisedThisMonth.value))} against your cap of ${rs(guard.cap!!)}. " +
                "Your rule: no new trades until next month."))
        GuardStatus.NEAR -> listOf(ActionItem(ActionKind.MONTHLY_CAP_NEAR, Severity.WARN, "Close to the monthly loss cap",
            "Room left this month: ${rs(guard.roomLeft!!)}."))
        else -> emptyList()
    }

    private fun expiredAction(v: PositionValuation) = ActionItem(ActionKind.EXPIRED_UNSETTLED, Severity.WARN,
        "${v.position.instrument.label} has expired",
        "Settle it in Position with HAL's final settlement price. Until then its result is missing from your " +
            "realised P&L and from Still to recover.", v.position.instrument.key)

    private fun positionActions(v: PositionValuation, withStop: Set<String>, input: PlanningInput): List<ActionItem> {
        val p = v.position
        val key = p.instrument.key
        val label = p.instrument.label
        val out = mutableListOf<ActionItem>()
        // A long option's loss is capped at its premium, so only futures and short options need a stop plan.
        val definedRisk = p.instrument.type.isOption && p.isLong
        // The owner's exit on a closing price covers a long in futures or shares, with its own alert.
        val closingExit = input.closing != null && p.isLong && !p.instrument.type.isOption
        if (key !in withStop && !definedRisk && !closingExit) out += ActionItem(ActionKind.NO_STOP_PLAN, Severity.WARN, "$label has no stop-loss plan",
            "Add a trade plan with a stop to get alerts.", key)
        if (v.price == null) out += ActionItem(ActionKind.UNPRICED, Severity.INFO, "$label has no price",
            "Refresh on Market; until then your open P&L is incomplete.", key)
        val days = p.instrument.expiry?.let { ChronoUnit.DAYS.between(input.today, it) }
        if (days != null && days in 0..EXPIRY_DAYS) out += ActionItem(ActionKind.EXPIRY_NEAR, Severity.WARN, "$label expires ${inDays(days)}",
            "Close or roll it before expiry. " + Settlement.note(p), key)
        val entries = input.entries[key] ?: p.lots.map { it.openDate to it.avgPriceRupees }
        if (RuleChecks.addedToLoser(entries, p.isLong, v.price?.rupees, p.avgPriceRupees)) {
            out += ActionItem(ActionKind.ADDED_TO_LOSER, Severity.WARN, "$label: added at a worse price while losing",
                "Your rule is never to average down. Review this position against its stop.", key)
        }
        return out
    }

    /**
     * Stop first, then targets; nothing without a current price. Direction-aware, so a price that has
     * already gone through the stop or a target is reported, not only one within [NEAR_PCT] of it.
     */
    private fun planAction(pl: OpenPlanInput): ActionItem? {
        val price = pl.lastPrice ?: return null
        val long = pl.direction == Direction.LONG
        val stop = pl.stopLoss?.takeIf { it.value > 0 && RuleChecks.towardOrPast(price, it, falling = long) }
        val target = listOfNotNull(pl.target2, pl.target1).firstOrNull { it.value > 0 && RuleChecks.towardOrPast(price, it, falling = !long) }
        return when {
            stop != null -> ActionItem(ActionKind.NEAR_STOP, Severity.ALERT,
                "Plan #${pl.planId} ${pl.label} ${if (RuleChecks.crossed(price, stop, long)) "is through its stop" else "is near its stop"}",
                "Price ${IndianFormat.price(price)}, stop ${IndianFormat.price(stop)}.", pl.instrumentKey)
            target != null -> ActionItem(ActionKind.NEAR_TARGET, Severity.INFO,
                "Plan #${pl.planId} ${pl.label} ${if (RuleChecks.crossed(price, target, !long)) "has reached a target" else "is near a target"}",
                "Price ${IndianFormat.price(price)}, target ${IndianFormat.price(target)}.", pl.instrumentKey)
            else -> null
        }
    }

    private fun inDays(days: Long) = when (days) { 0L -> "today"; 1L -> "in 1 day"; else -> "in $days days" }

    private fun rs(p: Paise) = IndianFormat.rupees(p, showPaise = false)

    /** Worst-case loss of a new futures trade if its stop is hit, plus hedge premium spent. */
    fun lossAtStop(entry: Paise, stop: Paise, direction: Direction, lotSize: Int, lots: Int, hedgePremium: Paise = Paise.ZERO, hedgeQty: Int = 0): StopRisk {
        require(lotSize > 0 && lots > 0)
        val perUnit = if (direction == Direction.LONG) entry.value - stop.value else stop.value - entry.value
        val perLot = Paise(perUnit) * lotSize
        val premium = hedgePremium * hedgeQty
        return StopRisk(perLot, perLot * lots, premium, Paise(perLot.value * lots + premium.value), perUnit > 0)
    }

}

/** Checks of the owner's rules against open positions. */
internal object RuleChecks {
    /** The owner's exit price was broken by a finished day and the position is still open. */
    fun closeExit(s: ClosingStatus): ActionItem? {
        val on = s.exitOn
        val close = s.exitClose
        if (on == null || close == null) return null
        return ActionItem(ActionKind.CLOSE_EXIT, Severity.ALERT, "HAL closed below your exit",
            "Close ${IndianFormat.price(close)} on $on, your exit ${IndianFormat.price(s.exitLevel)}. Your rule says close the position.")
    }

    /** True when price is past [level] in the given direction, or within [PlanningEngine.NEAR_PCT] of it. */
    fun towardOrPast(price: Paise, level: Paise, falling: Boolean): Boolean {
        val gapPct = (if (falling) price.value - level.value else level.value - price.value) * PlanningEngine.PERCENT / level.value
        return gapPct <= PlanningEngine.NEAR_PCT
    }

    fun crossed(price: Paise, level: Paise, falling: Boolean) =
        if (falling) price.value <= level.value else price.value >= level.value

    /** True when an open lot was added later at a worse price and the position is now losing. */
    fun addedToLoser(lots: List<Pair<LocalDate, Double>>, isLong: Boolean, price: Double?, avg: Double?): Boolean {
        val losing = price != null && avg != null && (if (isLong) price < avg else price > avg)
        val addedWorse = lots.sortedBy { it.first }.zipWithNext().any { (a, b) -> if (isLong) b.second < a.second else b.second > a.second }
        return losing && addedWorse
    }

    /**
     * Short options not covered by a long option of the same type or by the opposite futures position.
     * A short call is covered by long calls or long futures; a short put by long puts or short futures.
     */
    fun nakedShorts(open: List<PositionValuation>): List<ActionItem> {
        fun qty(type: InstrumentType, long: Boolean) = open.map { it.position }
            .filter { it.instrument.type == type && it.isLong == long }.sumOf { abs(it.netQty) }
        val longFut = qty(InstrumentType.FUTURE, true)
        val shortFut = qty(InstrumentType.FUTURE, false)
        val out = mutableListOf<ActionItem>()
        val shortCalls = qty(InstrumentType.CALL, false)
        val shortPuts = qty(InstrumentType.PUT, false)
        val uncoveredCalls = shortCalls - qty(InstrumentType.CALL, true) - longFut
        val uncoveredPuts = shortPuts - qty(InstrumentType.PUT, true) - shortFut
        if (uncoveredCalls > 0) out += ActionItem(ActionKind.NAKED_SHORT_OPTION, Severity.ALERT, "Uncovered short calls: $uncoveredCalls qty",
            "Your rule is no naked options. Unlimited loss if HAL rises; add a long call or close.")
        if (uncoveredPuts > 0) out += ActionItem(ActionKind.NAKED_SHORT_OPTION, Severity.ALERT, "Uncovered short puts: $uncoveredPuts qty",
            "Your rule is no naked options. Large loss if HAL falls; add a long put or close.")
        return out
    }

}

object PriceZones {
    /**
     * Price zones from stored support/resistance and the stored-history high. The scenarios are the
     * owner's own rules restated per zone, not forecasts.
     */
    fun zones(spot: SpotInput?, t: TechnicalSnapshot?, storedHigh: Double?): List<PriceZone> =
        if (spot == null || t == null) emptyList() else zonesAt(spot.price.rupees, t, storedHigh)

    private fun zonesAt(px: Double, t: TechnicalSnapshot, storedHigh: Double?): List<PriceZone> {
        val res = t.resistances.map { it.price }.filter { it > px }.minOrNull()
        val supports = t.supports.map { it.price }.filter { it < px }.sortedDescending()
        val s1 = supports.getOrNull(0)
        val s2 = supports.getOrNull(1)
        val top = listOfNotNull(res, storedHigh?.takeIf { it > px }).minOrNull()
        val zones = mutableListOf<PriceZone>()
        if (top != null) zones += PriceZone(top, null, "Breakout above ${fmt(top)}",
            "Bullish only on a close above. Defined-risk structures such as a bull call spread cap the loss.", false)
        if (s1 == null && top == null) return emptyList()
        val rangeTitle = when {
            s1 != null && top != null -> "Range ${fmt(s1)}–${fmt(top)}"
            top != null -> "Below ${fmt(top)} (no support found)"
            else -> "Above ${fmt(s1!!)} (no resistance found)"
        }
        zones += PriceZone(s1, top, rangeTitle,
            "Sideways is the base case here. Hedged, defined-risk positions only; no naked option selling.", true)
        if (s1 != null) zones += PriceZone(s2, s1, "Below ${fmt(s1)}",
            "Support broken: no new longs by your rule. Review stops on existing longs.", false)
        if (s2 != null) zones += PriceZone(null, s2, "Pullback below ${fmt(s2)}",
            "Staged entries only, each with its own stop. Never add to a losing position.", false)
        return zones
    }

    private fun fmt(x: Double) = IndianFormat.group(Math.round(x))
}

data class StopRisk(
    val perLot: Paise,
    val futuresLoss: Paise,
    val hedgePremium: Paise,
    /** Futures loss to the stop plus premium paid for the hedge (premium is the most a long put loses). */
    val worstCase: Paise,
    /** False when the stop is on the wrong side of the entry. */
    val stopValid: Boolean,
)
