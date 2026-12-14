package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.analysis.DerivativesSummary
import `in`.smkt.vimana.core.indicators.Indicators
import `in`.smkt.vimana.core.market.Candle
import java.time.Instant
import java.util.Locale

/** One input to a briefing, with the formula behind it so the owner can check it. Null [value] = unavailable. */
/** One input a briefing used. [private] items (your positions) are only sent to an AI with your consent. */
data class InputItem(val label: String, val value: String?, val formula: String, val asOf: Instant?, val private: Boolean = false)

/** Everything a briefing looked at. Built only from stored data; a missing input is shown as unavailable. */
data class BriefingInputs(
    val items: List<InputItem>,
    val niftyChangePct: Double?,
    val peersUp: Int,
    val peersKnown: Int,
) {
    /** A one-line summary stored with each idea as part of its rationale. */
    fun rationale(): String = buildList {
        niftyChangePct?.let { add("NIFTY ${signed(it)}%") }
        if (peersKnown > 0) add("peers $peersUp/$peersKnown up")
        items.firstOrNull { it.label == "RSI 14" }?.value?.let { add("RSI $it") }
        items.firstOrNull { it.label == "PCR (OI)" }?.value?.let { add("PCR $it") }
        items.firstOrNull { it.label == "Max pain" }?.value?.let { add("max pain $it") }
        items.firstOrNull { it.label == "Futures basis" }?.value?.let { add("basis $it") }
    }.joinToString("; ")

    companion object {
        private const val SMA_SHORT = 20
        private const val SMA_LONG = 50
        private const val RSI = 14
        private const val ATR = 14
        /** About three months of trading days. */
        private const val THREE_MONTHS = 63

        @Suppress("LongParameterList")
        fun build(
            spotDaily: List<Candle>,
            spotAsOf: Instant?,
            niftyChangePct: Double?,
            niftyAsOf: Instant?,
            peers: Map<String, Double?>,
            peersAsOf: Instant?,
            derivatives: DerivativesSummary?,
            positions: List<String>,
        ): BriefingInputs {
            val items = technicals(spotDaily, spotAsOf).toMutableList()
            fun add(label: String, v: String?, f: String, at: Instant?) { items += InputItem(label, v, f, at) }
            add("NIFTY 50", niftyChangePct?.let { "${signed(it)}%" }, "Last price vs previous close", niftyAsOf)
            val known = peers.filterValues { it != null }
            add("Defence peers", if (known.isEmpty()) null else known.entries.joinToString { "${it.key} ${signed(it.value!!)}%" },
                "Each peer's last price vs previous close (${peers.keys.joinToString()})", peersAsOf)
            items += chain(derivatives)
            items += InputItem("Your open positions", positions.joinToString().ifEmpty { "None" }, "Open legs from your recorded trades", null, private = true)
            return BriefingInputs(items, niftyChangePct, known.count { it.value!! > 0 }, known.size)
        }

        private fun technicals(spotDaily: List<Candle>, spotAsOf: Instant?): List<InputItem> {
            val bars = spotDaily.sortedBy { it.time }.takeLast(THREE_MONTHS)
            val closes = bars.map { it.close }
            val last = bars.lastOrNull()
            val lastTime = last?.time ?: spotAsOf
            val items = mutableListOf<InputItem>()
            fun add(label: String, v: String?, f: String, at: Instant?) { items += InputItem(label, v, f, at) }
            add("SMA 20", Indicators.sma(closes, SMA_SHORT).lastOrNull()?.let(::num), "Average of the last 20 daily closes", lastTime)
            add("SMA 50", Indicators.sma(closes, SMA_LONG).lastOrNull()?.let(::num), "Average of the last 50 daily closes", lastTime)
            add("RSI 14", Indicators.rsi(closes, RSI).lastOrNull()?.let { String.format(Locale.ROOT, "%.0f", it) },
                "Wilder RSI over 14 daily closes: 100 − 100 / (1 + average gain / average loss)", lastTime)
            add("ATR 14", atr(bars)?.let(::num), "Average of the last 14 true ranges: max(high − low, |high − prev close|, |low − prev close|)", lastTime)
            last?.let { Levels.from(it) }.let { l ->
                add("Pivot", l?.pivot?.let(::num), "(previous high + low + close) / 3", lastTime)
                add("R1 / S1", l?.let { "${num(it.r1)} / ${num(it.s1)}" }, "R1 = 2 × pivot − low; S1 = 2 × pivot − high", lastTime)
                add("R2 / S2", l?.let { "${num(it.r2)} / ${num(it.s2)}" }, "R2 = pivot + (high − low); S2 = pivot − (high − low)", lastTime)
            }
            return items
        }

        private fun chain(d: DerivativesSummary?): List<InputItem> {
            val items = mutableListOf<InputItem>()
            fun add(label: String, v: String?, f: String, at: Instant?) { items += InputItem(label, v, f, at) }
            val at = d?.stamp?.asOf
            add("PCR (OI)", d?.pcrOi?.let { String.format(Locale.ROOT, "%.2f", it) }, "Total put OI / total call OI, nearest expiry", at)
            add("Max pain", d?.maxPain?.toString(), "Strike where option buyers' total payoff at expiry is lowest", at)
            add("ATM IV", d?.atmIv?.let { String.format(Locale.ROOT, "%.1f%%", it * PCT) }, "Average of call and put IV at the strike nearest the price", at)
            add("Top OI", d?.let { "CE ${it.callOiResistance ?: "—"} / PE ${it.putOiSupport ?: "—"}" },
                "Strikes with the largest call and put open interest", at)
            add("OI change", d?.let { x -> x.totalCallOiChange?.let { c -> x.totalPutOiChange?.let { p -> "CE ${signedL(c)} / PE ${signedL(p)}" } } },
                "Sum of today's change in OI across strikes", at)
            add("Futures basis", d?.basis?.let { b -> "$b (${d.basisPct?.let { signed(it) } ?: "—"}%)" }, "Futures price − spot price", at)
            return items
        }

        fun atr(bars: List<Candle>, period: Int = ATR): Double? {
            if (bars.size <= period) return null
            val tr = bars.zipWithNext { p, c -> maxOf(c.high - c.low, kotlin.math.abs(c.high - p.close), kotlin.math.abs(c.low - p.close)) }
            return tr.takeLast(period).average()
        }

        private const val PCT = 100.0
        private fun num(x: Double) = String.format(Locale.ROOT, "%.2f", x)
        private fun signed(x: Double) = `in`.smkt.vimana.core.money.IndianFormat.signed(x)
        private fun signedL(x: Long) = if (x > 0) "+$x" else "$x"
    }
}
