package `in`.smkt.vimana.ui.analysis

import `in`.smkt.vimana.core.analysis.ChartModel
import `in`.smkt.vimana.core.analysis.ChartRange
import `in`.smkt.vimana.core.analysis.DailyAssessment
import `in`.smkt.vimana.core.analysis.DerivativesSummary
import `in`.smkt.vimana.core.analysis.TechnicalSnapshot
import `in`.smkt.vimana.core.analysis.PriceRanges
import `in`.smkt.vimana.core.analysis.PriceHistory
import `in`.smkt.vimana.core.analysis.VersusIndex
import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.analysis.EventStudy
import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.analysis.SessionRanges
import `in`.smkt.vimana.core.signals.Levels
import java.time.Instant
import `in`.smkt.vimana.core.market.OptionChain
import `in`.smkt.vimana.core.news.NewsLabel
import `in`.smkt.vimana.data.ask.materialFirst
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
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.istDates
import `in`.smkt.vimana.data.db.VimanaDatabase
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow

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
    /** Expiries with a stored chain, nearest first; [chain] is for [expiry]. */
    val expiries: List<LocalDate> = emptyList(),
    val expiry: LocalDate? = null,
    /** Today's open, day range and 52-week range of HAL spot (Market hero). */
    val ranges: SessionRanges? = null,
    /** Floor pivots of HAL spot from [pivotSession] (the last completed session). */
    val pivots: Levels? = null,
    val pivotSession: LocalDate? = null,
    /** HAL's falls, years and months from the stored daily bars; null with under about a year of them. */
    val history: PriceHistory? = null,
    /** HAL against Nifty 50 from the stored daily bars of both; null with too few shared sessions. */
    val versusNifty: VersusIndex? = null,
    /** Typical moves and the heavy-volume / 52-week-high studies from [history], for Ask. */
    val moves: MoveRanges? = null,
    val pastDays: EventStudy? = null,
    /** Split-adjusted daily bars with no one-year minimum, for the trend signal in Ask (it needs 51). */
    val trendBars: List<`in`.smkt.vimana.core.analysis.DayBar> = emptyList(),
    /** Headline labels by news id; null while news sorting is off. */
    val newsLabels: Map<String, NewsLabel>? = null,
)

/**
 * Single source for analysis data, shared by the Market screen and Ask Vimana. Rebuilt for each IST date in [dates], so a
 * screen left open overnight drops an expiry that has passed and measures the day and 52-week ranges from the new day.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun analysisStateFlow(
    db: VimanaDatabase,
    range: Flow<ChartRange>,
    /** The expiry picked on screen; null (or one no longer stored) means the nearest. */
    selectedExpiry: Flow<LocalDate?> = kotlinx.coroutines.flow.flowOf(null),
    dates: Flow<LocalDate> = istDates(),
    newsLabels: Flow<Map<String, NewsLabel>?> = kotlinx.coroutines.flow.flowOf(null),
): Flow<AnalysisState> = dates.flatMapLatest { day -> analysisFor(db, range, selectedExpiry, day) }
    .combine(newsLabels) { a, l -> a.copy(news = materialFirst(a.news, l, NEWS_SHOWN), newsLabels = l) }

private const val NEWS_SHOWN = 3
private const val NEWS_READ = 10

@OptIn(ExperimentalCoroutinesApi::class)
private fun analysisFor(db: VimanaDatabase, range: Flow<ChartRange>, selectedExpiry: Flow<LocalDate?>, day: LocalDate): Flow<AnalysisState> {
    val today = day.toEpochDay()

    val chartFlow = range.flatMapLatest { r ->
        db.market().observeCandles(MarketKeys.SPOT, r.interval).map { rows ->
            val core = rows.map { it.toCore() }
            ChartModel.of(core, r) to rows.lastOrNull()
        }
    }

    val dailyFlow = dailyFlow(db)

    val chainFlow = combine(selectedExpiry, db.derivatives().observeChainExpiries("HAL", today)) { sel, all ->
        val days = all.map(LocalDate::ofEpochDay)
        days to (sel?.takeIf { it in days } ?: days.firstOrNull())
    }.flatMapLatest { (days, chosen) ->
        if (chosen == null) kotlinx.coroutines.flow.flowOf(Triple(days, chosen, emptyList()))
        else db.derivatives().observeLatestChainFor("HAL", chosen.toEpochDay()).map { Triple(days, chosen, it) }
    }

    val marketFlow = combine(db.market().observeQuotes(), chainFlow) { q, chain -> q to chain }

    val infoFlow = combine(db.derivatives().observeFundamentals(), db.announcements().observeTop(NEWS_READ)) { f, n -> f to n }

    return combine(chartFlow, dailyFlow, marketFlow, infoFlow, range) { chart, dailyData, market, info, r ->
            val (snap, daily, intraday, history, versus) = dailyData
            val studies = dailyData.studies
            val prev = PriceRanges.previousSession(daily, day, IST)
            val quotes = market.first.associateBy { it.instrumentKey }
            val (expiries, expiry, rows) = market.second
            val chain = rows.toChain()
            val spot = quotes[MarketKeys.SPOT]
            // Basis and futures OI refer to the future of the expiry shown.
            val fut = expiry?.let { quotes["${MarketKeys.UNDERLYING}:FUTURE:$it"] }
                ?: MarketKeys.nearestFuture(quotes.values, day) { it.instrumentKey }
            val deriv = chain?.let {
                DerivativesSummary.of(
                    it,
                    spot?.let { q -> Paise(q.lastPaise) },
                    fut?.let { q -> Paise(q.lastPaise) },
                    fut?.previousClosePaise?.let { v -> Paise(v) },
                    fut?.openInterest, fut?.previousOpenInterest,
                )
            }
            (
                AnalysisState(
                    quotes = quotes, range = r, chart = chart.first, chartSource = chart.second,
                    snapshot = snap, assessment = snap?.let { DailyAssessment.of(it, deriv) },
                    derivatives = deriv, chain = chain, fundamentals = info.first, news = info.second, expiries = expiries, expiry = expiry,
                    ranges = PriceRanges.of(
                        intraday, daily, spot?.let { it.lastPaise / PAISE_PER_RUPEE }, spot?.let { Instant.ofEpochMilli(it.asOfMillis) },
                        day, IST,
                    ),
                    pivots = prev?.let(Levels::from),
                    pivotSession = prev?.time?.atZone(IST)?.toLocalDate(),
                    history = history,
                    versusNifty = versus,
                    moves = studies?.first,
                    pastDays = studies?.second,
                    trendBars = dailyData.trendBars,
                )
            )
        }.flowOn(Dispatchers.Default)
}

private fun dailyFlow(db: VimanaDatabase): Flow<DailyData> {
    // Daily bars feed the technicals and the 52-week range; today's 5-minute bars give the day range and open.
    return combine(
        db.market().observeCandles(MarketKeys.SPOT, "1d"),
        db.market().observeCandles(MarketKeys.SPOT, "5m"),
        db.market().observeCandles(MarketKeys.NIFTY_50, "1d"),
    ) { rows, intraday, nifty ->
        val core = rows.map { it.toCore() }
        val history = PriceHistory.of(core, IST)
        val versus = history?.let { h -> VersusIndex.of(h.bars, PriceHistory.dayBars(nifty.map { it.toCore() }, IST)) }
        // Worked out here, once per change of stored bars, not in the screen's combine, which runs on every live quote.
        val studies = history?.let { MoveRanges.of(it) to EventStudy.of(it) }
        DailyData(TechnicalSnapshot.of(core), core, intraday.map { it.toCore() }, history, versus, studies,
            `in`.smkt.vimana.core.analysis.splitAdjustedBars(core, IST))
    }
}

private data class DailyData(val snapshot: TechnicalSnapshot?, val daily: List<Candle>, val intraday: List<Candle>,
    val history: PriceHistory?, val versus: VersusIndex?, val studies: Pair<MoveRanges, EventStudy>?,
    val trendBars: List<`in`.smkt.vimana.core.analysis.DayBar>)

private const val PAISE_PER_RUPEE = 100.0
