package `in`.smkt.vimana

import `in`.smkt.vimana.core.ask.AskPage
import `in`.smkt.vimana.ui.askPageOf
import `in`.smkt.vimana.ui.plan.limitText
import `in`.smkt.vimana.ui.portfolio.JournalPage
import `in`.smkt.vimana.ui.portfolio.PositionTool
import `in`.smkt.vimana.core.accounting.Lot
import `in`.smkt.vimana.core.accounting.Position
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.HedgeAnalysis
import `in`.smkt.vimana.core.risk.HedgeGap
import `in`.smkt.vimana.core.risk.Leg
import `in`.smkt.vimana.core.risk.PriceLadder
import `in`.smkt.vimana.data.db.PriceAlertEntity
import `in`.smkt.vimana.core.analysis.LevelFit
import `in`.smkt.vimana.ui.analysis.ChartLevel
import `in`.smkt.vimana.ui.analysis.MarketTopic
import `in`.smkt.vimana.ui.analysis.chartLevels
import `in`.smkt.vimana.ui.analysis.labelTops
import `in`.smkt.vimana.ui.analysis.levelText
import `in`.smkt.vimana.ui.analysis.levelsOffChart
import `in`.smkt.vimana.ui.analysis.moveDay
import `in`.smkt.vimana.ui.portfolio.coverText
import `in`.smkt.vimana.ui.portfolio.exitLevel
import `in`.smkt.vimana.ui.portfolio.floorText
import `in`.smkt.vimana.ui.portfolio.plainName
import `in`.smkt.vimana.ui.portfolio.sizeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Words and choices on the Position page, and the day named beside Market's price. */
class PositionPageTest {
    private val expiry = LocalDate.of(2026, 12, 29)
    private val fut = Instrument("HAL", InstrumentType.FUTURE, expiry, lotSize = 150)
    private val put = Instrument("HAL", InstrumentType.PUT, expiry, Paise.of("4400"), 150)

    @Test fun contractsAndSizesReadAsPlainWords() {
        assertEquals("Futures 29 Dec", plainName(fut))
        assertEquals("4400 put 29 Dec", plainName(put))
        assertEquals("4400.50 put 29 Dec", plainName(put.copy(strike = Paise.of("4400.50"))))
        assertEquals("HAL shares", plainName(Instrument("HAL", InstrumentType.EQUITY)))
        assertEquals("1 lot", sizeText(fut, -150))
        assertEquals("1.5 lots", sizeText(fut, 225))
        assertEquals("40 shares", sizeText(Instrument("HAL", InstrumentType.EQUITY), 40))
    }

    @Test fun todayNamesALossLimitOnlyWhenThereIsOne() {
        val long = Leg(fut, 300, Paise.of("5000") * 300)
        val hedged = PriceLadder.of(listOf(long, Leg(put, 300, Paise.of("30") * 300)), Paise.of("4900"))!!
        assertEquals("Your loss stops at ₹1,89,000 until 29 Dec, at expiry.", limitText(hedged, HedgeGap(expiry, 300, null)).text)
        assertEquals("Your loss stops at ₹1,89,000, at expiry.", limitText(hedged, null).text)
        val open = PriceLadder.of(listOf(long), Paise.of("4900"))!!
        assertEquals("There is no floor: the loss keeps growing as HAL falls.", limitText(open, null).text)
    }

    @Test fun theChartDrawsEntryWarningAndPutsAndNamesWhatDoesNotFit() {
        val legs = listOf(Leg(fut, 300, Paise.of("5000") * 300), Leg(put, 300, Paise.of("30") * 300))
        val levels = chartLevels(PriceLadder.of(legs, Paise.of("4900"), warning = Paise.of("4700")))
        assertEquals(listOf("Entry 5,000", "Warning 4,700", "Floor 4,400"), levels.map(::levelText))
        assertEquals(emptyList<ChartLevel>(), chartLevels(null))
        // Without a cap there is no floor to draw.
        assertEquals(listOf("Entry 5,000"), chartLevels(PriceLadder.of(legs.take(1), Paise.of("4900"))).map(::levelText))
        assertEquals("Below this chart: Warning 4,700, Floor 4,400", levelsOffChart(LevelFit.of(4950.0, 5010.0, levels) { it.price }))
        assertNull(levelsOffChart(LevelFit.of(4300.0, 5100.0, levels) { it.price }))
    }

    @Test fun chartLabelsNeverOverlapOrLeaveTheChart() {
        assertEquals(listOf(10f, 30f, 60f), labelTops(listOf(10f, 12f, 60f), listOf(20f, 20f, 20f), 100f))
        assertEquals(listOf(40f, 60f, 80f), labelTops(listOf(85f, 90f, 95f), listOf(20f, 20f, 20f), 100f))
        assertEquals(listOf(0f), labelTops(listOf(-8f), listOf(20f), 100f))
    }

    @Test fun askKnowsWhichScreenItCameFrom() {
        assertEquals(AskPage.TODAY, askPageOf("plan/recovery"))
        assertEquals(AskPage.POSITION, askPageOf(PositionTool.HEDGE.route))
        assertEquals(AskPage.MARKET, askPageOf("analysis"))
        assertEquals(AskPage.MARKET, askPageOf(MarketTopic.HISTORY.route))
        assertEquals(AskPage.JOURNAL, askPageOf(JournalPage.TRADES.route))
        assertEquals(AskPage.OTHER, askPageOf("settings"))
    }

    @Test fun theFloorSaysHowLongItHoldsAndNeverPromisesOneThatIsNotThere() {
        val long = Leg(fut, 300, Paise.of("5000") * 300)
        val hedged = PriceLadder.of(listOf(long, Leg(put, 300, Paise.of("30") * 300)), Paise.of("4900"))!!
        assertEquals("This floor holds until 29 Dec.", floorText(hedged, HedgeGap(expiry, 300, null)))
        assertEquals("Below that you lose no more.", floorText(hedged, null))
        assertEquals("There is no floor: the loss keeps growing as HAL falls.", floorText(PriceLadder.of(listOf(long), Paise.of("4900"))!!, null))
    }

    @Test fun coverNamesItsEndDateWhenThePutsEndFirst() {
        val later = fut.copy(expiry = expiry.plusMonths(2))
        fun cover(f: Instrument) = coverText(HedgeAnalysis.of(listOf(Leg(f, 300, Paise.of("5000") * 300), Leg(put, 300, Paise.of("30") * 300)), emptyMap()))
        assertEquals("100% until 29 Dec", cover(later))
        assertEquals("100% covered", cover(fut))
    }

    private fun alert(id: Long, dir: String, level: Long, fired: Long? = null) = PriceAlertEntity(id = id, legKey = fut.key, underlying = "HAL",
        watchKey = "HAL:EQUITY", direction = dir, levelPaise = level, note = "", legQuantityAtCreate = 300, createdAtMillis = 0, firedAtMillis = fired)

    @Test fun theExitLevelIsTheNearestLiveAlertOnTheLosingSide() {
        fun pos(long: Boolean) = Position(fut, listOf(Lot(1, expiry, 300, long, Paise.of("5000") * 300, Paise.ZERO)), Paise.ZERO, Paise.ZERO, expiry)
        val alerts = listOf(alert(1, "BELOW", 460_000), alert(2, "BELOW", 470_000), alert(3, "ABOVE", 520_000),
            alert(4, "BELOW", 480_000, fired = 1), alert(5, "BELOW", 490_000))
        assertEquals(Paise.of("4700"), exitLevel(pos(long = true), emptyList(), alerts, brokenAlerts = setOf(5))?.first)
        assertEquals(Paise.of("5200"), exitLevel(pos(long = false), emptyList(), alerts, emptySet())?.first)
        assertNull(exitLevel(pos(long = true), emptyList(), emptyList(), emptySet()))
    }

    /** 1.15.2 said "Today" beside a price from an earlier day. */
    @Test fun marketSaysTodayOnlyForTodaysSession() {
        val zone = ZoneId.of("Asia/Kolkata")
        val thursday = LocalDate.of(2026, 12, 24)
        val close = thursday.atTime(15, 30).atZone(zone).toInstant().toEpochMilli()
        assertEquals("Today · ", moveDay(close, thursday, emptyMap()))
        assertEquals("", moveDay(close, LocalDate.of(2026, 12, 26), emptyMap()))
        // Before the open, a fresh fetch still carries the last session's price.
        val early = LocalDate.of(2026, 12, 28).atTime(8, 30).atZone(zone).toInstant().toEpochMilli()
        assertEquals("", moveDay(early, LocalDate.of(2026, 12, 28), emptyMap()))
    }
}
