package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.charges.ChargeBreakdown
import `in`.smkt.vimana.core.charges.FeeRates
import `in`.smkt.vimana.core.charges.FeeSegment
import `in`.smkt.vimana.core.charges.FnoCharges
import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.MarketHours
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToLong

enum class ExitReason(val label: String) {
    TARGET2("Target 2"), STOP("Stop-loss"), TRAIL_T1("Trailed stop at T1"), EXPIRY("Contract expiry"), MANUAL("Your exit"),
}

/** Costs deducted from one closed trade. */
data class TradeCosts(val fees: Paise, val slippage: Paise, val breakdown: ChargeBreakdown? = null) {
    val total: Paise get() = fees + slippage

    companion object { val NONE = TradeCosts(Paise.ZERO, Paise.ZERO) }
}

/** Works out the costs of a closed trade from its buy and sell prices (per unit) and quantity. */
fun interface CostModel {
    fun costs(buy: Paise, sell: Paise, units: Int, isOption: Boolean, day: LocalDate): TradeCosts

    companion object {
        /** v3.0: one flat amount, recorded as fees. */
        fun flat(perTrade: Paise) = CostModel { _, _, _, _, _ -> TradeCosts(perTrade, Paise.ZERO) }

        /**
         * v3.1: NSE charges from the [schedule] row in force on the trade day, plus [slippageTicks] ticks per
         * side. If no row is in force, charges are zero and the breakdown says so (never guessed).
         */
        fun nse(schedule: List<FeeRates>, slippageTicks: Int, tick: Paise) = CostModel { buy, sell, units, isOption, day ->
            val seg = if (isOption) FeeSegment.OPT else FeeSegment.FUT
            val fees = FeeRates.inForce(schedule, seg, day)?.let { FnoCharges.roundTrip(it, buy, sell, units) }
            TradeCosts(fees?.total ?: Paise.ZERO, tick * (SIDES * slippageTicks * units).toLong(), fees)
        }

        private const val SIDES = 2
    }
}

/** Price excursion after entry, per unit, both ≥ 0: MFE = best move in favour, MAE = worst move against. */
data class Excursion(val mfe: Paise, val mae: Paise)

/** Result of scoring one signal against 1-minute candles of its contract. */
sealed interface Outcome {
    /** Still waiting for price to reach the entry zone; candles end before validity does. */
    data object Waiting : Outcome

    /** [entryPrice] is null for an option whose own bar at the entry minute is not stored yet. */
    data class Live(
        val entryTime: Instant,
        val entryPrice: Paise?,
        val t1HitAt: Instant? = null,
        val excursion: Excursion? = null,
    ) : Outcome

    data class Closed(
        val entryTime: Instant,
        val entryPrice: Paise,
        val exitTime: Instant,
        val exitPrice: Paise,
        val reason: ExitReason,
        val gross: Paise,
        val net: Paise,
        /** Net result in units of the risk taken at the actual entry. */
        val r: Double,
        val completeness: Double,
        val t1HitAt: Instant? = null,
        val excursion: Excursion? = null,
        val costs: TradeCosts = TradeCosts(gross - net, Paise.ZERO),
    ) : Outcome

    /** One bar reached both the stop and Target 2, so the result cannot be known from 1-minute bars (v3.1). */
    data class Ambiguous(val entryTime: Instant, val entryPrice: Paise, val time: Instant, val completeness: Double) : Outcome

    /** Validity ended without the entry zone being reached. */
    data object Expired : Outcome

    /** Price opened beyond the stop before any fill, so the idea was void. */
    data class Invalidated(val time: Instant) : Outcome

    /** Too few candles to score honestly. */
    data class Unscored(val completeness: Double) : Outcome

    data class NotTaken(val why: String) : Outcome

    val isFinal: Boolean get() = this !is Waiting && this !is Live
}

/** The Trade Tracker's state names for an [Outcome]. */
enum class TrackerState(val label: String) {
    PENDING("Pending"), TRIGGERED("Triggered"), T1_HIT("T1 hit"), T2_HIT("T2 hit"), SL_HIT("SL hit"),
    EXPIRY_EXIT("Expiry exit"), EXPIRED_UNTRIGGERED("Expired untriggered"), AMBIGUOUS("Ambiguous"),
    INVALIDATED("Invalidated"), NO_DATA("No data"), NOT_TAKEN("Not taken");

    companion object {
        /** A trade that trailed out at T1 is "T1 hit"; a stop before T1 is "SL hit". */
        fun of(o: Outcome): TrackerState = when (o) {
            Outcome.Waiting -> PENDING
            is Outcome.Live -> if (o.t1HitAt != null) T1_HIT else TRIGGERED
            is Outcome.Closed -> when (o.reason) {
                ExitReason.TARGET2 -> T2_HIT
                ExitReason.TRAIL_T1 -> T1_HIT
                ExitReason.STOP -> SL_HIT
                ExitReason.EXPIRY, ExitReason.MANUAL -> EXPIRY_EXIT
            }
            Outcome.Expired -> EXPIRED_UNTRIGGERED
            is Outcome.Ambiguous -> AMBIGUOUS
            is Outcome.Invalidated -> INVALIDATED
            is Outcome.Unscored -> NO_DATA
            is Outcome.NotTaken -> NOT_TAKEN
        }
    }
}

/**
 * Scores a signal under the rules it was issued with. Pure and deterministic, so the same inputs always
 * give the same result; replaying another [RuleVersion] means scoring a copy of the signal. Uses only
 * bars at or after the signal was issued, so there is no look-ahead.
 *
 * Fill rules:
 * - Entry is a limit at the far edge of the zone; a bar that opens inside or better fills at its open.
 *   Entries are allowed only until [RuleVersion.entryCutoff] of the last valid session.
 * - In the entry bar only the stop can be hit (stop is assumed first).
 * - A stop fills at the worse of the stop and the bar's open, so gaps are counted.
 * - Targets count only when price trades at least one tick beyond them.
 * - Once Target 1 is passed, the stop moves to Target 1 from the next bar.
 * - Stop is checked before targets within a bar; if one bar reaches both the stop and Target 2,
 *   [RuleVersion.ambiguity] decides (v3.0 stop first, v3.1 Ambiguous).
 * - No end-of-day exit. A trade still open on the contract's expiry day closes at that day's last bar.
 * - MFE and MAE are measured from the entry price over the bars the trade was open; the entry bar counts
 *   only towards MAE (its high or low may have come before the fill).
 */
object SignalScorer {
    val IST: ZoneId = ZoneId.of("Asia/Kolkata")

    /**
     * [candles] are the bars the levels are read from (the future). For an option signal, [optionBars]
     * are the option's own bars and give the fill prices: the option bar's close in the minute of the
     * event, or the next bar's open within [OPTION_GAP] if that minute has none; otherwise unscored.
     */
    fun score(
        signal: Signal, candles: List<Candle>, costPerTrade: Paise = Paise.ZERO, optionBars: List<Candle> = emptyList(),
        costModel: CostModel = CostModel.flat(costPerTrade),
        /** Bar length of [candles] in minutes: 1 (default), 30, or [DAILY_BAR] for daily bars (backtest lab only). */
        barMinutes: Int = 1,
        /**
         * The time scoring happens. Once its date is after the contract's expiry, an open trade closes at the
         * last bar on or before expiry and one never entered expires: an expired contract never gets later bars to show that. Null in replays.
         */
        asOf: Instant? = null,
    ): Outcome {
        if (!signal.isOption && signal.side == Direction.SHORT && !signal.rules.shortsEnabled) {
            return Outcome.NotTaken("Short futures signals are off in ${signal.rules.id}")
        }
        val bars = candles.filter { it.time >= signal.issuedAt }.sortedBy { it.time }
        val dates = bars.map { date(it.time) }.distinct()
        val sessions = if (signal.validity == Validity.INTRADAY) 1 else 2
        val cutoff = dates.getOrNull(sessions - 1)?.atTime(signal.rules.entryCutoff)?.atZone(IST)?.toInstant()
        val entryWindow = if (cutoff == null) bars else bars.filter { it.time < cutoff }
        val entryOver = cutoff != null && (bars.any { it.time >= cutoff } || dates.size > sessions)
        val expiry = signal.instrument.expiry
        val held = if (expiry == null) bars else bars.filter { date(it.time) <= expiry }
        val expired = expiry != null && (bars.any { date(it.time) > expiry } || (asOf != null && date(asOf) > expiry))
        val raw = trade(signal, entryWindow, entryOver, held, expired, bars, costModel, barMinutes)
        return if (signal.isOption) toOption(signal, raw, optionBars.filter { it.time >= signal.issuedAt }.sortedBy { it.time }, costModel) else raw
    }

    /** The option's price at [t]: that minute's close, or the next bar's open within [OPTION_GAP]; else null. */
    private fun optionPrice(bars: List<Candle>, t: Instant): Long? {
        bars.firstOrNull { it.time == t }?.let { return rp(it.close) }
        return bars.firstOrNull { it.time > t && !it.time.isAfter(t.plus(OPTION_GAP)) }?.let { rp(it.open) }
    }

    private fun toOption(s: Signal, raw: Outcome, bars: List<Candle>, model: CostModel): Outcome {
        fun at(t: Instant) = optionPrice(bars, t)
        // A bought option gains when its premium rises, whichever way the future's levels point.
        fun exc(from: Instant, entry: Long, to: Instant?) =
            excursion(bars.filter { it.time >= from && (to == null || it.time <= to) }, entry, long = true, entryTime = from)
        return when (raw) {
            is Outcome.Live -> {
                val entry = at(raw.entryTime)
                Outcome.Live(raw.entryTime, entry?.let(::Paise), raw.t1HitAt, entry?.let { exc(raw.entryTime, it, null) })
            }
            is Outcome.Closed -> {
                val entry = at(raw.entryTime)
                val exit = at(raw.exitTime)
                val completeness = minOf(raw.completeness, completeness(bars, s.issuedAt, raw.exitTime))
                if (entry == null || exit == null || completeness < s.rules.minCompleteness) Outcome.Unscored(completeness)
                else optionClosed(s, raw, entry, exit, completeness, model, exc(raw.entryTime, entry, raw.exitTime))
            }
            is Outcome.Ambiguous -> {
                val entry = at(raw.entryTime) ?: return Outcome.Unscored(raw.completeness)
                raw.copy(entryPrice = Paise(entry))
            }
            else -> raw
        }
    }

    @Suppress("LongParameterList")
    private fun optionClosed(s: Signal, raw: Outcome.Closed, entry: Long, exit: Long, completeness: Double, model: CostModel, exc: Excursion): Outcome {
        val gross = Paise((exit - entry) * s.units)
        val costs = model.costs(Paise(entry), Paise(exit), s.units, isOption = true, day = date(raw.exitTime))
        val net = gross - costs.total
        val risk = entry * s.units
        return Outcome.Closed(raw.entryTime, Paise(entry), raw.exitTime, Paise(exit), raw.reason, gross, net,
            if (risk > 0) net.value.toDouble() / risk else 0.0, completeness, raw.t1HitAt, exc, costs)
    }

    @Suppress("ReturnCount", "LongParameterList", "CyclomaticComplexMethod")
    private fun trade(
        s: Signal, entryWindow: List<Candle>, entryOver: Boolean, held: List<Candle>, expired: Boolean, all: List<Candle>, model: CostModel,
        barMinutes: Int,
    ): Outcome {
        val long = s.levelSide == Direction.LONG
        var entryBar: Candle? = null
        var entry = 0L
        for (c in entryWindow) {
            val open = rp(c.open)
            if (if (long) open <= s.stop.value else open >= s.stop.value) return Outcome.Invalidated(c.time)
            val touched = if (long) rp(c.low) <= s.entryHigh.value else rp(c.high) >= s.entryLow.value
            if (touched) {
                entryBar = c
                entry = if (long) minOf(open, s.entryHigh.value) else maxOf(open, s.entryLow.value)
                break
            }
        }
        if (entryBar == null) return if (entryOver || expired) Outcome.Expired else Outcome.Waiting
        val tick = s.rules.tick.value
        fun beyond(c: Candle, level: Long) = if (long) rp(c.high) >= level + tick else rp(c.low) <= level - tick
        var stop = s.stop.value
        var t1At: Instant? = null
        val start = held.indexOf(entryBar)
        if (start < 0) return Outcome.NotTaken("Contract had expired")
        val ctx = Ctx(s, entryBar.time, entry, all, model, barMinutes)
        for (i in start until held.size) {
            val c = held[i]
            val hitStop = if (long) rp(c.low) <= stop else rp(c.high) >= stop
            val hitT2 = i != start && beyond(c, s.target2.value)
            if (hitStop && hitT2 && s.rules.ambiguity == AmbiguityRule.MARK_AMBIGUOUS) {
                return Outcome.Ambiguous(entryBar.time, Paise(entry), c.time, completeness(all, s.issuedAt, c.time, barMinutes))
            }
            if (hitStop) {
                val px = if (i == start) stop else if (long) minOf(stop, rp(c.open)) else maxOf(stop, rp(c.open))
                return ctx.closed(held.subList(start, i + 1), c.time, px, if (t1At != null) ExitReason.TRAIL_T1 else ExitReason.STOP, t1At)
            }
            if (i == start) continue
            if (hitT2) return ctx.closed(held.subList(start, i + 1), c.time, s.target2.value, ExitReason.TARGET2, t1At ?: c.time)
            if (t1At == null && beyond(c, s.target1.value)) { t1At = c.time; stop = s.target1.value }
        }
        val path = held.subList(start, held.size)
        if (!expired) return Outcome.Live(entryBar.time, Paise(entry), t1At, excursion(path, entry, long, entryBar.time))
        val last = held.last()
        return ctx.closed(path, last.time, rp(last.close), ExitReason.EXPIRY, t1At)
    }

    private class Ctx(val s: Signal, val entryTime: Instant, val entry: Long, val all: List<Candle>, val model: CostModel, val barMinutes: Int) {
        fun closed(path: List<Candle>, exitTime: Instant, exit: Long, reason: ExitReason, t1At: Instant?): Outcome {
            val completeness = completeness(all, s.issuedAt, exitTime, barMinutes)
            if (completeness < s.rules.minCompleteness) return Outcome.Unscored(completeness)
            val long = s.levelSide == Direction.LONG
            val perUnit = if (long) exit - entry else entry - exit
            val gross = Paise(perUnit * s.units)
            val (buy, sell) = if (long) entry to exit else exit to entry
            val costs = model.costs(Paise(buy), Paise(sell), s.units, s.isOption, date(exitTime))
            val net = gross - costs.total
            val risk = kotlin.math.abs(entry - s.stop.value) * s.units
            val r = if (risk > 0) net.value.toDouble() / risk else 0.0
            return Outcome.Closed(entryTime, Paise(entry), exitTime, Paise(exit), reason, gross, net, r, completeness, t1At,
                excursion(path, entry, long, entryTime), costs)
        }
    }

    /** MFE/MAE per unit over [path]; the bar at [entryTime] counts only towards MAE. */
    fun excursion(path: List<Candle>, entry: Long, long: Boolean, entryTime: Instant): Excursion {
        var mfe = 0L
        var mae = 0L
        for (c in path) {
            val fav = if (long) rp(c.high) - entry else entry - rp(c.low)
            val adv = if (long) entry - rp(c.low) else rp(c.high) - entry
            if (c.time != entryTime) mfe = maxOf(mfe, fav)
            mae = maxOf(mae, adv)
        }
        return Excursion(Paise(mfe), Paise(mae))
    }

    /** Bar length that means one bar per session (daily candles). */
    const val DAILY_BAR = 375

    /**
     * Share of expected bars present between [from] and [to], counting only session minutes
     * (09:15–15:30 IST) on days that have at least one bar (holidays have none, so they are not expected).
     * Futures trade a little past 15:30; those bars are left out, or they would make up for missing ones.
     * [barMinutes] is the bar length: a 30-minute session part expects 30 one-minute bars or one 30-minute bar.
     */
    fun completeness(candles: List<Candle>, from: Instant, to: Instant, barMinutes: Int = 1): Double {
        val inRange = candles.filter { it.time >= from && it.time <= to && it.time.atZone(IST).toLocalTime() < MarketHours.CASH_CLOSE }
        val days = inRange.map { date(it.time) }.distinct()
        if (days.isEmpty()) return 0.0
        val step = barMinutes.coerceAtLeast(1).toLong()
        val expected = days.sumOf { d ->
            val m = sessionMinutes(d, from, to)
            if (step >= DAILY_BAR) minOf(m, 1L) else (m + step - 1) / step
        }
        return if (expected <= 0) 1.0 else (inRange.map { it.time }.distinct().size.toDouble() / expected).coerceAtMost(1.0)
    }

    private fun sessionMinutes(d: LocalDate, from: Instant, to: Instant): Long {
        val start = maxOf(d.atTime(MarketHours.OPEN).atZone(IST).toInstant(), from)
        val stop = minOf(d.atTime(MarketHours.CASH_CLOSE).atZone(IST).toInstant(), to.plusSeconds(MINUTE))
        return Duration.between(start, stop).toMinutes().coerceAtLeast(0)
    }

    private const val MINUTE = 60L
    private val OPTION_GAP: Duration = Duration.ofMinutes(5)
    private const val PAISE_PER_RUPEE = 100.0

    private fun date(t: Instant): LocalDate = t.atZone(IST).toLocalDate()

    private fun rp(rupees: Double): Long = (rupees * PAISE_PER_RUPEE).roundToLong()
}
