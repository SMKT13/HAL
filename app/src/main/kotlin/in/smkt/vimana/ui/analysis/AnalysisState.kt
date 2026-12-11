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
