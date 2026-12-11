package `in`.smkt.halatlas.core.strategy

import `in`.smkt.halatlas.core.Fixtures.p
import `in`.smkt.halatlas.core.market.Candle
import `in`.smkt.halatlas.core.money.Paise
import java.time.Instant
import kotlin.test.*

class StrategyTest {
    private val t0 = Instant.parse("2026-12-01T04:00:00Z")
    private fun at(h: Long) = t0.plusSeconds(h * 3600)
    private fun c(h: Long, o: Double, hi: Double, lo: Double, cl: Double) = Candle(at(h), o, hi, lo, cl, 1000)

    private val longPlan = TradePlan(1, StrategyVersion.ORIGINAL_V1, "Breakout", Direction.LONG,
        p("100"), p("95"), p("105"), p("110"), t0)

    @Test fun t2HitCompliant() {
        val path = listOf(c(0, 100.0, 103.0, 99.0, 102.0), c(1, 102.0, 111.0, 101.0, 110.5))
        val e = StrategyEvaluator.evaluate(longPlan, path, ActualExit(p("110"), at(1).plusSeconds(600)))
        assertEquals(Compliance.COMPLIANT, e.compliance)
        assertEquals(ExitReason.TARGET_2, e.expected!!.reason)
        assertTrue(e.reachedT1 && e.reachedT2)
    }

    @Test fun t1FallbackCompliant() {
        val path = listOf(c(0, 100.0, 105.5, 99.5, 105.2), c(1, 105.2, 106.0, 104.0, 104.5))
        val e = StrategyEvaluator.evaluate(longPlan, path, ActualExit(p("104.90"), at(1).plusSeconds(60)))
        assertEquals(ExitReason.TARGET_1_FALLBACK, e.expected!!.reason)
        assertEquals(Compliance.COMPLIANT, e.compliance)
    }

    @Test fun t1ReachedAndClosedBelowInSameCandleTriggersFallback() {
        val path = listOf(c(0, 100.0, 105.5, 99.5, 104.0))
        val e = StrategyEvaluator.evaluate(longPlan, path, null)
        assertEquals(Compliance.OPEN, e.compliance)
        assertEquals(ExitReason.TARGET_1_FALLBACK, e.expected!!.reason)
    }

    @Test fun heldPastFallbackIsViolation() {
        val path = listOf(c(0, 100.0, 105.5, 99.5, 105.2), c(1, 105.2, 106.0, 104.0, 104.5), c(2, 104.5, 104.6, 97.0, 97.5))
        val e = StrategyEvaluator.evaluate(longPlan, path, ActualExit(p("97.5"), at(2).plusSeconds(3000)))
        assertEquals(Compliance.VIOLATION, e.compliance)
        assertTrue(e.explanation.contains("late"))
    }

    @Test fun stopLossCompliant() {
        val path = listOf(c(0, 100.0, 101.0, 96.0, 97.0), c(1, 97.0, 97.0, 94.0, 94.5))
        val e = StrategyEvaluator.evaluate(longPlan, path, ActualExit(p("94.80"), at(1).plusSeconds(60)))
        assertEquals(Compliance.COMPLIANT, e.compliance)
        assertTrue(e.hitStop)
    }

    @Test fun earlyExitIsViolation() {
        val path = listOf(c(0, 100.0, 103.0, 99.0, 102.0))
        val e = StrategyEvaluator.evaluate(longPlan, path, ActualExit(p("102"), at(0).plusSeconds(1800)))
        assertEquals(Compliance.VIOLATION, e.compliance)
    }

    @Test fun sameSessionExitIsNotAutomaticallyAnything() {
        // A same-day T2 exit is simply compliant; there is no intraday classification.
        val path = listOf(c(0, 100.0, 110.5, 99.0, 110.2))
        val e = StrategyEvaluator.evaluate(longPlan, path, ActualExit(p("110"), at(0).plusSeconds(1200)))
        assertEquals(Compliance.COMPLIANT, e.compliance)
    }

    @Test fun ambiguousCandleIsIncomplete() {
        val path = listOf(c(0, 100.0, 106.0, 94.0, 100.0))
        val e = StrategyEvaluator.evaluate(longPlan, path, ActualExit(p("95"), at(0).plusSeconds(1200)))
        assertEquals(Compliance.INCOMPLETE, e.compliance)
    }

    @Test fun missingPlanLevelsIncomplete() {
        val e = StrategyEvaluator.evaluate(longPlan.copy(target2 = null), emptyList(), ActualExit(p("101"), at(1)))
        assertEquals(Compliance.INCOMPLETE, e.compliance)
    }

    @Test fun shortTradeMirrored() {
        val plan = TradePlan(2, StrategyVersion.ORIGINAL_V1, "Breakdown", Direction.SHORT, p("100"), p("105"), p("95"), p("90"), t0)
        val path = listOf(c(0, 100.0, 100.5, 94.5, 94.8), c(1, 94.8, 96.0, 94.0, 95.5))
        val e = StrategyEvaluator.evaluate(plan, path, ActualExit(p("95.10"), at(1).plusSeconds(60)))
        assertEquals(ExitReason.TARGET_1_FALLBACK, e.expected!!.reason)
        assertEquals(Compliance.COMPLIANT, e.compliance)
    }

    @Test fun performanceReport() {
        fun ev(c: Compliance, t1: Boolean = false, t2: Boolean = false, sl: Boolean = false) = Evaluation(c, null, t1, t2, sl, "")
        val trades = listOf(
            ClosedTrade(longPlan, p("1000"), ev(Compliance.COMPLIANT, t1 = true, t2 = true)),
            ClosedTrade(longPlan, p("500"), ev(Compliance.COMPLIANT, t1 = true)),
            ClosedTrade(longPlan.copy(setup = "Pullback"), p("-750"), ev(Compliance.COMPLIANT, sl = true)),
            ClosedTrade(longPlan.copy(setup = "Pullback"), p("-250"), ev(Compliance.VIOLATION, sl = true)),
            ClosedTrade(longPlan, p("0"), ev(Compliance.INCOMPLETE)),
        )
        val r = PerformanceReport.of(trades).overall
        assertEquals(5, r.trades)
        assertEquals(40.0, r.winRatePct)
        assertEquals(40.0, r.lossRatePct)
        assertEquals(p("750"), r.averageProfit)
        assertEquals(p("-500"), r.averageLoss)
        assertEquals(1.5, r.realisedRiskReward)
        assertEquals(1.0, r.plannedRiskReward)
        assertEquals(50.0, r.t1ReachedPct)
        assertEquals(25.0, r.t2ReachedPct)
        assertEquals(50.0, r.stopLossExecutionPct)
        assertEquals(75.0, r.compliancePct)
        assertEquals(p("500"), r.netPnl)
        assertEquals(setOf("Breakout", "Pullback"), PerformanceReport.of(trades).bySetup.keys)
    }
}
