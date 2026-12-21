package `in`.smkt.vimana.ui.portfolio

import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.RiskSize
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.core.strategy.TrendSignal.Action
import `in`.smkt.vimana.core.strategy.TrendSignal.Exposure
import `in`.smkt.vimana.data.PortfolioState
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/** Text for the "Exit and re-entry" card, kept apart from Compose so it can be tested. */
internal object TrendView {
    private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    /**
     * The open HAL book's direction from its net delta. When an option has no delta (no IV in the chain), only
     * futures and shares are counted and the second value is true, so the card can say so.
     */
    fun exposure(p: PortfolioState): Pair<Exposure, Boolean> {
        val hal = p.legs.filter { it.position.instrument.underlying == MarketKeys.UNDERLYING }
        val linear = hal.filter { it.position.instrument.type == InstrumentType.FUTURE || it.position.instrument.type == InstrumentType.EQUITY }
            .sumOf { it.position.netQty }
        return exposure(p.netDelta, hal.isNotEmpty(), linear)
    }

    fun exposure(netDelta: Double?, hasHalLegs: Boolean, linearQty: Int): Pair<Exposure, Boolean> {
        val fromDelta = TrendSignal.exposureOf(netDelta)
        return when {
            fromDelta != null -> fromDelta to false
            !hasHalLegs -> Exposure.FLAT to false
            else -> (TrendSignal.exposureOf(linearQty.toDouble()) ?: Exposure.FLAT) to true
        }
    }

    fun price(x: Double): String = "₹" + IndianFormat.price(Paise.ofRupees(x))

    fun rupees(x: Double): String = IndianFormat.rupees(Paise(x.roundToLong() * PAISE), showPaise = false, signed = true)

    fun date(s: TrendSignal) = s.asOf.format(DAY)

    fun headline(s: TrendSignal): String = when (s.action) {
        Action.HOLD -> if (s.exposure == Exposure.LONG) "Hold the long: HAL's trend is up" else "Hold the short: HAL's trend is down"
        Action.EXIT -> if (s.exposure == Exposure.LONG) "Exit signal: HAL's trend turned down" else "Exit signal: HAL's trend turned up against your short"
        Action.RE_ENTER -> "Re-entry allowed: HAL's trend is up"
        Action.WAIT -> "Wait: HAL's trend is down, no long re-entry yet"
    }

    /** Why, with the date the trend last changed. */
    fun reason(s: TrendSignal): String {
        val dir = if (s.trendUp) "above" else "below"
        val since = s.since?.let { d -> " since ${d.format(DAY)}" + (s.sinceClose?.let { " (close ${price(it)})" } ?: "") } ?: ""
        return "20-day average ${price(s.emaFast)} is $dir the 50-day ${price(s.emaSlow)}$since, " +
            String.format(Locale.ROOT, "%.1f%% apart.", kotlin.math.abs(s.gapPct))
    }

    /** What would change the signal, in plain words. */
    fun next(s: TrendSignal): String = when (s.action) {
        Action.HOLD, Action.RE_ENTER -> if (s.trendUp) "Exit when the 20-day average closes below the 50-day." else
            "Exit the short when the 20-day average closes back above the 50-day."
        Action.EXIT -> if (s.trendUp) "Short side has no re-entry in this rule; it is tested for longs only." else
            "Re-enter long when the 20-day average closes back above the 50-day."
        Action.WAIT -> "Re-enter long when the 20-day average closes back above the 50-day."
    }

    /** The early-warning line, with what the open book would lose to it. Null while the trend is down. */
    fun warning(s: TrendSignal, netDelta: Double?): String? {
        val line = s.warningLine ?: return null
        val away = TrendSignal.pctAway(s.close, line)
        val book = netDelta?.takeIf { s.exposure == Exposure.LONG }
            ?.let { " Your book would move about ${rupees(TrendSignal.bookMove(it, s.close, line))} by then (net delta)." } ?: ""
        return if (s.belowWarning) {
            "HAL closed below the warning line ${price(line)}. On futures, consider cutting size; the trend signal itself has not changed.$book"
        } else {
            String.format(Locale.ROOT, "Warning line %s, %.1f%% below the close (3 × ATR under the highest close since the trend turned up).",
                price(line), away) + book
        }
    }

    /** The sizing sentence, or why there is none. Null when no capital is set. */
    fun size(s: TrendSignal, r: RiskSize?, capitalSet: Boolean): String? = when {
        !capitalSet -> null
        !s.trendUp -> "No size while the trend is down: the rule has no long entry."
        r == null -> "No size: HAL closed below the warning line, so there is no room left to it."
        else -> buildString {
            // Shares in Indian grouping (1,23,456) like every other figure in the app.
            append(String.format(Locale.ROOT, "For %s%% risk (%s of %s) to the warning line %s: about %s shares.",
                pct(r.riskPct), rupeesPlain(r.budget), rupeesPlain(r.capital), price(r.stop), IndianFormat.group(r.shares)))
            val lot = r.lotSize; val perLot = r.perLot; val lotPct = r.oneLotPct
            if (lot != null && perLot != null && lotPct != null) {
                append(String.format(Locale.ROOT, " One lot (%d) risks %s, %.1f%% of capital", lot, rupeesPlain(perLot), lotPct))
                val lots = r.lots ?: 0
                append(if (lots >= 1) ", so up to $lots lot${if (lots == 1L) "" else "s"} fits." else ", more than the budget: use shares or a spread.")
            }
        }
    }

    fun history(h: TrendSignal.RuleHistory): String = String.format(
        Locale.ROOT,
        "On stored HAL history (%s to %s), this rule made %+.0f%% in %d trades (%d won) with a worst fall of %.0f%%. " +
            "Holding made %+.0f%% with a worst fall of %.0f%%.",
        h.from.format(DAY), h.to.format(DAY), h.rulePct, h.trades, h.wins, h.ruleWorstPct, h.holdPct, h.holdWorstPct,
    )

    private const val PAISE = 100L
}

internal fun pct(x: Double) = String.format(Locale.ROOT, "%.2f", x).trimEnd('0').trimEnd('.')

private fun rupeesPlain(x: Double): String = IndianFormat.rupees(Paise.ofRupees(x.roundToLong().toDouble()), showPaise = false)
