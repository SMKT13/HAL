package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Candle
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

/** Result of scoring one signal against 1-minute candles of its contract. */
sealed interface Outcome {
    /** Still waiting for price to reach the entry zone; candles end before validity does. */
    data object Waiting : Outcome

    /** [entryPrice] is null for an option whose own bar at the entry minute is not stored yet. */
    data class Live(val entryTime: Instant, val entryPrice: Paise?) : Outcome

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
    ) : Outcome

    /** Validity ended without the entry zone being reached. */
    data object Expired : Outcome

    /** Price opened beyond the stop before any fill, so the idea was void. */
    data class Invalidated(val time: Instant) : Outcome

    /** Too few candles to score honestly. */
    data class Unscored(val completeness: Double) : Outcome

    data class NotTaken(val why: String) : Outcome

    val isFinal: Boolean get() = this !is Waiting && this !is Live
}

/**
 * Scores a signal under the rules it was issued with. Pure and deterministic, so the same inputs always
 * give the same result; replaying another [RuleVersion] means scoring a copy of the signal.
 *
 * Fill rules:
 * - Entry is a limit at the far edge of the zone; a bar that opens inside or better fills at its open.
 *   Entries are allowed only until [RuleVersion.entryCutoff] of the last valid session.
 * - In the entry bar only the stop can be hit (stop is assumed first).
 * - A stop fills at the worse of the stop and the bar's open, so gaps are counted.
 * - Targets count only when price trades at least one tick beyond them.
 * - Once Target 1 is passed, the stop moves to Target 1 from the next bar.
 * - Stop is checked before targets within a bar.
 * - No end-of-day exit. A trade still open on the contract's expiry day closes at that day's last bar.
 */
object SignalScorer {
    val IST: ZoneId = ZoneId.of("Asia/Kolkata")
    private val OPEN = LocalTime.of(9, 15)
    private val CLOSE = LocalTime.of(15, 30)

    /**
     * [candles] are the bars the levels are read from (the future). For an option signal, [optionBars]
     * are the option's own bars and give the fill prices: the option bar's close in the minute of the
     * event, or the next bar's open within [OPTION_GAP] if that minute has none; otherwise unscored.
     */
    fun score(signal: Signal, candles: List<Candle>, costPerTrade: Paise = Paise.ZERO, optionBars: List<Candle> = emptyList()): Outcome {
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
        val expired = expiry != null && bars.any { date(it.time) > expiry }
        val raw = trade(signal, entryWindow, entryOver, held, expired, bars, costPerTrade)
        return if (signal.isOption) toOption(signal, raw, optionBars.sortedBy { it.time }, costPerTrade) else raw
    }

    @Suppress("ReturnCount")
    private fun toOption(s: Signal, raw: Outcome, bars: List<Candle>, cost: Paise): Outcome {
        fun at(t: Instant): Long? {
            bars.firstOrNull { it.time == t }?.let { return rp(it.close) }
            val next = bars.firstOrNull { it.time > t && !it.time.isAfter(t.plus(OPTION_GAP)) } ?: return null
            return rp(next.open)
        }
        return when (raw) {
            is Outcome.Live -> Outcome.Live(raw.entryTime, at(raw.entryTime)?.let(::Paise))
            is Outcome.Closed -> {
                val entry = at(raw.entryTime)
                val exit = at(raw.exitTime)
                val completeness = minOf(raw.completeness, completeness(bars, s.issuedAt, raw.exitTime))
                if (entry == null || exit == null || completeness < s.rules.minCompleteness) return Outcome.Unscored(completeness)
                val gross = Paise((exit - entry) * s.units)
                val net = gross - cost
                val risk = entry * s.units
                Outcome.Closed(raw.entryTime, Paise(entry), raw.exitTime, Paise(exit), raw.reason, gross, net,
                    if (risk > 0) net.value.toDouble() / risk else 0.0, completeness)
            }
            else -> raw
        }
    }

    @Suppress("ReturnCount", "LongParameterList", "CyclomaticComplexMethod")
    private fun trade(
        s: Signal, entryWindow: List<Candle>, entryOver: Boolean, held: List<Candle>, expired: Boolean, all: List<Candle>, cost: Paise,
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
        if (entryBar == null) return if (entryOver) Outcome.Expired else Outcome.Waiting
        val tick = s.rules.tick.value
        fun beyond(c: Candle, level: Long) = if (long) rp(c.high) >= level + tick else rp(c.low) <= level - tick
        var stop = s.stop.value
        var trailing = false
        val start = held.indexOf(entryBar)
        if (start < 0) return Outcome.NotTaken("Contract had expired")
        for (i in start until held.size) {
            val c = held[i]
            val hitStop = if (long) rp(c.low) <= stop else rp(c.high) >= stop
            if (hitStop) {
                val px = if (i == start) stop else if (long) minOf(stop, rp(c.open)) else maxOf(stop, rp(c.open))
                return closed(s, entryBar.time, entry, c.time, px, if (trailing) ExitReason.TRAIL_T1 else ExitReason.STOP, all, cost)
            }
            if (i == start) continue
            if (beyond(c, s.target2.value)) return closed(s, entryBar.time, entry, c.time, s.target2.value, ExitReason.TARGET2, all, cost)
            if (!trailing && beyond(c, s.target1.value)) { trailing = true; stop = s.target1.value }
        }
        if (!expired) return Outcome.Live(entryBar.time, Paise(entry))
        val last = held.last()
        return closed(s, entryBar.time, entry, last.time, rp(last.close), ExitReason.EXPIRY, all, cost)
    }

    private fun closed(
        s: Signal, entryTime: Instant, entry: Long, exitTime: Instant, exit: Long, reason: ExitReason, all: List<Candle>, cost: Paise,
    ): Outcome {
        val completeness = completeness(all, s.issuedAt, exitTime)
        if (completeness < s.rules.minCompleteness) return Outcome.Unscored(completeness)
        val perUnit = if (s.levelSide == Direction.LONG) exit - entry else entry - exit
        val gross = Paise(perUnit * s.units)
        val net = gross - cost
        val risk = kotlin.math.abs(entry - s.stop.value) * s.units
        val r = if (risk > 0) net.value.toDouble() / risk else 0.0
        return Outcome.Closed(entryTime, Paise(entry), exitTime, Paise(exit), reason, gross, net, r, completeness)
    }

    /**
     * Share of expected one-minute bars present between [from] and [to], counting only session minutes
     * (09:15–15:30 IST) on days that have at least one bar (holidays have none, so they are not expected).
     */
    fun completeness(candles: List<Candle>, from: Instant, to: Instant): Double {
        val inRange = candles.filter { it.time >= from && it.time <= to }
        val days = inRange.map { date(it.time) }.distinct()
        if (days.isEmpty()) return 0.0
        val expected = days.sumOf { d -> sessionMinutes(d, from, to) }
        return if (expected <= 0) 1.0 else (inRange.map { it.time }.distinct().size.toDouble() / expected).coerceAtMost(1.0)
    }

    private fun sessionMinutes(d: LocalDate, from: Instant, to: Instant): Long {
        val start = maxOf(d.atTime(OPEN).atZone(IST).toInstant(), from)
        val stop = minOf(d.atTime(CLOSE).atZone(IST).toInstant(), to.plusSeconds(MINUTE))
        return Duration.between(start, stop).toMinutes().coerceAtLeast(0)
    }

    private const val MINUTE = 60L
    private val OPTION_GAP: Duration = Duration.ofMinutes(5)
    private const val PAISE_PER_RUPEE = 100.0

    private fun date(t: Instant): LocalDate = t.atZone(IST).toLocalDate()

    private fun rp(rupees: Double): Long = (rupees * PAISE_PER_RUPEE).roundToLong()
}
