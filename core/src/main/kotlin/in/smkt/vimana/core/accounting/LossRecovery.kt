package `in`.smkt.vimana.core.accounting

import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.time.YearMonth

/** A realised amount on a date. [note] is set for manual adjustments, null for closed trades. */
data class RealisedEvent(val date: LocalDate, val amount: Paise, val note: String?)

/**
 * Tracks progress towards a lifetime net P&L of zero.
 *
 * The starting point is the lifetime position on the date of the carried-forward loss the owner enters
 * (adjustments whose note starts with [CARRIED_FORWARD]): that loss plus anything recorded with an earlier
 * date (trades entered one by one are not part of the carried-forward figure, so they are added to it).
 * Everything realised from that date on, trades and other adjustments, counts as recovery. So
 * starting loss − recovered = remaining, whenever anything is left to recover. Figures are arithmetic on recorded data only; nothing is forecast except the
 * clearly labelled "at the recent average" pace, which is just remaining ÷ average.
 */
data class LossRecovery(
    /**
     * Loss at the start date, as a positive amount: the carried-forward loss plus the net of everything dated
     * earlier ([beforeStart]); zero if no carried-forward loss is entered or the start was not a loss.
     */
    val startingLoss: Paise,
    val startDate: LocalDate?,
    /** Realised since the starting point (trades + other adjustments), net of charges. */
    val recoveredSoFar: Paise,
    /** Loss still to recover on a realised basis; zero once lifetime realised is not negative. */
    val remainingRealised: Paise,
    /** Remaining if open positions were closed at current prices; null when any price is missing. */
    val remainingIncludingOpen: Paise?,
    /** 0..1 share of the starting loss recovered (realised basis); null without a starting loss. */
    val progress: Double?,
    /** Realised per calendar month since the start, oldest first, up to the last 12 months. */
    val monthly: List<Pair<YearMonth, Paise>>,
    /** Average of the months listed (including losing months); null with no months. */
    val averageMonthly: Paise?,
    /** Months to zero at [averageMonthly]; null if the average is not positive or nothing remains. */
    val monthsAtAverage: Int?,
    /** Largest fall from a running peak of lifetime realised P&L (see [RecoveryPlanner.peakDrawdown]). */
    val peakDrawdown: Paise = Paise.ZERO,
    /** Lifetime net including open positions at current prices; null when a price is missing. */
    val lifetimeNet: Paise? = null,
    /**
     * The carried-forward loss as entered, positive; zero if none. Negative after an import whose trades lost more than the
     * figure that covered them: everything else in the owner's history was then a profit of that size.
     */
    val carriedForward: Paise = Paise.ZERO,
    /** Net realised of trades and other entries dated before the start date (negative = loss); zero without a start. */
    val beforeStart: Paise = Paise.ZERO,
) {
    val goalReached: Boolean get() = remainingRealised.value == 0L && (startingLoss.value > 0 || recoveredSoFar.value != 0L)

    companion object {
        const val CARRIED_FORWARD = "Carried-forward loss"

        fun isCarriedForward(note: String?) = note?.startsWith(CARRIED_FORWARD) == true

        fun compute(summary: PortfolioSummary, today: LocalDate): LossRecovery {
            val starts = summary.realisedEvents.filter { isCarriedForward(it.note) }
            val carried = Paise(-starts.sumOf { it.amount.value })
            val startDate = starts.minOfOrNull { it.date }
            val others = summary.realisedEvents.filter { !isCarriedForward(it.note) }
            val before = if (startDate == null) Paise.ZERO else Paise(others.filter { it.date.isBefore(startDate) }.sumOf { it.amount.value })
            // The loss standing on the start date: what was carried forward plus whatever was recorded before it.
            val startingLoss = if (starts.isEmpty()) Paise.ZERO else Paise(maxOf(0L, carried.value - before.value))
            val after = others.filter { startDate == null || !it.date.isBefore(startDate) }
            val recovered = Paise(after.sumOf { it.amount.value })
            val remaining = Paise(maxOf(0L, -summary.lifetimeRealised.value))
            val remainingOpen = summary.lifetimeNet?.let { Paise(maxOf(0L, -it.value)) }
            val progress = if (startingLoss.value > 0) ((startingLoss.value - remaining.value).toDouble() / startingLoss.value).coerceIn(0.0, 1.0) else null

            val first = YearMonth.from(startDate ?: after.minOfOrNull { it.date } ?: today)
            val last = YearMonth.from(today)
            val months = generateSequence(maxOf(first, last.minusMonths(11))) { it.plusMonths(1) }.takeWhile { !it.isAfter(last) }.toList()
            val byMonth = after.groupBy { YearMonth.from(it.date) }.mapValues { (_, v) -> Paise(v.sumOf { it.amount.value }) }
            val monthly = months.map { it to (byMonth[it] ?: Paise.ZERO) }
            val avg = if (monthly.isEmpty()) null else Paise(monthly.sumOf { it.second.value } / monthly.size)
            val monthsAt = if (avg != null && avg.value > 0 && remaining.value > 0) ((remaining.value + avg.value - 1) / avg.value).toInt() else null
            return LossRecovery(startingLoss, startDate, recovered, remaining, remainingOpen, progress, monthly, avg, monthsAt,
                RecoveryPlanner.peakDrawdown(summary.realisedEvents), summary.lifetimeNet, carried, before)
        }
    }
}
