package `in`.smkt.vimana.data.ask

import `in`.smkt.vimana.core.analysis.Comparison
import `in`.smkt.vimana.core.analysis.EventOutcome
import `in`.smkt.vimana.core.analysis.EventStudy
import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.analysis.PriceHistory
import `in`.smkt.vimana.core.analysis.VersusIndex
import `in`.smkt.vimana.core.money.IndianFormat
import java.util.Locale

/** Facts for Ask's Price history topic, formatted from values the shared engines already worked out. */
internal object AskHistory {
    fun lines(h: PriceHistory, m: MoveRanges?, vs: VersusIndex?, e: EventStudy?): List<String> =
        falls(h) + years(h) + m?.let(::moves).orEmpty() +
            listOfNotNull(vs?.lastYear?.let { versus("Last year", it) }, vs?.all?.let { versus("Since ${it.from}", it) }) +
            e?.let(::events).orEmpty()

    private fun falls(h: PriceHistory): List<String> = buildList {
        add("Closing high ${rs(h.closingHigh)} on ${h.closingHighDate}; last close is ${pct(h.fromHighPct)} from it")
        add("Deepest fall from a closing high in the period: ${pct(h.deepestFallPct)}")
        h.falls.forEach { f ->
            add("Fall of ${pct(f.depthPct)} from ${f.peakDate} to ${f.troughDate}, " +
                (f.recoveredOn?.let { "back to the high on $it after ${f.sessionsToRecover} sessions" } ?: "not yet back to the high"))
        }
    }

    private fun years(h: PriceHistory): List<String> = buildList {
        h.years.forEach { y ->
            add("${y.year} (${y.from} to ${y.to}): return ${pct(y.returnPct)}, high ${rs(y.high)}, low ${rs(y.low)}, " +
                "max fall ${pct(y.worstFallPct)}" + (y.volatilityPct?.let { ", volatility ${"%.1f".format(Locale.ROOT, it)}%" } ?: ""))
        }
        h.months.maxByOrNull { it.returnPct }?.let { add("Best month ${it.month}: ${pct(it.returnPct)}") }
        h.months.minByOrNull { it.returnPct }?.let { add("Worst month ${it.month}: ${pct(it.returnPct)}") }
    }

    private fun moves(r: MoveRanges): List<String> = listOfNotNull(
        r.atr14?.let { "14-day average true range ${rs(it)}" },
        r.day.medianPct?.let { "Typical (median) daily move ±${"%.2f".format(Locale.ROOT, it)}%" },
        r.var95Pct?.let { "The worst 5% of days fell ${pct(it)} or more" },
        r.month.medianPct?.let { "Typical (median) move over 21 sessions ±${"%.1f".format(Locale.ROOT, it)}%" },
    )

    private fun events(s: EventStudy): List<String> = listOfNotNull(
        event("Heavy-volume days (volume over ${EventStudy.SPIKE_RATIO}× the 50-day average)", s.spikes),
        event("Closes above the prior 52-week high", s.breakouts),
        s.lastVolumeRatio?.let { "Last stored day's volume: ${"%.1f".format(Locale.ROOT, it)}× its 50-day average" },
    )

    private fun versus(label: String, c: Comparison) = buildString {
        append("$label against Nifty 50: HAL ${pct(c.stockPct)}, Nifty ${pct(c.indexPct)}")
        c.beta?.let { append(", beta ${"%.2f".format(Locale.ROOT, it)}") }
        c.correlation?.let { append(", correlation ${"%.2f".format(Locale.ROOT, it)}") }
        append("; on ${c.indexDownDays} days Nifty fell more than 1%")
        c.stockOnDownDaysPct?.let { append(", HAL averaged ${pct(it)}") }
        c.stockFellOnDownDaysPct?.let { append(" and fell on ${"%.0f".format(Locale.ROOT, it)}% of them") }
    }

    private fun event(label: String, o: EventOutcome): String {
        val avg = o.avgPct
        val up = o.higherPct
        return if (avg == null || up == null) {
            "$label: none with ${o.sessionsAhead} sessions after them"
        } else {
            "$label: ${o.count} days; ${o.sessionsAhead} sessions later HAL was higher ${"%.0f".format(Locale.ROOT, up)}% " +
                "of the time, by ${pct(avg)} on average"
        }
    }

    private fun pct(x: Double) = IndianFormat.percent(x)
    private fun rs(x: Double) = "₹" + "%,.2f".format(Locale.ROOT, x)
}
