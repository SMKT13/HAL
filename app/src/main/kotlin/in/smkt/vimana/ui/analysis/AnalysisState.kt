package `in`.smkt.vimana.ui.analysis

import `in`.smkt.vimana.core.analysis.ChartModel
import `in`.smkt.vimana.core.analysis.ChartRange
import `in`.smkt.vimana.core.analysis.DailyAssessment
import `in`.smkt.vimana.core.analysis.DerivativesSummary
import `in`.smkt.vimana.core.analysis.TechnicalSnapshot
import `in`.smkt.vimana.core.market.OptionChain
import `in`.smkt.vimana.data.db.AnnouncementEntity
import `in`.smkt.vimana.data.db.CandleEntity
import `in`.smkt.vimana.data.db.FundamentalEntity
import `in`.smkt.vimana.data.db.QuoteEntity
import `in`.smkt.vimana.data.db.toChain
import `in`.smkt.vimana.data.db.toCore
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

data class AnalysisState(
    val quotes: Map<String, QuoteEntity>,
    val range: ChartRange,
    val chart: ChartModel,
    val chartSource: CandleEntity?,
    val snapshot: TechnicalSnapshot?,
    val assessment: DailyAssessment?,
    val derivatives: DerivativesSummary?,
    val chain: OptionChain?,
    val fundamentals: List<FundamentalEntity>,
    val news: List<AnnouncementEntity>,
)

/** Single source for analysis data, shared by the Analysis screen and Ask Vimana. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun analysisStateFlow(
    db: `in`.smkt.vimana.data.db.VimanaDatabase,
    range: kotlinx.coroutines.flow.Flow<`in`.smkt.vimana.core.analysis.ChartRange>,
): kotlinx.coroutines.flow.Flow<AnalysisState> {
    val today = java.time.LocalDate.now(`in`.smkt.vimana.data.IST).toEpochDay()

    val chartFlow = range.flatMapLatest { r ->
        db.market().observeCandles(`in`.smkt.vimana.core.market.MarketKeys.SPOT, r.interval).map { rows ->
            val core = rows.map { it.toCore() }
            `in`.smkt.vimana.core.analysis.ChartModel.of(core, r) to rows.lastOrNull()
        }
    }

    val dailyFlow = db.market().observeCandles(`in`.smkt.vimana.core.market.MarketKeys.SPOT, "1d").map { rows ->
        `in`.smkt.vimana.core.analysis.TechnicalSnapshot.of(rows.map { it.toCore() })
    }

    val marketFlow = combine(db.market().observeQuotes(), db.derivatives().observeLatestChain("HAL", today)) { q, chain -> q to chain }

    val infoFlow = combine(db.derivatives().observeFundamentals(), db.announcements().observeTop(3)) { f, n -> f to n }

    return combine(chartFlow, dailyFlow, marketFlow, infoFlow, range) { chart, snap, market, info, r ->
            val quotes = market.first.associateBy { it.instrumentKey }
            val chain = market.second.toChain()
            val spot = quotes[`in`.smkt.vimana.core.market.MarketKeys.SPOT]
            val fut = `in`.smkt.vimana.core.market.MarketKeys.nearestFuture(quotes.values, java.time.LocalDate.now(`in`.smkt.vimana.data.IST)) { it.instrumentKey }
            val deriv = chain?.let {
                `in`.smkt.vimana.core.analysis.DerivativesSummary.of(
                    it,
                    spot?.let { q -> `in`.smkt.vimana.core.money.Paise(q.lastPaise) },
                    fut?.let { q -> `in`.smkt.vimana.core.money.Paise(q.lastPaise) },
                    fut?.previousClosePaise?.let { v -> `in`.smkt.vimana.core.money.Paise(v) },
                    fut?.openInterest, fut?.previousOpenInterest,
                )
            }
            (
                AnalysisState(
                    quotes = quotes, range = r, chart = chart.first, chartSource = chart.second,
                    snapshot = snap, assessment = snap?.let { `in`.smkt.vimana.core.analysis.DailyAssessment.of(it, deriv) },
                    derivatives = deriv, chain = chain, fundamentals = info.first, news = info.second,
                )
            )
        }.flowOn(kotlinx.coroutines.Dispatchers.Default)
}
