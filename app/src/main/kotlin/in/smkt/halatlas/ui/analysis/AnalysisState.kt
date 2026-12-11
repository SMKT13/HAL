package `in`.smkt.halatlas.ui.analysis

import `in`.smkt.halatlas.core.analysis.ChartModel
import `in`.smkt.halatlas.core.analysis.ChartRange
import `in`.smkt.halatlas.core.analysis.DailyAssessment
import `in`.smkt.halatlas.core.analysis.DerivativesSummary
import `in`.smkt.halatlas.core.analysis.TechnicalSnapshot
import `in`.smkt.halatlas.core.market.OptionChain
import `in`.smkt.halatlas.data.db.AnnouncementEntity
import `in`.smkt.halatlas.data.db.CandleEntity
import `in`.smkt.halatlas.data.db.FundamentalEntity
import `in`.smkt.halatlas.data.db.QuoteEntity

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
