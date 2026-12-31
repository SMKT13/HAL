package `in`.smkt.vimana.core.planning

import `in`.smkt.vimana.core.accounting.CostMethod
import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.PortfolioSummary
import `in`.smkt.vimana.core.accounting.RealisedAdjustment
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.analysis.TechnicalSnapshot
import `in`.smkt.vimana.core.indicators.Indicators
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketClock
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.core.strategy.ClosingRules
import `in`.smkt.vimana.core.strategy.Direction
import java.time.LocalDate
import `in`.smkt.vimana.core.accounting.RecoveryPlanner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanningEngineTest {
    private fun p(r: String) = Paise.of(r)
    private val today = LocalDate.of(2026, 12, 12)
    private val exp = LocalDate.of(2026, 12, 29)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, exp, null, 150)
    private val call = Instrument("HAL", InstrumentType.CALL, exp, p("5700"), 150)
    private val put = Instrument("HAL", InstrumentType.PUT, exp, p("5300"), 150)
    private val carried = RealisedAdjustment(1, LocalDate.of(2026, 9, 1), p("-545632"), "${LossRecovery.CARRIED_FORWARD}: to Aug")

    private fun input(
        txns: List<Transaction> = emptyList(),
        adj: List<RealisedAdjustment> = listOf(carried),
        prices: Map<String, Paise> = emptyMap(),
        plans: List<OpenPlanInput> = emptyList(),
        cap: Paise? = null,
        target: LocalDate? = null,
        spot: SpotInput? = null,
        tech: TechnicalSnapshot? = null,
        day: LocalDate = today,
    ): PlanningInput {
        val s = PortfolioSummary.compute(txns, adj, CostMethod.FIFO, prices)
        return PlanningInput(day, MarketClock.Session.OPEN, s, LossRecovery.compute(s, day), plans, spot, tech, 5663.0, cap, target)
    }

    private fun kinds(i: PlanningInput) = PlanningEngine.build(i).actions.map { it.kind }

    @Test fun gapNeededPerMonthRoundsUpAndCountsThisMonth() {
        val g = PlanningEngine.gap(input(target = LocalDate.of(2027, 5, 31)))
        assertEquals(p("545632"), g.remainingRealised)
        assertEquals(6, g.monthsToTarget) // Dec..May
        assertEquals(RecoveryPlanner.perMonth(Paise(54563200L), 6), g.neededPerMonth) // rounded up to the rupee
        assertEquals(RecoveryPlanner.perSession(Paise(54563200L), 6), g.neededPerSession)
    }

    @Test fun gapWithoutTargetHasNoPace() {
        val g = PlanningEngine.gap(input())
        assertNull(g.monthsToTarget); assertNull(g.neededPerMonth); assertNull(g.onPace)
    }

    @Test fun capOffByDefaultAndIgnoresCarriedForward() {
        val i = input(adj = listOf(carried.copy(date = today)))
        val g = PlanningEngine.guard(i)
        assertEquals(GuardStatus.OFF, g.status)
        assertEquals(Paise.ZERO, g.realisedThisMonth)
        assertFalse(kinds(i.copy(monthlyLossCap = p("10000"))).contains(ActionKind.MONTHLY_CAP_HIT))
    }

    @Test fun capNearAndHit() {
        // Loss this month: (5500-5450)*150 + 40 charges = 7,540.
        val t = listOf(
            Transaction(1, fut, Side.BUY, 150, p("5500"), today.minusDays(3), p("20")),
            Transaction(2, fut, Side.SELL, 150, p("5450"), today.minusDays(1), p("20")),
        )
        assertEquals(GuardStatus.NEAR, PlanningEngine.guard(input(t, cap = p("10000"))).status)
        assertEquals(p("2460"), PlanningEngine.guard(input(t, cap = p("10000"))).roomLeft)
        assertEquals(GuardStatus.HIT, PlanningEngine.guard(input(t, cap = p("7540"))).status)
        assertEquals(GuardStatus.OK, PlanningEngine.guard(input(t, cap = p("20000"))).status)
        assertTrue(kinds(input(t, cap = p("7000"))).first() == ActionKind.MONTHLY_CAP_HIT)
    }

    @Test fun openPositionWithoutStopPlanIsFlagged() {
        val t = listOf(Transaction(1, fut, Side.BUY, 150, p("5500"), today, p("20")))
        val pr = mapOf(fut.key to p("5490"))
        assertTrue(ActionKind.NO_STOP_PLAN in kinds(input(t, prices = pr)))
        val plan = OpenPlanInput(9, fut.key, fut.label, Direction.LONG, p("5300"), p("5700"), p("5900"), p("5490"))
        assertFalse(ActionKind.NO_STOP_PLAN in kinds(input(t, prices = pr, plans = listOf(plan))))
        assertFalse(ActionKind.NO_STOP_PLAN in kinds(input(t, prices = pr, plans = listOf(plan.copy(planId = 10)))))
        assertTrue(ActionKind.NO_STOP_PLAN in kinds(input(t, prices = pr, plans = listOf(plan.copy(stopLoss = null)))))
    }

    /** Review 2026-12-31: the futures were still said to have no exit after one on a closing price was set. */
    @Test fun aLongWithAnExitOnAClosingPriceIsNotFlagged() {
        val closing = ClosingRules.status(ClosingLevels(p("5300"), null, null, today), emptyList(), today)
        fun flagged(side: Side, i: Instrument) = ActionKind.NO_STOP_PLAN in
            kinds(input(listOf(Transaction(1, i, side, 150, p("5500"), today, p("20"))), prices = mapOf(i.key to p("5490"))).copy(closing = closing))
        assertFalse(flagged(Side.BUY, fut))
        assertTrue(flagged(Side.SELL, fut), "the rule is only for a long")
        assertTrue(flagged(Side.SELL, call))
    }

    @Test fun longOptionsNeedNoStopPlanButShortOptionsDo() {
        val longPut = Transaction(1, put, Side.BUY, 150, p("40"), today, p("20"))
        val shortCall = Transaction(2, call, Side.SELL, 150, p("80"), today, p("20"))
        val pr = mapOf(put.key to p("35"), call.key to p("70"))
        val items = PlanningEngine.build(input(listOf(longPut, shortCall), prices = pr)).actions
        val flagged = items.filter { it.kind == ActionKind.NO_STOP_PLAN }.map { it.instrumentKey }
        assertEquals(listOf(call.key), flagged)
    }

    @Test fun nearStopTakesPriorityOverTarget() {
        val plan = OpenPlanInput(9, fut.key, fut.label, Direction.LONG, p("5400"), p("5450"), null, p("5410"))
        val k = kinds(input(plans = listOf(plan)))
        assertTrue(ActionKind.NEAR_STOP in k); assertFalse(ActionKind.NEAR_TARGET in k)
        assertTrue(ActionKind.NEAR_TARGET in kinds(input(plans = listOf(plan.copy(lastPrice = p("5600"), target1 = p("5650"))))))
        assertTrue(kinds(input(plans = listOf(plan.copy(lastPrice = null)))).isEmpty())
    }

    @Test fun nakedShortOptionsAndCoverage() {
        val shortCall = Transaction(1, call, Side.SELL, 150, p("80"), today, p("20"))
        val pr = mapOf(call.key to p("70"), fut.key to p("5490"), put.key to p("60"))
        assertTrue(ActionKind.NAKED_SHORT_OPTION in kinds(input(listOf(shortCall), prices = pr)))
        val longFut = Transaction(2, fut, Side.BUY, 150, p("5490"), today, p("20"))
        assertFalse(ActionKind.NAKED_SHORT_OPTION in kinds(input(listOf(shortCall, longFut), prices = pr)))
        val shortPut = Transaction(3, put, Side.SELL, 150, p("60"), today, p("20"))
        // Long futures do not cover a short put.
        assertTrue(ActionKind.NAKED_SHORT_OPTION in kinds(input(listOf(shortPut, longFut), prices = pr)))
        val longPut = Instrument("HAL", InstrumentType.PUT, exp, p("5200"), 150)
        val hedge = Transaction(4, longPut, Side.BUY, 150, p("30"), today, p("20"))
        assertFalse(ActionKind.NAKED_SHORT_OPTION in kinds(input(listOf(shortPut, hedge), prices = pr + (longPut.key to p("25")))))
    }

    /** Review 2026-12-29: weighted average merges lots into one, so the warning could never appear with that cost method. */
    @Test fun addingToALoserIsFlaggedWithTheWeightedAverageMethodToo() {
        val txns = listOf(Transaction(1, fut, Side.BUY, 150, p("5600"), today.minusDays(5), Paise.ZERO),
            Transaction(2, fut, Side.BUY, 150, p("5500"), today.minusDays(1), Paise.ZERO))
        CostMethod.entries.forEach { m ->
            val s = PortfolioSummary.compute(txns, emptyList(), m, mapOf(fut.key to p("5400")))
            val i = input().copy(summary = s, entries = PlanningInput.entriesOf(txns))
            assertTrue(ActionKind.ADDED_TO_LOSER in kinds(i), "$m")
        }
    }

    @Test fun addedToLoserOnlyWhenLosingAndAddedWorse() {
        val d = today
        assertTrue(RuleChecks.addedToLoser(listOf(d.minusDays(2) to 5600.0, d to 5500.0), true, 5400.0, 5550.0))
        assertFalse(RuleChecks.addedToLoser(listOf(d.minusDays(2) to 5500.0, d to 5600.0), true, 5400.0, 5550.0))
        assertFalse(RuleChecks.addedToLoser(listOf(d.minusDays(2) to 5600.0, d to 5500.0), true, 5700.0, 5550.0))
        assertTrue(RuleChecks.addedToLoser(listOf(d.minusDays(2) to 5400.0, d to 5500.0), false, 5600.0, 5450.0))
        assertFalse(RuleChecks.addedToLoser(listOf(d to 5600.0), true, 5400.0, 5600.0))
    }

    @Test fun expiryNearFlaggedWithinThreeDays() {
        val t = listOf(Transaction(1, fut, Side.BUY, 150, p("5500"), today, p("20")))
        val pr = mapOf(fut.key to p("5490"))
        assertFalse(ActionKind.EXPIRY_NEAR in kinds(input(t, prices = pr)))
        assertTrue(ActionKind.EXPIRY_NEAR in kinds(input(t, prices = pr, day = exp.minusDays(3))))
    }

    @Test fun unpricedAndStaleReported() {
        val t = listOf(Transaction(1, fut, Side.BUY, 150, p("5500"), today, p("20")))
        val k = kinds(input(t, spot = SpotInput(p("5490"), "NSE (delayed)", stale = true)))
        assertTrue(ActionKind.UNPRICED in k); assertTrue(ActionKind.STALE_PRICE in k)
    }

    private fun tech(close: Double) = TechnicalSnapshot(
        close, null, null, null, null, null, null, null, null, null, null, null, null, null,
        supports = listOf(Indicators.Level(5400.0, 3), Indicators.Level(5200.0, 2), Indicators.Level(5000.0, 2)),
        resistances = listOf(Indicators.Level(5600.0, 2)), bars = 250,
    )

    @Test fun zonesFromLevelsAndUnavailableWithoutData() {
        val r = PlanningEngine.build(input(spot = SpotInput(p("5490"), "Upstox", false), tech = tech(5490.0)))
        assertNull(r.zonesUnavailable)
        assertEquals(listOf("Breakout above 5,600", "Range 5,400–5,600", "Below 5,400", "Pullback below 5,200"), r.zones.map { it.title })
        assertEquals(1, r.zones.count { it.current })
        assertTrue(r.zones[1].current)
        val none = PlanningEngine.build(input())
        assertTrue(none.zones.isEmpty()); assertTrue(none.zonesUnavailable!!.contains("No HAL price"))
        // The tab has been called Market since 1.1.0 (review 2026-12-18).
        assertTrue(none.zonesUnavailable!!.endsWith("Refresh on the Market tab."))
    }

    @Test fun zonesWithMissingLevelsNeverShowPlaceholders() {
        val spot = SpotInput(p("5490"), "Upstox", false)
        val noSupport = tech(5490.0).copy(supports = emptyList())
        val z = PriceZones.zones(spot, noSupport, null)
        assertEquals(listOf("Breakout above 5,600", "Below 5,600 (no support found)"), z.map { it.title })
        assertTrue(z.none { it.title.contains("?") })
        val none = noSupport.copy(resistances = emptyList())
        assertTrue(PriceZones.zones(spot, none, 5400.0).isEmpty())
        val r = PlanningEngine.build(input(spot = spot, tech = none).copy(storedHigh = 5400.0))
        assertTrue(r.zonesUnavailable!!.contains("No support or resistance"))
    }

    @Test fun lossAtStopIncludesHedgePremium() {
        val r = PlanningEngine.lossAtStop(p("5500"), p("5400"), Direction.LONG, 150, 2, p("40"), 300)
        assertEquals(p("15000"), r.perLot)
        assertEquals(p("30000"), r.futuresLoss)
        assertEquals(p("12000"), r.hedgePremium)
        assertEquals(p("42000"), r.worstCase)
        assertTrue(r.stopValid)
        assertFalse(PlanningEngine.lossAtStop(p("5500"), p("5600"), Direction.LONG, 150, 1).stopValid)
        assertEquals(p("15000"), PlanningEngine.lossAtStop(p("5500"), p("5600"), Direction.SHORT, 150, 1).perLot)
    }

    @Test fun stopAlreadyBreachedStillAlertsForLongAndShort() {
        val long = OpenPlanInput(9, fut.key, fut.label, Direction.LONG, p("5400"), p("5800"), null, p("5000"))
        val a = PlanningEngine.actions(input(plans = listOf(long))).single { it.kind == ActionKind.NEAR_STOP }
        assertTrue("through its stop" in a.title, a.title)
        val short = long.copy(direction = Direction.SHORT, stopLoss = p("5600"), target1 = p("5200"), lastPrice = p("6000"))
        assertTrue(ActionKind.NEAR_STOP in kinds(input(plans = listOf(short))))
        // Far from the stop on the safe side: nothing.
        assertFalse(ActionKind.NEAR_STOP in kinds(input(plans = listOf(long.copy(lastPrice = p("5600"))))))
    }

    @Test fun targetAlreadyPassedIsReported() {
        val long = OpenPlanInput(9, fut.key, fut.label, Direction.LONG, p("5000"), p("5500"), null, p("5900"))
        val a = PlanningEngine.actions(input(plans = listOf(long))).single { it.kind == ActionKind.NEAR_TARGET }
        assertTrue("reached a target" in a.title, a.title)
    }

    /** Review 2026-12-24: from the day after expiry Today said nothing, although the contract still had to be settled. */
    @Test fun anExpiredContractAsksToBeSettledAndNothingElse() {
        val short = Transaction(1, call, Side.SELL, 150, p("80"), today, p("20"))
        val expired = PlanningEngine.build(input(listOf(short), day = exp.plusDays(1))).actions
        assertEquals(listOf("${call.label} has expired"), expired.map { it.title })
        assertTrue("Settle" in expired.single().detail, expired.single().detail)
        assertEquals(Severity.WARN, expired.single().severity)
        // On expiry day itself it is still an open contract.
        assertTrue(ActionKind.EXPIRY_NEAR in kinds(input(listOf(short), day = exp)))
    }

    /** Review 2026-12-24: stock futures and options settle in shares, which the expiry reminder did not say. */
    @Test fun expiryReminderSaysStockContractsSettleInShares() {
        fun detail(i: Instrument, side: Side) = PlanningEngine.build(input(listOf(Transaction(1, i, side, 150, p("50"), today, p("20"))),
            day = exp.minusDays(2))).actions.single { it.kind == ActionKind.EXPIRY_NEAR }.detail
        assertTrue("full contract value" in detail(fut, Side.BUY), detail(fut, Side.BUY))
        assertTrue("deliver" in detail(fut, Side.SELL), detail(fut, Side.SELL))
        assertTrue("in the money" in detail(put, Side.BUY), detail(put, Side.BUY))
    }

    @Test fun aCloseBelowYourExitComesFirstWhileThePositionIsOpen() {
        val levels = `in`.smkt.vimana.core.strategy.ClosingLevels(p("900"), null, null, today.minusDays(3))
        fun bar(c: Double) = `in`.smkt.vimana.core.analysis.DayBar(today.minusDays(1), c, c, c, c, 1)
        fun actions(c: Double) = PlanningEngine.build(
            input().copy(closing = `in`.smkt.vimana.core.strategy.ClosingRules.status(levels, listOf(bar(c)), today.minusDays(3)))).actions
        assertEquals(ActionKind.CLOSE_EXIT, actions(890.0).first().kind)
        assertEquals(Severity.ALERT, actions(890.0).first().severity)
        assertTrue(actions(910.0).none { it.kind == ActionKind.CLOSE_EXIT })
    }
}
