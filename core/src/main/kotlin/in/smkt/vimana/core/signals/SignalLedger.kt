package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.money.Paise
import java.time.Instant

/** A signal with its outcome, as stored in the ledger. */
data class ScoredSignal(val signal: Signal, val outcome: Outcome)

/**
 * Applies "one active signal per underlying and kind": a signal issued while an earlier one of the
 * same kind (futures, or bought options) on the same underlying is still waiting or live is logged
 * as not taken, never counted as a second trade.
 * Final outcomes passed in [locked] are kept as they are: a closed result is never re-scored.
 */
object SignalLedger {
    fun resolve(
        signals: List<Signal>,
        locked: Map<Long, Outcome>,
        score: (Signal) -> Outcome,
    ): List<ScoredSignal> {
        val busyUntil = mutableMapOf<String, Instant?>() // null = still active with no end yet
        return signals.sortedWith(compareBy({ it.issuedAt }, { it.id })).map { s ->
            // v3.0: one active idea per underlying and kind. v3.1: per mode as well, so Pre, Live and Post can be compared.
            val u = s.instrument.underlying.uppercase() + (if (s.isOption) ":OPT" else ":FUT") +
                if (s.rules == RuleVersion.V3_0) "" else ":${s.source.name}"
            val kept = locked[s.id]?.takeIf { it.isFinal }
            val blocked = u in busyUntil && busyUntil[u].let { it == null || it > s.issuedAt }
            val outcome = when {
                kept != null -> kept
                blocked -> Outcome.NotTaken("Another ${s.instrument.underlying} signal was active")
                else -> score(s)
            }
            activeUntil(s, outcome)?.let { busyUntil[u] = it.value }
            ScoredSignal(s, outcome)
        }
    }

    /** How long a signal occupies its underlying; null when it never did. Wrapped so "open-ended" can be null. */
    private fun activeUntil(s: Signal, o: Outcome): Holder? = when (o) {
        is Outcome.Closed -> Holder(o.exitTime)
        is Outcome.Ambiguous -> Holder(o.time)
        is Outcome.Waiting, is Outcome.Live -> Holder(null)
        is Outcome.Expired, is Outcome.Invalidated, is Outcome.Unscored, is Outcome.NotTaken -> null
    }.takeIf { s.source != SignalSource.POST_MARKET_DRAFT || s.rules != RuleVersion.V3_0 }

    private data class Holder(val value: Instant?)
}

/** Totals for one group of closed signals. */
data class Scorecard(
    val trades: Int,
    val wins: Int,
    val winRate: Double?,
    /** Wilson 95% interval for the win rate. */
    val winRateLow: Double?,
    val winRateHigh: Double?,
    val net: Paise,
    val profitFactor: Double?,
    val averageR: Double?,
    val maxDrawdown: Paise,
    val unscored: Int,
    val notTaken: Int,
    val losses: Int = 0,
    val gross: Paise = Paise.ZERO,
    val fees: Paise = Paise.ZERO,
    val slippage: Paise = Paise.ZERO,
    /** Left out of win rate and P&L because one bar reached both stop and Target 2. */
    val ambiguous: Int = 0,
    /** Ideas whose entry was reached, out of ideas that either triggered or expired untriggered. */
    val triggered: Int = 0,
    val expiredUntriggered: Int = 0,
) {
    val triggerRate: Double? get() = (triggered + expiredUntriggered).takeIf { it > 0 }?.let { triggered.toDouble() / it }

    companion object {
        private const val Z = 1.96

        fun of(items: List<ScoredSignal>): Scorecard {
            val closed = items.mapNotNull { it.outcome as? Outcome.Closed }.sortedBy { it.exitTime }
            val n = closed.size
            val wins = closed.count { it.net.value > 0 }
            val gains = closed.filter { it.net.value > 0 }.sumOf { it.net.value }
            val losses = -closed.filter { it.net.value < 0 }.sumOf { it.net.value }
            var peak = 0L
            var equity = 0L
            var dd = 0L
            closed.forEach { equity += it.net.value; peak = maxOf(peak, equity); dd = maxOf(dd, peak - equity) }
            val (lo, hi) = wilson(wins, n)
            return Scorecard(
                trades = n,
                wins = wins,
                winRate = if (n > 0) wins.toDouble() / n else null,
                winRateLow = lo,
                winRateHigh = hi,
                net = Paise(closed.sumOf { it.net.value }),
                profitFactor = if (losses > 0) gains.toDouble() / losses else null,
                averageR = if (n > 0) closed.sumOf { it.r } / n else null,
                maxDrawdown = Paise(dd),
                unscored = items.count { it.outcome is Outcome.Unscored },
                notTaken = items.count { it.outcome is Outcome.NotTaken },
                losses = closed.count { it.net.value < 0 },
                gross = Paise(closed.sumOf { it.gross.value }),
                fees = Paise(closed.sumOf { it.costs.fees.value }),
                slippage = Paise(closed.sumOf { it.costs.slippage.value }),
                ambiguous = items.count { it.outcome is Outcome.Ambiguous },
                triggered = items.count { it.outcome is Outcome.Closed || it.outcome is Outcome.Live || it.outcome is Outcome.Ambiguous },
                expiredUntriggered = items.count { it.outcome is Outcome.Expired },
            )
        }

        fun wilson(wins: Int, n: Int): Pair<Double?, Double?> {
            if (n == 0) return null to null
            val p = wins.toDouble() / n
            val z2 = Z * Z
            val denom = 1 + z2 / n
            val centre = (p + z2 / (2 * n)) / denom
            val half = Z * kotlin.math.sqrt(p * (1 - p) / n + z2 / (4.0 * n * n)) / denom
            return (centre - half).coerceAtLeast(0.0) to (centre + half).coerceAtMost(1.0)
        }
    }
}
