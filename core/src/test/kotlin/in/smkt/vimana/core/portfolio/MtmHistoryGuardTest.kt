package `in`.smkt.vimana.core.portfolio

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Review 2026-12-17, finding 2: a day's P&L is saved only from prices of that day's session. */
class MtmHistoryGuardTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val day = LocalDate.of(2026, 12, 17)
    private fun at(d: LocalDate, h: Int, m: Int): Instant = d.atTime(h, m).atZone(ist).toInstant()

    @Test fun pricesFromTodaysSessionCanBeRecorded() {
        assertTrue(MtmHistory.canRecord(listOf(at(day, 9, 15), at(day, 15, 30)), day, ist))
        assertTrue(MtmHistory.canRecord(emptyList(), day, ist))
    }

    @Test fun preOpenYesterdayOrMissingPricesAreRefused() {
        assertFalse(MtmHistory.canRecord(listOf(at(day, 9, 14)), day, ist))
        assertFalse(MtmHistory.canRecord(listOf(at(day, 10, 0), at(day.minusDays(1), 15, 30)), day, ist))
        assertFalse(MtmHistory.canRecord(listOf(at(day, 10, 0), null), day, ist))
        assertFalse(MtmHistory.canRecord(listOf(at(day.plusDays(1), 10, 0)), day, ist))
    }
}

/** Review 2026-12-17, finding 3: an option price with no trade today is never stamped as today's. */
class OptionPriceTimeTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val now = LocalDate.of(2026, 12, 17).atTime(11, 0).atZone(ist).toInstant()
    private val midnightMinus = LocalDate.of(2026, 12, 17).atStartOfDay(ist).toInstant().minusMillis(1)

    @Test fun tradedTodayIsNow() = kotlin.test.assertEquals(now, MtmHistory.optionPriceTime(25, 1000, null, now, ist))

    @Test fun noTradeTodayIsBeforeToday() {
        kotlin.test.assertEquals(midnightMinus, MtmHistory.optionPriceTime(0, 1000, null, now, ist))
        kotlin.test.assertEquals(midnightMinus, MtmHistory.optionPriceTime(null, 1000, 900L to now, now, ist))
        val older = now.minusSeconds(5 * 86400)
        kotlin.test.assertEquals(older, MtmHistory.optionPriceTime(0, 1000, 1000L to older, now, ist))
        // A same price stored earlier today while it traded keeps no today stamp once volume reads 0.
        kotlin.test.assertEquals(midnightMinus, MtmHistory.optionPriceTime(0, 1000, 1000L to now.minusSeconds(60), now, ist))
    }
}
