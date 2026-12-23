package `in`.smkt.vimana.ui.portfolio

import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.core.analysis.DayBar
import `in`.smkt.vimana.core.analysis.splitAdjustedBars
import `in`.smkt.vimana.core.market.MarketCalendar
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.toCore
import `in`.smkt.vimana.data.istDates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** The trend signal, marked out of date when the bars miss a finished session. */
internal fun trendOf(bars: List<DayBar>, exposure: TrendSignal.Exposure, today: LocalDate, holidays: Map<LocalDate, String>?): TrendSignal? =
    TrendSignal.of(bars, exposure, stale = bars.isNotEmpty() && MarketCalendar.dailyIsStale(bars.last().date, today, holidays))

/**
 * Exit and re-entry signal for the open HAL book, from the stored daily HAL bars (split-adjusted) and the book's
 * direction. Recomputed only when the bars, the direction or the day change, off the main thread. Portfolio and Today share it.
 */
internal fun AppContainer.trendSignal(): Flow<TrendSignal?> = combine(
    database.market().observeCandles(MarketKeys.SPOT, "1d").map { rows -> splitAdjustedBars(rows.map { it.toCore() }, IST) }
        .distinctUntilChanged(),
    portfolio.state.map { TrendView.exposure(it).first }.distinctUntilChanged(),
    settings.settings.map { it.holidays }.distinctUntilChanged(),
    istDates(),
) { bars, exposure, holidays, today -> trendOf(bars, exposure, today, holidays) }
    .flowOn(Dispatchers.Default)
