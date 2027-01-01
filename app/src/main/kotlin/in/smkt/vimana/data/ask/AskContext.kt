package `in`.smkt.vimana.data.ask

import `in`.smkt.vimana.core.ask.Section
import `in`.smkt.vimana.core.ask.Topic
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.core.strategy.ClosingStatus
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.ui.plan.exitText
import `in`.smkt.vimana.ui.portfolio.TrendView
import `in`.smkt.vimana.ui.portfolio.gapSentence
import `in`.smkt.vimana.ui.portfolio.trendOf
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.Bound
import `in`.smkt.vimana.data.PlansState
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.ui.analysis.AnalysisState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.LocalDate
import java.util.Locale

/**
 * Turns already-computed app state into plain-text facts for Ask Vimana. It only formats values
 * produced by the shared engines; it calculates nothing new.
 */
object AskContext {
    private val TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'IST'", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kolkata"))
    private fun at(ms: Long) = TIME.format(Instant.ofEpochMilli(ms))
    private fun rs(p: Paise, signed: Boolean = false) = IndianFormat.rupees(p, signed = signed)
    private fun d2(x: Double) = "%,.2f".format(Locale.ROOT, x)

    /** [levels] is the owner's exit on a closing price, and [closing] where HAL's closes stand against it. */
    fun build(
        a: AnalysisState?, p: PortfolioState?, plans: PlansState?, levels: ClosingLevels? = null, closing: ClosingStatus? = null,
    ): Map<Topic, Section> {
        val out = mutableMapOf<Topic, Section>()
        a?.let { analysis(it, out) }
        p?.let { portfolio(it, out) }
        plans?.let { plans(it, out) }
        val trend = trend(a?.trendBars, p, LocalDate.now(ZoneId.of("Asia/Kolkata")))
        withOwnExit(trend, levels, closing)?.let { out[Topic.TREND] = it }
        return out
    }

    /** The owner's own exit goes before the trend rule, which knows nothing of it and may say "hold" after it was reached. */
    private fun withOwnExit(trend: Section?, levels: ClosingLevels?, closing: ClosingStatus?): Section? {
        if (levels?.exitBelow == null) return trend
        val own = listOfNotNull(
            "Your exit on a closing price: " + exitText(levels, closing, phoneAlerts = true).detail,
            if (closing?.exitOn != null) "The trend rule is a separate signal and does not cancel your exit." else null,
        )
        val rule = trend?.lines ?: listOf("Trend rule: not available, it needs at least 51 stored daily HAL prices.")
        return Section(Topic.TREND, own + rule, trend?.stamp)
    }

    /** The Exit and re-entry card's words, from the same daily closes and the book's direction. */
    internal fun trend(bars: List<`in`.smkt.vimana.core.analysis.DayBar>?, p: PortfolioState?, today: LocalDate? = null): Section? {
        val (exposure, partial) = p?.let { TrendView.exposure(it) } ?: (TrendSignal.Exposure.FLAT to false)
        // No holiday list here, so one missing weekday is allowed (see MarketCalendar.dailyIsStale).
        val s = bars?.let { b -> if (today == null) TrendSignal.of(b, exposure) else trendOf(b, exposure, today, null) } ?: return null
        // Without the portfolio loaded the book's direction is unknown: say so rather than claim there is no position.
        val book = if (p == null) "not loaded yet; the signal below is for no position" else exposure.label
        val note = if (partial && exposure != TrendSignal.Exposure.UNKNOWN) " (futures and shares only; an option has no delta yet)" else ""
        val l = mutableListOf("Your HAL book: $book$note",
            "Signal: ${TrendView.headline(s)}", TrendView.reason(s), TrendView.next(s))
        TrendView.warning(s, p?.netDelta)?.let { l += it }
        s.history?.let { l += TrendView.history(it) }
        l += "Rule: long while the 20-day EMA is above the 50-day EMA on daily closes. ${TrendView.EVIDENCE}"
        return Section(Topic.TREND, l, "daily close ${TrendView.date(s)}")
    }

    private fun quoteLine(label: String, q: QuoteEntity?): String? {
        q ?: return null
        val last = Paise(q.lastPaise)
        val chg = q.previousClosePaise?.takeIf { it != 0L }?.let { pc ->
            val c = last - Paise(pc)
            " (${rs(c, true)}, ${IndianFormat.percent((q.lastPaise - pc) * 100.0 / pc)} vs previous close)"
        } ?: ""
        val oi = q.openInterest?.takeIf { it > 0 }?.let { ", OI ${IndianFormat.group(it)}" } ?: ""
        return "$label ${IndianFormat.price(last)}$chg$oi"
    }

    private fun analysis(a: AnalysisState, out: MutableMap<Topic, Section>) {
        val fut = MarketKeys.nearestFuture(a.quotes.values, LocalDate.now(ZoneId.of("Asia/Kolkata"))) { it.instrumentKey }
        val prices = listOfNotNull(
            quoteLine("HAL spot", a.quotes[MarketKeys.SPOT]),
            quoteLine("HAL near futures", fut),
            quoteLine("Nifty 50", a.quotes[MarketKeys.NIFTY_50]),
            quoteLine("India VIX", a.quotes[MarketKeys.INDIA_VIX]),
        )
        a.quotes.values.maxByOrNull { it.asOfMillis }?.let { newest ->
            out[Topic.PRICE] = Section(Topic.PRICE, prices, "${newest.source}, ${at(newest.asOfMillis)}")
        }
        a.snapshot?.let { s ->
            val l = mutableListOf("Last daily close ${d2(s.close)} (${s.bars} daily bars)")
            s.rsi14?.let { l += "RSI(14) ${"%.1f".format(Locale.ROOT, it)}" + (s.rsi14Prev?.let { p -> ", previous ${"%.1f".format(Locale.ROOT, p)}" } ?: "") }
            if (s.macd != null && s.macdSignal != null) l += "MACD ${d2(s.macd!!)}, signal ${d2(s.macdSignal!!)}, histogram ${d2(s.macdHist ?: 0.0)}"
            s.ema20?.let { l += "EMA20 ${d2(it)}" }
            s.ema50?.let { l += "EMA50 ${d2(it)}" }
            s.sma200?.let { l += "SMA200 ${d2(it)}" }
            s.relativeVolume?.let { l += "Volume ${"%.2f".format(Locale.ROOT, it)}× its 20-day average" }
            s.roc10?.let { l += "10-day rate of change ${IndianFormat.percent(it)}" }
            s.trend?.let { l += "Trend: ${it.name.lowercase()}" }
            s.nearestSupport?.let { l += "Nearest support ${d2(it)}" }
            s.nearestResistance?.let { l += "Nearest resistance ${d2(it)}" }
            out[Topic.TECHNICALS] = Section(Topic.TECHNICALS, l, "calculated from stored daily candles")
        }
        a.assessment?.let { x ->
            val l = mutableListOf("Bias: ${x.bias.name.lowercase()} (score ${x.score})")
            x.facts.forEach { l += "Fact: $it" }
            x.interpretations.forEach { l += "Interpretation: $it" }
            x.changes.forEach { l += "Changed since previous session: $it" }
            x.risks.forEach { l += "Risk: $it" }
            out[Topic.ASSESSMENT] = Section(Topic.ASSESSMENT, l, "rule-based, from stored data")
        }
        a.derivatives?.let { d ->
            val l = mutableListOf("Expiry ${d.expiry}")
            d.basis?.let { l += "Futures basis ${rs(it, true)}" + (d.basisPct?.let { p -> " (${IndianFormat.percent(p)})" } ?: "") }
            d.pcrOi?.let { l += "PCR (OI) ${"%.2f".format(Locale.ROOT, it)}" }
            d.pcrVolume?.let { l += "PCR (volume) ${"%.2f".format(Locale.ROOT, it)}" }
            d.atmIv?.let { l += "ATM implied volatility ${"%.1f".format(Locale.ROOT, it * 100)}%" }
            d.maxPain?.let { l += "Max pain ${IndianFormat.price(it)}" }
            d.putOiSupport?.let { l += "Highest put OI (support) at ${IndianFormat.price(it)}" }
            d.callOiResistance?.let { l += "Highest call OI (resistance) at ${IndianFormat.price(it)}" }
            if (d.totalCallOiChange != null && d.totalPutOiChange != null) l += "OI change: calls ${IndianFormat.group(d.totalCallOiChange!!)}, puts ${IndianFormat.group(d.totalPutOiChange!!)}"
            d.buildUp?.let { l += "Futures: ${it.description}" }
            out[Topic.DERIVATIVES] = Section(Topic.DERIVATIVES, l, "${d.stamp.source}, ${TIME.format(d.stamp.asOf)}")
        }
        if (a.fundamentals.isNotEmpty()) {
            val l = a.fundamentals.sortedWith(compareBy({ it.metric }, { it.period })).map { "${it.metric} (${it.period}): ${d2(it.value)} ${it.unit}".trim() }
            out[Topic.FUNDAMENTALS] = Section(Topic.FUNDAMENTALS, l, "${a.fundamentals.first().source}, ${at(a.fundamentals.maxOf { it.asOfMillis })}")
        }
        if (a.news.isNotEmpty()) {
            out[Topic.NEWS] = Section(Topic.NEWS, a.news.map { "${at(it.publishedAtMillis)}: ${it.title} (${it.source})" })
        }
        a.history?.let { h -> out[Topic.HISTORY] = Section(Topic.HISTORY, AskHistory.lines(h, a.moves, a.versusNifty, a.pastDays),
            "from ${h.bars.size} stored daily closes, ${h.from} to ${h.to}; price only, split-adjusted") }
    }

    private fun portfolio(p: PortfolioState, out: MutableMap<Topic, Section>) {
        val s = p.summary
        val open = s.valuations.filter { it.position.isOpen }
        if (p.transactions.isNotEmpty()) {
            val l = mutableListOf<String>()
            if (open.isEmpty()) l += "No open positions"
            open.forEach { v ->
                val pos = v.position
                l += "${pos.instrument.label}: ${if (pos.isLong) "long" else "short"} ${kotlin.math.abs(pos.netQty)}" +
                    (v.price?.let { ", price ${IndianFormat.price(it)}" } ?: ", no current price") +
                    (v.unrealisedGross?.let { ", open P&L ${rs(it, true)}" } ?: "")
            }
            l += "Total open P&L " + (s.openPnl?.let { rs(it, true) } ?: "not available (unpriced: ${s.unpricedInstruments.joinToString()})")
            val day = p.pnlDay?.takeIf { it != p.today }
            s.todayPnl?.let { l += (if (day == null) "Today's P&L" else "P&L on $day, the last session") + " ${rs(it, true)}" }
            l += "Lifetime realised P&L (net of charges) ${rs(s.lifetimeRealised, true)}"
            s.lifetimeNet?.let { l += "Lifetime net including open ${rs(it, true)}" }
            if (s.investedPremium.value != 0L) l += "Premium paid for open long options ${rs(s.investedPremium)}"
            out[Topic.PORTFOLIO] = Section(Topic.PORTFOLIO, l, p.underlyingLabel?.let { "valued with $it" })
        }
        p.hedge?.let { h ->
            val l = mutableListOf(
                "Exposure ${h.exposureQty}, hedged ${h.hedgedQty}, unhedged ${h.unhedgedQty}" +
                    (h.coveragePct?.let { ", coverage ${"%.0f".format(Locale.ROOT, it)}%" } ?: ""),
                "Hedge premium paid ${rs(h.hedgePremium)}" + (h.hedgeValue?.let { ", now worth ${rs(it)}" } ?: ""),
                "Maximum loss at expiry: " + when (val b = h.maxExpiryLoss) { is Bound.Finite -> "${rs(b.amount, true)} at or below ${IndianFormat.price(b.atPrice)}"; Bound.Unbounded -> "unlimited" },
            )
            if (h.breakEvens.isNotEmpty()) l += "Break-even at expiry: " + h.breakEvens.joinToString { IndianFormat.price(it) }
            h.conditionalDownside?.let { l += "Further loss from here to the worst expiry outcome ${rs(it)}" }
            if (h.mixedExpiries) l += "Note: legs have different expiries; expiry figures assume one settlement price for all"
            h.gap?.let { l += gapSentence(it) }
            out[Topic.HEDGE] = Section(Topic.HEDGE, l)
        }
        p.stress?.let { st ->
            val l = st.rows.map { r ->
                "${if (r.movePct > 0) "+" else ""}${r.movePct}% (HAL ${IndianFormat.price(r.underlying)}): at expiry ${rs(r.expiryPnl, true)}" +
                    (r.nowPnl?.let { ", today ${rs(it, true)}" } ?: "")
            } + st.assumptions.map { "Assumption: $it" }
            out[Topic.STRESS] = Section(Topic.STRESS, l)
        }
        val recovery = lossLeft(p.lossRecovery, open.isNotEmpty()).toMutableList()
        if (p.recovery.isNotEmpty()) {
            recovery += "HAL price at expiry needed to recover the lifetime realised loss of ${rs(p.summary.lifetimeRealised, true)}: " +
                p.recovery.joinToString { IndianFormat.price(it) }
        }
        if (recovery.isNotEmpty()) out[Topic.RECOVERY] = Section(Topic.RECOVERY, recovery)
    }

    /** The Recovery page's figures; empty when no loss was ever recorded. */
    private fun lossLeft(r: LossRecovery, anyOpen: Boolean): List<String> {
        if (r.remainingRealised.value == 0L && r.startingLoss.value == 0L) return emptyList()
        val openLine = r.remainingIncludingOpen?.let { "Left with open trades at current prices ${rs(it)}" } ?: "Open trades not counted: a price is missing"
        return listOfNotNull(
            "Loss left to recover ${rs(r.remainingRealised)} (booked, after charges)",
            openLine.takeIf { anyOpen },
            r.startDate?.takeIf { r.startingLoss.value > 0 }
                ?.let { "Booked since the starting loss of ${rs(r.startingLoss)} on $it: ${rs(r.recoveredSoFar, true)}" },
        )
    }

    private fun plans(ps: PlansState, out: MutableMap<Topic, Section>) {
        if (ps.plans.isEmpty()) return
        val l = ps.plans.take(10).map { v ->
            val pl = v.plan
            "${v.instrument.label} ${pl.direction.name.lowercase()} @ ${IndianFormat.price(pl.entry)}, SL ${pl.stopLoss?.let { IndianFormat.price(it) } ?: "none"}, " +
                "T1 ${pl.target1?.let { IndianFormat.price(it) } ?: "none"}, T2 ${pl.target2?.let { IndianFormat.price(it) } ?: "none"}; " +
                "${v.evaluation.compliance.name.lowercase()}" + (v.realised?.let { ", realised ${rs(it, true)}" } ?: "") + ". ${v.evaluation.explanation}"
        }.toMutableList()
        val r = ps.report.overall
        l += "Closed plans ${r.trades}" + (r.winRatePct?.let { ", win rate ${"%.0f".format(Locale.ROOT, it)}%" } ?: "") +
            (r.compliancePct?.let { ", compliance ${"%.0f".format(Locale.ROOT, it)}%" } ?: "") + ", violations ${r.violations}, net ${rs(r.netPnl, true)}"
        out[Topic.PLANS] = Section(Topic.PLANS, l)
    }
}
