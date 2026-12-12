package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import java.time.Instant
import java.time.LocalTime

/** Where a suggestion came from. Only [PRE_MARKET] may open the day's trade in v3. */
enum class SignalSource(val label: String) {
    PRE_MARKET("Pre-market"),
    LIVE("Live (paper)"),
    POST_MARKET_DRAFT("Post-market draft"),
}

/** How long the entry order stays valid. Once filled, a trade is held until it exits (see [ExitRule]). */
enum class Validity(val label: String) { INTRADAY("Entry today until 15:20"), NEXT_SESSION("Entry until next session 15:20") }

/** How a trade is exited. v3.0 uses exactly one rule for the whole forward test. */
enum class ExitRule(val label: String) {
    /**
     * The owner's rule (12 Dec 2026): no end-of-day square-off. Exit at the stop or Target 2. Once price
     * trades past Target 1, Target 1 becomes the trailing stop. A trade still open on the contract's
     * expiry day is closed at that day's last bar.
     */
    T1_TRAIL_TO_T2("Stop, or T2; T1 becomes the stop once passed"),
}

/**
 * The rules a signal was issued under. Stored with every signal; a change creates a new [id] and never
 * re-scores signals issued under an older version.
 */
data class RuleVersion(
    val id: String,
    val exitRule: ExitRule,
    /** No new entries at or after this time. */
    val entryCutoff: LocalTime,
    /** Smallest price step; a target fills only if price trades at least one tick beyond it. */
    val tick: Paise,
    /** Minimum share of expected 1-minute candles present for a signal to be scored. */
    val minCompleteness: Double,
    val shortsEnabled: Boolean,
    val lots: Int,
) {
    companion object {
        @Suppress("MagicNumber")
        val V3_0 = RuleVersion(
            id = "v3.0",
            exitRule = ExitRule.T1_TRAIL_TO_T2,
            entryCutoff = LocalTime.of(15, 20),
            tick = Paise(5),
            minCompleteness = 0.95,
            shortsEnabled = false,
            lots = 1,
        )
    }
}

/**
 * A trade suggestion with fixed levels. For a futures signal the levels are in the contract's own price.
 * For a bought option ([levelsOn] set), the levels are in the future's price with [levelSide] as the
 * view (long for a CE, short for a PE), and the result is valued on the option's own prices.
 */
data class Signal(
    val id: Long,
    val instrument: Instrument,
    val side: Direction,
    val entryLow: Paise,
    val entryHigh: Paise,
    val stop: Paise,
    val target1: Paise,
    val target2: Paise,
    val validity: Validity,
    val source: SignalSource,
    val issuedAt: Instant,
    val rules: RuleVersion,
    val regime: String? = null,
    val reason: String = "",
    val levelsOn: Instrument? = null,
    val levelSide: Direction = side,
) {
    init {
        require(entryLow.value in 1..entryHigh.value) { "Entry zone must be low ≤ high" }
        require(levelsOn == null || (instrument.type.isOption && side == Direction.LONG)) { "Option signals are bought options only" }
        val long = levelSide == Direction.LONG
        require(if (long) stop < entryLow else stop > entryHigh) { "Stop must be beyond the entry zone" }
        require(if (long) target1 > entryHigh && target2 >= target1 else target1 < entryLow && target2 <= target1) {
            "Targets must be beyond the entry zone, Target 2 at or beyond Target 1"
        }
    }

    val units: Int get() = instrument.lotSize * rules.lots

    val isOption: Boolean get() = levelsOn != null

    /** Rupee risk for the configured lots if filled at the worst point of the entry zone (futures signals). */
    val riskAtStop: Paise
        get() = Paise(
            (if (side == Direction.LONG) entryHigh.value - stop.value else stop.value - entryLow.value) * units,
        )
}
