package `in`.smkt.vimana.core.market

import java.time.LocalDate
import java.time.YearMonth

/**
 * Is stored quarterly data older than the latest quarter that should have been reported?
 * Listed companies must publish results within 45 days of a quarter end, or 60 days for the
 * March (year-end) quarter (SEBI LODR regulation 33).
 */
object FinancialsFreshness {
    private const val NORMAL_DAYS = 45L
    private const val YEAR_END_DAYS = 60L
    private const val QUARTER_MONTHS = 3L
    private const val LOOK_BACK = 6

    /** The deadline for results of the quarter ending in [quarterEnd]. */
    fun dueBy(quarterEnd: YearMonth): LocalDate =
        quarterEnd.atEndOfMonth().plusDays(if (quarterEnd.month == java.time.Month.MARCH) YEAR_END_DAYS else NORMAL_DAYS)

    /** The newest quarter-end month whose results were due on or before [today]. */
    fun latestDue(today: LocalDate): YearMonth {
        // The last quarter-end month strictly before the current month.
        val q = generateSequence(YearMonth.from(today).minusMonths(1)) { it.minusMonths(1) }.first { it.monthValue % QUARTER_MONTHS.toInt() == 0 }
        return generateSequence(q) { it.minusMonths(QUARTER_MONTHS) }.take(LOOK_BACK).first { !dueBy(it).isAfter(today) }
    }

    /** A warning when [latestStored] is older than the latest quarter due, else null. */
    fun warning(latestStored: YearMonth?, today: LocalDate): String? {
        val due = latestDue(today)
        return when {
            latestStored == null -> null
            latestStored < due -> "Stale: latest stored quarter is $latestStored, but results for the quarter ending $due were due by ${dueBy(due)}."
            else -> null
        }
    }
}
