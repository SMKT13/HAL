package `in`.smkt.vimana.ui.portfolio

import `in`.smkt.vimana.AppContainer
import `in`.smkt.vimana.core.analysis.splitAdjustedBars
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.strategy.TrendSignal
import `in`.smkt.vimana.data.IST
import `in`.smkt.vimana.data.db.toCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * Exit and re-entry signal for the open HAL book, from the stored daily HAL bars (split-adjusted) and the book's
 * direction. Recomputed only when the bars or the direction change, off the main thread. Portfolio and Today share it.
 */
internal fun AppContainer.trendSignal(): Flow<TrendSignal?> = combine(
    database.market().observeCandles(MarketKeys.SPOT, "1d").map { rows -> splitAdjustedBars(rows.map { it.toCore() }, IST) }
        .distinctUntilChanged(),
    portfolio.state.map { TrendView.exposure(it).first }.distinctUntilChanged(),
) { bars, exposure -> TrendSignal.of(bars, exposure) }
    .flowOn(Dispatchers.Default)
