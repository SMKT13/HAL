package `in`.smkt.vimana.core.widget

import `in`.smkt.vimana.core.market.Candle
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetChartTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 12, 24)
    private fun at(h: Int, m: Int, d: LocalDate = day): ZonedDateTime = d.atTime(h, m).atZone(ist)
    private fun bar(t: ZonedDateTime, open: Double, close: Double) = Candle(t.toInstant(), open, maxOf(open, close) + 1, minOf(open, close) - 1, close, 10)

    @Test fun halfADayFillsHalfTheWidth() {
        val bars = (0 until 36).map { bar(at(9, 15).plusMinutes(it * 5L), 100.0 + it, 101.0 + it) } // to 12:15
        val c = assertNotNull(WidgetChart.of(bars, day, 140.0, at(12, 22), 90.0))
        assertEquals(0f, c.points.first().x)
        assertEquals(187f / 375f, c.points.last().x)
        assertEquals(0f, c.points.last().y) // the highest price is at the top
        assertEquals(1f, c.previousCloseY) // the lowest, yesterday's close, at the bottom
        assertEquals(99.0, c.low)
        assertEquals(140.0, c.high)
    }

    @Test fun onlyTheSessionsOwnBarsCount() {
        val yesterday = bar(at(15, 25, day.minusDays(1)), 500.0, 500.0)
        val preOpen = bar(at(9, 5), 500.0, 500.0)
        val c = assertNotNull(WidgetChart.of(listOf(yesterday, preOpen, bar(at(9, 15), 100.0, 101.0)), day, 102.0, at(9, 21), null))
        assertEquals(102.0, c.high)
        assertNull(c.previousCloseY)
        assertNull(WidgetChart.of(listOf(yesterday), day, 102.0, at(9, 21), null))
    }

    @Test fun aGapBeforeThePriceIsNotDrawnOver() {
        assertNull(WidgetChart.of(listOf(bar(at(9, 15), 100.0, 101.0)), day, 120.0, at(14, 0), 99.0))
    }

    @Test fun aPriceAfterTheCloseEndsTheLineAtTheClose() {
        val bars = listOf(bar(at(15, 20), 100.0, 101.0), bar(at(15, 25), 101.0, 102.0))
        listOf(at(15, 58), at(10, 0, day.plusDays(2))).forEach { asOf ->
            val c = assertNotNull(WidgetChart.of(bars, day, 103.0, asOf, null))
            assertEquals(1f, c.points.last().x)
            assertEquals(1, c.points.count { it.x == 1f }) // the close replaces the last bar, no step at the edge
        }
    }

    @Test fun aFlatDaySitsInTheMiddle() {
        val flat = Candle(at(9, 15).toInstant(), 100.0, 100.0, 100.0, 100.0, 10)
        assertTrue(assertNotNull(WidgetChart.of(listOf(flat), day, 100.0, at(9, 25), 100.0)).points.all { it.y == 0.5f })
    }

    @Test fun dayRangeIsShownAndReadOut() {
        val c = WidgetChart.of(listOf(bar(at(9, 15), 5700.0, 5656.0)), day, 5678.0, at(9, 25), 5727.25)
        val w = WidgetTexts.build(Paise.of("5678"), Paise.of("5727.25"), at(9, 25), at(9, 30), false, null, null, chart = c)
        assertEquals("Day 5,655 to 5,701", w.day)
        assertTrue(w.description.endsWith("Day 5,655 to 5,701"), w.description)
    }
}
