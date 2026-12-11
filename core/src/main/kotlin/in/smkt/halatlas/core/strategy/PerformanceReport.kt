package `in`.smkt.halatlas.core.strategy

import `in`.smkt.halatlas.core.money.Paise
import `in`.smkt.halatlas.core.money.sumOfPaise

/** A closed trade: its plan, net realised P&L from the accounting engine, and its evaluation. */
data class ClosedTrade(val plan: TradePlan, val netPnl: Paise, val evaluation: Evaluation)

data class PerformanceStats(
    val trades: Int,
    val winRatePct: Double?,
    val lossRatePct: Double?,
    val averageProfit: Paise?,
    val averageLoss: Paise?,
    /** Average win ÷ |average loss|. */
    val realisedRiskReward: Double?,
    /** Average planned (T1 − entry) ÷ (entry − SL). */
    val plannedRiskReward: Double?,
    val t1ReachedPct: Double?,
    val t2ReachedPct: Double?,
    /** Of trades where the stop-loss was hit, the share exited per rule. */
    val stopLossExecutionPct: Double?,
    val compliancePct: Double?,
    val compliant: Int,
    val violations: Int,
    val incomplete: Int,
    val netPnl: Paise,
)

data class PerformanceReport(
    val overall: PerformanceStats,
    val bySetup: Map<String, PerformanceStats>,
    val byStrategy: Map<StrategyVersion, PerformanceStats>,
) {
    companion object {
        fun of(trades: List<ClosedTrade>) = PerformanceReport(
            stats(trades),
            trades.groupBy { it.plan.setup.ifBlank { "Unlabelled" } }.mapValues { stats(it.value) }.toSortedMap(),
            trades.groupBy { it.plan.strategy }.mapValues { stats(it.value) },
        )

        fun stats(t: List<ClosedTrade>): PerformanceStats {
            fun pct(n: Int, d: Int) = if (d == 0) null else n * 100.0 / d
            val wins = t.filter { it.netPnl.value > 0 }
            val losses = t.filter { it.netPnl.value < 0 }
            val avgWin = if (wins.isEmpty()) null else Paise(wins.sumOf { it.netPnl.value } / wins.size)
            val avgLoss = if (losses.isEmpty()) null else Paise(losses.sumOf { it.netPnl.value } / losses.size)
            val planned = t.filter { it.plan.isValid() }.map {
                val p = it.plan
                kotlin.math.abs(p.target1!!.value - p.entry.value).toDouble() / kotlin.math.abs(p.entry.value - p.stopLoss!!.value)
            }
            val evaluated = t.filter { it.evaluation.compliance == Compliance.COMPLIANT || it.evaluation.compliance == Compliance.VIOLATION }
            val compliant = t.count { it.evaluation.compliance == Compliance.COMPLIANT }
            val violations = t.count { it.evaluation.compliance == Compliance.VIOLATION }
            val stopHits = t.filter { it.evaluation.hitStop }
            val withPath = t.filter { it.evaluation.compliance != Compliance.INCOMPLETE }
            return PerformanceStats(
                trades = t.size,
                winRatePct = pct(wins.size, t.size),
                lossRatePct = pct(losses.size, t.size),
                averageProfit = avgWin,
                averageLoss = avgLoss,
                realisedRiskReward = if (avgWin != null && avgLoss != null && avgLoss.value != 0L) avgWin.value.toDouble() / -avgLoss.value else null,
                plannedRiskReward = if (planned.isEmpty()) null else planned.average(),
                t1ReachedPct = pct(withPath.count { it.evaluation.reachedT1 }, withPath.size),
                t2ReachedPct = pct(withPath.count { it.evaluation.reachedT2 }, withPath.size),
                stopLossExecutionPct = pct(stopHits.count { it.evaluation.compliance == Compliance.COMPLIANT }, stopHits.size),
                compliancePct = pct(compliant, evaluated.size),
                compliant = compliant,
                violations = violations,
                incomplete = t.count { it.evaluation.compliance == Compliance.INCOMPLETE },
                netPnl = t.sumOfPaise { it.netPnl },
            )
        }
    }
}
