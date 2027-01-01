package `in`.smkt.vimana.data.ask

import `in`.smkt.vimana.core.signals.InputItem
import `in`.smkt.vimana.core.ask.Section
import `in`.smkt.vimana.core.ask.Topic
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.BriefingInputs
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.core.strategy.ClosingStatus
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.PlansState
import `in`.smkt.vimana.data.PortfolioState
import `in`.smkt.vimana.ui.analysis.AnalysisState
import java.time.LocalDate

/** Builds what an AI briefing may use, from the same stored data the screens show. */
object BriefingDataBuilder {
    @Suppress("LongParameterList")
    fun build(
        a: AnalysisState?, p: PortfolioState?, plans: PlansState?, inputs: BriefingInputs?, today: LocalDate = LocalDate.now(IST),
        levels: ClosingLevels? = null, closing: ClosingStatus? = null,
    ): BriefingData {
        val sections = AskContext.build(a, p, plans, levels, closing).toMutableMap()
        // Private inputs (your open positions) go only into the portfolio section, which is sent only with consent.
        val (mine, market) = inputs?.items.orEmpty().filter { it.value != null }.partition { it.private }
        fun append(topic: Topic, items: List<InputItem>) {
            if (items.isEmpty()) return
            val old = sections[topic]
            sections[topic] = Section(topic, old?.lines.orEmpty() + items.map { "Briefing input, ${it.label}: ${it.value}" }, old?.stamp)
        }
        append(Topic.ASSESSMENT, market)
        append(Topic.PORTFOLIO, mine)
        val legs = p?.summary?.valuations.orEmpty().filter { it.position.isOpen }.map { it.position.instrument.label }
        val fut = a?.let { MarketKeys.nearestFuture(it.quotes.values, today) { q -> q.instrumentKey } }
        val reference = (fut ?: a?.quotes?.get(MarketKeys.SPOT))?.lastPaise?.takeIf { it > 0 }?.let(::Paise)
        return BriefingData(sections, legs, reference)
    }
}
