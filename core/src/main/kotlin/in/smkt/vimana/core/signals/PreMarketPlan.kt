package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.indicators.Indicators
import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToLong

/** Previous-session floor pivots of the traded contract. Prices in rupees. */
data class Levels(
    val pivot: Double, val r1: Double, val r2: Double, val s1: Double, val s2: Double,
    val prevHigh: Double, val prevLow: Double, val prevClose: Double,
) {
    companion object {
        fun from(prev: Candle): Levels {
            val p = (prev.high + prev.low + prev.close) / 3
            val range = prev.high - prev.low
            return Levels(p, 2 * p - prev.low, p + range, 2 * p - prev.high, p - range, prev.high, prev.low, prev.close)
        }
    }
}

enum class Bias(val label: String) { LONG("Long"), SHORT("Short"), NO_TRADE("No trade") }

data class Briefing(
    val bias: Bias,
    val levels: Levels?,
    val sma20: Double?,
    val regime: String?,
    val reasons: List<String>,
    val signal: Signal?,
    /** Bought ATM monthly option on the same view: CE when long, PE when short. */
    val optionSignal: Signal? = null,
)

/**
 * The v3.0 pre-market rule. Frozen for the forward test: changing any number here means a new
 * [RuleVersion]. Shorts are off in v3.0, so the only outcomes are a long or no trade.
 *
 * - Levels: floor pivots from the contract's previous daily bar.
 * - Long bias: spot closed above its 20-day average and the contract closed above its pivot.
 * - Entry zone: pivot to pivot + 10% of the previous range (a limit order, so allowed before 09:30).
 * - Stop S1, Target 1 R1, Target 2 R2. No trade if reward to T1 is less than the risk.
 * - Short bias (spot below its average and contract below its pivot) mirrors this: zone pivot − 10% of
 *   range to pivot, stop R1, targets S1 and S2. Short futures are off in v3.0, but a bought PE is allowed.
 * - Options: the at-the-money strike (nearest to the contract's previous close) of the same monthly
 *   expiry, bought, using the future's levels.
 */
object PreMarketPlan {
    private const val SMA = 20
    private const val ZONE_FRACTION = 0.10
    private const val MIN_REWARD_RISK = 1.0
    private const val ATR = 14
    private const val VOLATILE_MULT = 1.5
    private const val TREND_PCT = 2.0
    private const val PERCENT = 100.0

    @Suppress("ReturnCount", "LongParameterList", "CyclomaticComplexMethod")
    fun build(
        id: Long,
        contract: Instrument,
        contractDaily: List<Candle>,
        spotDaily: List<Candle>,
        issuedAt: Instant,
        rules: RuleVersion = RuleVersion.V3_0,
        strikes: List<Paise> = emptyList(),
    ): Briefing {
        val prev = contractDaily.lastOrNull()
        val spotCloses = spotDaily.map { it.close }
        val sma = Indicators.sma(spotCloses, SMA).lastOrNull()
        val regime = regime(spotDaily, sma)
        if (prev == null || sma == null) {
            return Briefing(Bias.NO_TRADE, prev?.let(Levels::from), sma, regime,
                listOf("Not enough stored daily history (need the contract's last session and $SMA spot sessions)."), null)
        }
        val lv = Levels.from(prev)
        val spot = spotCloses.last()
        val reasons = mutableListOf<String>()
        reasons += "Spot ${fmt(spot)} is ${if (spot > sma) "above" else "below"} its 20-day average ${fmt(sma)}."
        reasons += "Contract closed ${fmt(lv.prevClose)}, ${if (lv.prevClose > lv.pivot) "above" else "below"} its pivot ${fmt(lv.pivot)}."
        val bias = when {
            spot > sma && lv.prevClose > lv.pivot -> Bias.LONG
            spot < sma && lv.prevClose < lv.pivot -> Bias.SHORT
            else -> Bias.NO_TRADE
        }
        if (bias == Bias.NO_TRADE) {
            reasons += "Signals disagree, so no trade."
            return Briefing(bias, lv, sma, regime, reasons, null)
        }
        val dir = if (bias == Bias.LONG) Direction.LONG else Direction.SHORT
        val z = zone(lv, dir, rules.tick.value)
        if (z == null) {
            reasons += "Reward to Target 1 is less than the risk to the stop, so no trade."
            return Briefing(bias, lv, sma, regime, reasons, null)
        }
        val (lo, hi, stop, t1, t2) = z
        val common = { inst: Instrument, side: Direction, sigId: Long, levelsOn: Instrument?, why: String ->
            Signal(sigId, inst, side, Paise(lo), Paise(hi), Paise(stop), Paise(t1), Paise(t2), Validity.INTRADAY,
                SignalSource.PRE_MARKET, issuedAt, rules, regime, (reasons + why).joinToString(" "), levelsOn, dir)
        }
        val fut = if (dir == Direction.LONG) common(contract, Direction.LONG, id, null, "Long from the pivot zone, stop S1, targets R1 and R2.") else null
        if (dir == Direction.SHORT) reasons += "Short futures are off in ${rules.id}; the PE suggestion uses the same levels."
        val strike = strikes.minByOrNull { abs(it.value - rp(lv.prevClose)) }
        val option = strike?.let {
            val type = if (dir == Direction.LONG) InstrumentType.CALL else InstrumentType.PUT
            val opt = Instrument(contract.underlying, type, contract.expiry, it, contract.lotSize)
            common(opt, Direction.LONG, id + 1, contract,
                "Buy ${opt.label} (at the money) when the future reaches the zone; exits follow the future's levels.")
        }
        if (fut != null) reasons += "Long from the pivot zone, stop S1, targets R1 and R2."
        return Briefing(bias, lv, sma, regime, reasons, fut, option)
    }

    private data class Zone(val lo: Long, val hi: Long, val stop: Long, val t1: Long, val t2: Long)

    /** Entry zone and exits in paise for [dir], or null if reward to T1 is under [MIN_REWARD_RISK] times the risk. */
    private fun zone(lv: Levels, dir: Direction, tick: Long): Zone? {
        val band = ZONE_FRACTION * (lv.prevHigh - lv.prevLow)
        val z = if (dir == Direction.LONG) {
            val lo = round(lv.pivot, tick)
            Zone(lo, round(lv.pivot + band, tick).coerceAtLeast(lo), round(lv.s1, tick), round(lv.r1, tick), round(lv.r2, tick))
        } else {
            val hi = round(lv.pivot, tick)
            Zone(round(lv.pivot - band, tick).coerceAtMost(hi), hi, round(lv.r1, tick), round(lv.s1, tick), round(lv.s2, tick))
        }
        val risk = if (dir == Direction.LONG) z.hi - z.stop else z.stop - z.lo
        val reward = if (dir == Direction.LONG) z.t1 - z.hi else z.lo - z.t1
        val ordered = if (dir == Direction.LONG) z.stop < z.lo && z.t2 >= z.t1 else z.stop > z.hi && z.t2 <= z.t1
        return z.takeIf { ordered && risk > 0 && reward > 0 && reward.toDouble() / risk >= MIN_REWARD_RISK }
    }

    private fun rp(rupees: Double): Long = (rupees * PERCENT).roundToLong()

    /** Volatile if the last range exceeds 1.5× the 14-day average range; trending if spot is over 2% from its 20-day average. */
    fun regime(spotDaily: List<Candle>, sma: Double?): String? {
        if (spotDaily.size <= ATR || sma == null) return null
        val ranges = spotDaily.takeLast(ATR + 1).map { it.high - it.low }
        val avg = ranges.dropLast(1).average()
        val last = spotDaily.last()
        return when {
            ranges.last() > VOLATILE_MULT * avg -> "Volatile"
            abs(last.close - sma) / sma * PERCENT > TREND_PCT -> "Trending"
            else -> "Ranging"
        }
    }

    private fun round(rupees: Double, tick: Long): Long = ((rupees * PERCENT) / tick).roundToLong() * tick

    private fun fmt(v: Double) = "₹" + String.format(java.util.Locale.ROOT, "%,.2f", v)
}
