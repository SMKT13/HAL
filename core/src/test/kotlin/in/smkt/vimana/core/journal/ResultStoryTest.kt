package `in`.smkt.vimana.core.journal

import `in`.smkt.vimana.core.accounting.LossRecovery
import `in`.smkt.vimana.core.accounting.RealisedEvent
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.RealisedKind
import `in`.smkt.vimana.core.portfolio.RealisedRow
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Your booked result over time, with made-up trades. */
class ResultStoryTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun e(date: String, net: String, note: String? = null) = RealisedEvent(d(date), Paise.of(net), note)
    private fun row(date: String, type: InstrumentType, net: String, charges: String = "0") =
        RealisedRow(d(date), "HAL", 150, true, Paise.of(net) + Paise.of(charges), Paise.of(charges), RealisedKind.SQUARE_OFF, 1, type)

    @Test fun addsUpEachDayInDateOrderHoweverTheTradesArrive() {
        val s = ResultStory.of(listOf(e("2025-03-05", "300"), e("2025-01-02", "-1000"), e("2025-03-05", "-100")), emptyList())!!
        assertEquals(listOf(ResultPoint(d("2025-01-02"), Paise.of("-1000")), ResultPoint(d("2025-03-05"), Paise.of("-800"))), s.points)
    }

    @Test fun wonBackCountsFromTheLowestPoint() {
        val s = ResultStory.of(listOf(e("2025-01-02", "-1000"), e("2025-02-03", "-3000"), e("2025-03-05", "1000")), emptyList())!!
        assertEquals(ResultPoint(d("2025-02-03"), Paise.of("-4000")), s.lowest)
        assertEquals(Paise.of("1000"), s.wonBack)
        assertEquals(25, s.wonBackPercent)
    }

    @Test fun reachingTheSameLowAgainCountsFromTheLaterDay() {
        val s = ResultStory.of(listOf(e("2025-01-02", "-1000"), e("2025-02-03", "500"), e("2025-03-05", "-500")), emptyList())!!
        assertEquals(d("2025-03-05"), s.lowest?.date)
        assertEquals(Paise.ZERO, s.wonBack)
    }

    @Test fun neverBelowZeroHasNoLowestPoint() {
        val s = ResultStory.of(listOf(e("2025-01-02", "1000"), e("2025-02-03", "-400")), emptyList())!!
        assertNull(s.lowest)
        assertNull(s.wonBackPercent)
    }

    @Test fun pastZeroIsMoreThanAllOfTheLowestPoint() {
        val s = ResultStory.of(listOf(e("2025-01-02", "-1000"), e("2025-02-03", "1500")), emptyList())!!
        assertEquals(150, s.wonBackPercent)
    }

    @Test fun theLossEnteredAsOneFigureIsPartOfTheLineAndNamedApart() {
        val s = ResultStory.of(listOf(e("2025-01-02", "-1000"), e("2025-02-03", "-500", LossRecovery.CARRIED_FORWARD), e("2025-02-03", "50", "Fee refund")), emptyList())!!
        assertEquals(Paise.of("-1450"), s.points.last().total)
        assertEquals(ResultPoint(d("2025-02-03"), Paise.of("-500")), s.enteredAsOne)
    }

    @Test fun nothingBookedIsNoStory() = assertNull(ResultStory.of(emptyList(), emptyList()))

    @Test fun bestAndWorstAreAKindOfTradeInAFinancialYearAfterCharges() {
        val rows = listOf(
            row("2025-03-31", InstrumentType.FUTURE, "-900"), row("2025-04-01", InstrumentType.FUTURE, "700", charges = "50"),
            row("2025-06-01", InstrumentType.FUTURE, "100"), row("2025-06-02", InstrumentType.CALL, "-300"), row("2025-06-03", InstrumentType.EQUITY, "20"),
        )
        val s = ResultStory.of(rows.map { RealisedEvent(it.date, it.net, null) }, rows)!!
        assertEquals(ResultGroup(InstrumentType.FUTURE, FinancialYear(2025), Paise.of("800"), 2), s.best)
        assertEquals(ResultGroup(InstrumentType.FUTURE, FinancialYear(2024), Paise.of("-900"), 1), s.worst)
    }

    @Test fun putsAreCountedOverAllYearsAndNeverAsBestOrWorst() {
        val rows = listOf(row("2024-06-01", InstrumentType.PUT, "-5000"), row("2025-06-01", InstrumentType.PUT, "9000"), row("2025-06-02", InstrumentType.FUTURE, "10"))
        val s = ResultStory.of(rows.map { RealisedEvent(it.date, it.net, null) }, rows)!!
        assertEquals(ResultGroup(InstrumentType.PUT, null, Paise.of("4000"), 2), s.puts)
        assertEquals(InstrumentType.FUTURE, s.best?.type)
        assertNull(s.worst)
    }

    @Test fun withoutPutsThereIsNoPutsRow() {
        val rows = listOf(row("2025-06-02", InstrumentType.FUTURE, "-10"))
        val s = ResultStory.of(rows.map { RealisedEvent(it.date, it.net, null) }, rows)!!
        assertNull(s.puts)
        assertNull(s.best)
    }
}
