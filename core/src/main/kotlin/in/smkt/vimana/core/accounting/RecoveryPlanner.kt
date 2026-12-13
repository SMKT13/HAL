package `in`.smkt.vimana.core.accounting

import `in`.smkt.vimana.core.money.Paise

/** Peak drawdown of lifetime realised P&L and what a chosen recovery horizon asks for. */
object RecoveryPlanner {
    /**
     * Largest fall from a running peak of cumulative realised P&L (all events in date order, including the
     * carried-forward loss), as a positive amount. The running total starts at ₹0, so an opening loss counts.
     */
    fun peakDrawdown(events: List<RealisedEvent>): Paise {
        var total = 0L
        var peak = 0L
        var worst = 0L
        events.sortedBy { it.date }.forEach { e ->
            total += e.amount.value
            peak = maxOf(peak, total)
            worst = maxOf(worst, peak - total)
        }
        return Paise(worst)
    }

    /** Monthly amount needed to recover [remaining] in [months] months, rounded up to the rupee; null when nothing is left or months < 1. */
    fun perMonth(remaining: Paise, months: Int): Paise? {
        if (months < 1 || remaining.value <= 0) return null
        val perMonth = (remaining.value + months - 1) / months
        return Paise((perMonth + RUPEE - 1) / RUPEE * RUPEE)
    }

    /** Same, per trading day at about 21 sessions a month. */
    fun perSession(remaining: Paise, months: Int): Paise? = perMonth(remaining, months)?.let {
        val p = (it.value + SESSIONS_PER_MONTH - 1) / SESSIONS_PER_MONTH
        Paise((p + RUPEE - 1) / RUPEE * RUPEE)
    }

    private const val RUPEE = 100L
    const val SESSIONS_PER_MONTH = 21
}
