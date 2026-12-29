package `in`.smkt.vimana.core.widget

import `in`.smkt.vimana.core.money.Paise
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetTextTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 15, 14, 30, 0, 0, ist)
    private fun p(s: String) = Paise.of(s)

    @Test fun priceChangeAndTimeToday() {
        val w = WidgetTexts.build(p("4980.35"), p("4900.00"), now.minusMinutes(5), now, false, null, null)
        assertEquals("4,980.35", w.price)
        assertEquals("+80.35 (+1.64%)", w.change)
        assertEquals(Move.UP, w.move)
        assertEquals("14:25", w.asOf)
        assertNull(w.mine)
        assertFalse("Loss" in w.description) // private figures stay off unless turned on
    }

    @Test fun olderPriceShowsItsDateAndFallIsDown() {
        val w = WidgetTexts.build(p("4800"), p("4900"), now.minusDays(3), now, false, null, null)
        assertEquals("12 Dec, 14:30", w.asOf)
        assertEquals(Move.DOWN, w.move)
        assertTrue(w.change.startsWith("−100.00"), w.change)
        assertTrue(WidgetTexts.isStale(now.minusDays(3), now.toLocalDate()))
    }

    /** Review 2026-12-29: month names followed the phone's language while every other word stayed English. */
    @Test fun monthNamesStayEnglishWhateverThePhonesLanguage() {
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("hi-IN"))
            assertEquals("12 Dec, 14:30", WidgetTexts.build(p("4800"), p("4900"), now.minusDays(3), now, false, null, null).asOf)
        } finally { java.util.Locale.setDefault(before) }
    }

    @Test fun missingValuesAreDashesNeverZero() {
        val w = WidgetTexts.build(null, null, null, now, true, null, null)
        assertEquals("—", w.price)
        assertEquals("—", w.change)
        assertEquals(Move.UNKNOWN, w.move)
        assertEquals("Not updated yet", w.asOf)
        assertEquals("Today —\nLoss left —", w.mine)
    }

    @Test fun ownFiguresOnlyWhenTurnedOn() {
        val w = WidgetTexts.build(p("4980"), p("4980"), now, now, true, p("-12500.40"), p("159740"))
        assertEquals(Move.FLAT, w.move)
        assertEquals("Today −₹12,500\nLoss left ₹1,59,740", w.mine)
        assertTrue(w.description.endsWith("Loss left ₹1,59,740"), w.description)
    }

    @Test fun ownPnlFromAnEarlierSessionShowsItsDate() {
        val w = WidgetTexts.build(p("4980"), p("4980"), now, now, true, p("-12500"), p("159740"), pnlDay = now.toLocalDate().minusDays(1))
        assertEquals("14 Dec −₹12,500\nLoss left ₹1,59,740", w.mine)
        val today = WidgetTexts.build(p("4980"), p("4980"), now, now, true, p("-12500"), p("159740"), pnlDay = now.toLocalDate())
        assertTrue(today.mine!!.startsWith("Today "), today.mine)
    }
}
