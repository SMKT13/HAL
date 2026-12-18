package `in`.smkt.vimana.core.portfolio

import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LegReturnsTest {
    private fun rs(r: Double) = Paise(Math.round(r * 100))

    @Test fun legsAreRankedByReturnOnTheirOpeningCost() {
        // Long future 150 @ 4,925 now 5,415: +73,500 on 7,38,750 = +9.95%.
        // Short 5100 CE 150 @ 124.50 now 300: −26,325 on 18,675 = −140.96%.
        // Long 4400 PE 300 @ 29.45 now 31: +465 on 8,835 = +5.26%.
        val r = LegReturns.of(listOf(
            Triple("CE", rs(-26_325.0), rs(18_675.0)),
            Triple("FUT", rs(73_500.0), rs(738_750.0)),
            Triple("PE", rs(465.0), rs(8_835.0)),
        ))
        assertEquals(listOf("FUT", "PE", "CE"), r.ranked.map { it.key })
        assertEquals(9.95, r.ranked[0].returnPct, 0.005)
        assertEquals(-140.96, r.ranked[2].returnPct, 0.005)
        assertEquals("FUT", r.top!!.key)
        assertEquals("CE", r.weakest!!.key)
        assertEquals(2, r.ahead)
        assertEquals(1, r.behind)
        assertEquals(rs(47_640.0), r.total)
        assertEquals(0, r.unpriced)
    }

    @Test fun unpricedLegsAreLeftOutAndCounted() {
        val r = LegReturns.of(listOf(Triple("FUT", rs(1_000.0), rs(100_000.0)), Triple("PE", null, rs(8_835.0)), Triple("X", rs(5.0), Paise.ZERO)))
        assertEquals(listOf("FUT"), r.ranked.map { it.key })
        assertEquals(2, r.unpriced)
    }

    @Test fun noTopWhenNothingGainsAndNoWeakestWhenNothingLoses() {
        val losing = LegReturns.of(listOf(Triple("A", rs(-10.0), rs(100.0)), Triple("B", rs(-50.0), rs(100.0))))
        assertNull(losing.top)
        assertEquals("B", losing.weakest!!.key)
        val gaining = LegReturns.of(listOf(Triple("A", rs(10.0), rs(100.0))))
        assertNull(gaining.weakest)
        assertEquals("A", gaining.top!!.key)
    }

    @Test fun runningTotalAndGreenRedDays() {
        val d = LocalDate.of(2026, 12, 1)
        val rows = listOf(
            DailyMtm(d, rs(1_000.0), null), DailyMtm(d.plusDays(1), rs(-400.0), null),
            DailyMtm(d.plusDays(2), Paise.ZERO, null), DailyMtm(d.plusDays(5), rs(250.0), null),
        )
        assertEquals(listOf(rs(1_000.0), rs(600.0), rs(600.0), rs(850.0)), MtmHistory.running(rows))
        assertEquals(2 to 1, MtmHistory.greenRedDays(rows))
    }
}
