package `in`.smkt.vimana.core

import `in`.smkt.vimana.core.Fixtures.D1
import `in`.smkt.vimana.core.Fixtures.FUT
import `in`.smkt.vimana.core.Fixtures.p
import `in`.smkt.vimana.core.Fixtures.put
import `in`.smkt.vimana.core.accounting.*
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.Bound
import `in`.smkt.vimana.core.risk.HedgeAnalysis
import `in`.smkt.vimana.core.risk.Leg
import `in`.smkt.vimana.core.risk.recoveryPrices
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The accounting fixture from the Vimana specification (section 12). Not live data. */
class SpecFixtureTest {
    private val put4400 = put("4400")
    private val txns = listOf(
        Transaction(1, FUT, Side.BUY, 300, p("4927.35"), D1),
        Transaction(2, put4400, Side.BUY, 300, p("29.45"), D1),
    )
    private val adjustments = listOf(RealisedAdjustment(1, D1.minusDays(30), p("-43900"), "Historical net realised loss"))
    private val prices = mapOf(FUT.key to p("4805.20"), put4400.key to p("10.00"))

    private val summary = PortfolioSummary.compute(txns, adjustments, CostMethod.FIFO, prices)
    private val ledger = AccountingEngine().process(txns, adjustments)
    private val legs = ledger.openPositions.map { Leg.from(it) }
    private val hedge = HedgeAnalysis.of(legs, prices)

    @Test fun putPremium() = assertEquals(p("8835"), hedge.hedgePremium)
    @Test fun investedPremium() = assertEquals(p("8835"), summary.investedPremium)
    @Test fun hedgeCoverage() = assertEquals(100.0, hedge.coveragePct)
    @Test fun unhedged() { assertEquals(300, hedge.hedgedQty); assertEquals(0, hedge.unhedgedQty) }
    @Test fun hedgeValue() = assertEquals(p("3000"), hedge.hedgeValue)
    @Test fun breakEven() = assertEquals(listOf(p("4956.80")), hedge.breakEvens)
    @Test fun maxExpiryLoss() = assertEquals(p("-167040"), (hedge.maxExpiryLoss as Bound.Finite).amount)

    @Test fun futuresOpenPnl() {
        val v = summary.valuations.first { it.position.instrument == FUT }
        assertEquals(p("-36645"), v.unrealisedGross)
    }

    @Test fun putOpenPnl() {
        val v = summary.valuations.first { it.position.instrument == put4400 }
        assertEquals(p("-5835"), v.unrealisedGross)
    }

    @Test fun totalOpenPnl() = assertEquals(p("-42480"), summary.openPnl)
    @Test fun conditionalDownside() = assertEquals(p("124560"), hedge.conditionalDownside)
    @Test fun lifetimeRealised() = assertEquals(p("-43900"), summary.lifetimeRealised)
    @Test fun lifetimeNet() = assertEquals(p("-86380"), summary.lifetimeNet)

    @Test fun recoverySettlementPrice() {
        val r = recoveryPrices(legs, ledger.lifetimeRealised)
        assertEquals(1, r.size)
        assertTrue(abs(r[0].rupees - 5103.13) < 0.01, "got ${r[0]}")
    }

    @Test fun ledgerReconciles() = assertEquals(Paise.ZERO, ledger.reconciliationDifference())

    @Test fun lossRecoveryForFixture() {
        // The fixture's historical loss entered as the carried-forward figure.
        val r = `in`.smkt.vimana.core.accounting.LossRecovery.compute(
            `in`.smkt.vimana.core.accounting.PortfolioSummary.compute(
                txns, listOf(`in`.smkt.vimana.core.accounting.RealisedAdjustment(1, D1, p("-43900"), "${`in`.smkt.vimana.core.accounting.LossRecovery.CARRIED_FORWARD}")),
                `in`.smkt.vimana.core.accounting.CostMethod.FIFO, prices,
            ),
            D1.plusDays(1),
        )
        assertEquals(p("43900"), r.startingLoss)
        assertEquals(p("43900"), r.remainingRealised)
        assertEquals(p("86380"), r.remainingIncludingOpen)
        assertEquals(0.0, r.progress!!, 0.0)
    }
}
