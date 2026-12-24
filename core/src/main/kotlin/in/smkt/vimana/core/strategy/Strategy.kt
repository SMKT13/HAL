package `in`.smkt.vimana.core.strategy

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.money.Paise
import java.time.Instant
import kotlin.math.abs
import java.util.Locale

/**
 * Strategy rule sets are versioned. A plan is always evaluated with the version it was created
 * under; adding a new version never changes how older trades are judged.
 */
enum class StrategyVersion(val title: String) {
    /** Exit at SL, T1 or T2. If T1 is reached and price then falls back below T1 before T2, exit at T1. Not intraday. */
    ORIGINAL_V1("Original: SL / T1 / T2 with T1 fall-back exit"),
}

enum class Direction { LONG, SHORT }

/** Original plan values. These are never modified after entry. */
data class TradePlan(
    val id: Long,
    val strategy: StrategyVersion,
    val setup: String,
    val direction: Direction,
    val entry: Paise,
    val stopLoss: Paise?,
    val target1: Paise?,
    val target2: Paise?,
    val entryTime: Instant,
) {
    val isComplete get() = stopLoss != null && target1 != null && target2 != null
    fun isValid(): Boolean {
        if (!isComplete) return false
        return if (direction == Direction.LONG) stopLoss!! < entry && entry < target1!! && target1 < target2!!
        else stopLoss!! > entry && entry > target1!! && target1 > target2!!
    }
}

enum class ExitReason { STOP_LOSS, TARGET_1_FALLBACK, TARGET_2 }

/** [opened]: where the candle opened when that was already past [price], so the rule price itself could not be had. */
data class ExpectedExit(val reason: ExitReason, val price: Paise, val candleTime: Instant, val opened: Paise? = null) {
    /** How far [actual] is, in percent, from the prices the rule allows: [price], or anything between it and [opened]. */
    fun distancePct(actual: Paise): Double {
        val allowed = opened ?: price
        val nearest = actual.value.coerceIn(minOf(price.value, allowed.value), maxOf(price.value, allowed.value))
        return abs(actual.value - nearest) * PERCENT / nearest
    }

    private companion object { const val PERCENT = 100.0 }
}

data class ActualExit(val price: Paise, val time: Instant)

enum class Compliance { COMPLIANT, VIOLATION, INCOMPLETE, OPEN }

data class Evaluation(
    val compliance: Compliance,
    val expected: ExpectedExit?,
    val reachedT1: Boolean,
    val reachedT2: Boolean,
    val hitStop: Boolean,
    val explanation: String,
)

object StrategyEvaluator {

    /** Allowed difference between the rule price and the actual exit price (slippage), in percent. */
    const val DEFAULT_TOLERANCE_PCT = 0.5

    fun evaluate(plan: TradePlan, candles: List<Candle>, exit: ActualExit?, tolerancePct: Double = DEFAULT_TOLERANCE_PCT): Evaluation =
        when (plan.strategy) {
            StrategyVersion.ORIGINAL_V1 -> evaluateV1(plan, candles, exit, tolerancePct)
        }

    private fun evaluateV1(plan: TradePlan, candles: List<Candle>, exit: ActualExit?, tol: Double): Evaluation {
        if (!plan.isComplete) return Evaluation(Compliance.INCOMPLETE, null, false, false, false, "Plan is missing stop-loss, T1 or T2.")
        if (!plan.isValid()) return Evaluation(Compliance.INCOMPLETE, null, false, false, false, "Plan levels are inconsistent with the trade direction.")
        val long = plan.direction == Direction.LONG
        // Work in "favourable" terms: for shorts, flip signs so the same rules apply.
        fun fav(x: Double) = if (long) x else -x
        val sl = fav(plan.stopLoss!!.rupees); val t1 = fav(plan.target1!!.rupees); val t2 = fav(plan.target2!!.rupees)

        val path = candles.filter { !it.time.isBefore(plan.entryTime) }.sortedBy { it.time }
        val until = exit?.time
        var reachedT1 = false
        var reachedT2 = false
        var hitStop = false
        var expected: ExpectedExit? = null

        for (c in path) {
            if (until != null && c.time.isAfter(until) && expected == null) break
            val hi = maxOf(fav(c.high), fav(c.low)); val lo = minOf(fav(c.high), fav(c.low))
            val close = fav(c.close); val open = fav(c.open); val later = c !== path.first()
            if (!reachedT1) {
                val stop = lo <= sl
                val target = hi >= t1
                if (stop && target) return Evaluation(Compliance.INCOMPLETE, null, false, false, false,
                    "Stop-loss and T1 were both touched in the candle at ${c.time}; finer price data is needed to know which came first.")
                if (stop) { hitStop = true; expected = exitOn(c, ExitReason.STOP_LOSS, plan.stopLoss, later && open < sl); break }
                if (hi >= t2) { reachedT1 = true; reachedT2 = true; expected = exitOn(c, ExitReason.TARGET_2, plan.target2, later && open > t2); break }
                if (target) {
                    reachedT1 = true
                    // Close is the last price of the candle: if it is back below T1, the fall-back rule fired.
                    if (close < t1) { expected = ExpectedExit(ExitReason.TARGET_1_FALLBACK, plan.target1, c.time); break }
                }
            } else {
                val up = hi >= t2
                val down = lo < t1
                if (up && down) return Evaluation(Compliance.INCOMPLETE, null, true, false, false,
                    "T2 and the T1 fall-back were both touched in the candle at ${c.time}; finer price data is needed.")
                if (up) { reachedT2 = true; expected = exitOn(c, ExitReason.TARGET_2, plan.target2, later && open > t2); break }
                if (down) { expected = exitOn(c, ExitReason.TARGET_1_FALLBACK, plan.target1, later && open < t1); break }
            }
        }

        if (exit == null) {
            return if (expected == null) Evaluation(Compliance.OPEN, null, reachedT1, reachedT2, hitStop, "Trade is open; no exit condition has been met yet.")
            else Evaluation(Compliance.OPEN, expected, reachedT1, reachedT2, hitStop,
                "Exit condition ${expected.reason.label()} was met at ${expected.candleTime}; the position should be closed at ${expected.price}.")
        }
        if (path.isEmpty() || path.last().time.isBefore(exit.time.minusSeconds(24 * 3600L)) && expected == null) {
            return Evaluation(Compliance.INCOMPLETE, expected, reachedT1, reachedT2, hitStop, "Price history does not cover the period up to the exit.")
        }
        if (expected == null) {
            return Evaluation(Compliance.VIOLATION, null, reachedT1, reachedT2, hitStop,
                "Exited at ${exit.price} before stop-loss, T1 fall-back or T2 was triggered.")
        }
        val diffPct = expected.distancePct(exit.price)
        val timely = !exit.time.isBefore(expected.candleTime) && path.none { it.time.isAfter(expected.candleTime) && !it.time.isAfter(exit.time) }
        return when {
            !timely && exit.time.isBefore(expected.candleTime) -> Evaluation(Compliance.VIOLATION, expected, reachedT1, reachedT2, hitStop,
                "Exited before the ${expected.reason.label()} condition occurred.")
            !timely -> Evaluation(Compliance.VIOLATION, expected, reachedT1, reachedT2, hitStop,
                "Exit was late: ${expected.reason.label()} triggered at ${expected.candleTime} but the position was held longer.")
            diffPct > tol -> Evaluation(Compliance.VIOLATION, expected, reachedT1, reachedT2, hitStop,
                expected.differs(exit.price, diffPct))
            else -> Evaluation(Compliance.COMPLIANT, expected, reachedT1, reachedT2, hitStop,
                "Exited at ${exit.price} per ${expected.reason.label()} rule." + expected.gapNote())
        }
    }

    /** [openedPast]: only for candles after the entry one, whose open can be from before the entry. */
    private fun exitOn(c: Candle, reason: ExitReason, level: Paise, openedPast: Boolean) =
        ExpectedExit(reason, level, c.time, if (openedPast) Paise.ofRupees(c.open) else null)

    private fun ExpectedExit.differs(actual: Paise, pct: Double) =
        "Exit price $actual differs from the rule price ${opened ?: price} by ${"%.2f".format(Locale.ROOT, pct)}%." + gapNote()

    private fun ExpectedExit.gapNote() = opened?.let { " The price opened at $it, already past the rule price $price." }.orEmpty()

    private fun ExitReason.label() = when (this) {
        ExitReason.STOP_LOSS -> "stop-loss"
        ExitReason.TARGET_1_FALLBACK -> "T1 fall-back"
        ExitReason.TARGET_2 -> "T2"
    }
}
