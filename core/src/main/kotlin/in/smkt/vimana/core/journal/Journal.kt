package `in`.smkt.vimana.core.journal

import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.RealisedRow
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.util.Locale

/**
 * Tags the owner puts on a closed trade. [mistake] tags are counted in "what cost you most";
 * [FOLLOWED_PLAN] is the one good tag, kept so a clean trade can be marked as such.
 * The stored value is [name]; never rename an entry, only add new ones.
 */
enum class TradeTag(val label: String, val mistake: Boolean = true) {
    FOLLOWED_PLAN("Followed plan", mistake = false),
    NO_STOP("No stop-loss"),
    LATE_EXIT("Late exit"),
    EARLY_EXIT("Exited too early"),
    FOMO("FOMO entry"),
    OVERSIZED("Oversized"),
    AVERAGED_LOSER("Averaged a loser"),
    REVENGE("Revenge trade"),
    ;

    companion object {
        fun of(name: String): TradeTag? = entries.firstOrNull { it.name == name }
    }
}

/** One trading day's booked result. */
data class DayResult(val date: LocalDate, val net: Paise, val trades: Int)

/** A month of booked results: the days that had closing trades, plus totals. */
data class MonthJournal(
    val month: YearMonth,
    val days: Map<LocalDate, DayResult>,
    val net: Paise,
    val charges: Paise,
    val winDays: Int,
    val lossDays: Int,
)

/** An Indian financial year, 1 April to 31 March. [start] is the calendar year it begins in. */
@JvmInline
value class FinancialYear(val start: Int) : Comparable<FinancialYear> {
    val label: String get() = "$start-${"%02d".format(Locale.ROOT, (start + 1) % CENTURY)}"
    override fun compareTo(other: FinancialYear) = start.compareTo(other.start)

    companion object {
        private const val CENTURY = 100
        fun of(d: LocalDate) = FinancialYear(if (d.month >= Month.APRIL) d.year else d.year - 1)
    }
}

/** One financial year of closed trades. Futures, options and shares are before charges; [net] is after them. */
data class YearResult(val year: FinancialYear, val futures: Paise, val options: Paise, val shares: Paise, val charges: Paise, val trades: Int) {
    val net: Paise get() = futures + options + shares - charges
}

/** What a tag cost: net of the closed trades carrying it (negative = cost), and how many. */
data class TagCost(val tag: TradeTag, val net: Paise, val trades: Int)

/**
 * Journal figures from the realised ledger only (closing trades, net of charges). Manual P&L
 * adjustments, such as a carried-forward loss, are not trades and are left out on purpose.
 */
object Journal {
    fun month(rows: List<RealisedRow>, month: YearMonth): MonthJournal {
        val inMonth = rows.filter { YearMonth.from(it.date) == month }
        val days = inMonth.groupBy { it.date }.mapValues { (d, rs) -> DayResult(d, Paise(rs.sumOf { it.net.value }), rs.size) }
        return MonthJournal(
            month = month,
            days = days,
            net = Paise(inMonth.sumOf { it.net.value }),
            charges = Paise(inMonth.sumOf { it.charges.value }),
            winDays = days.values.count { it.net.value > 0 },
            lossDays = days.values.count { it.net.value < 0 },
        )
    }

    /**
     * Mistake tags by what they cost, worst first. A trade with two mistake tags counts in both, so
     * the rows can add up to more than the total loss; that is stated on screen. Untagged and
     * "Followed plan" trades are not listed. Tags pointing at trades no longer in the ledger
     * (voided or removed) are ignored.
     */
    fun costByTag(rows: List<RealisedRow>, tags: Map<Long, Set<TradeTag>>): List<TagCost> {
        val byId = rows.filter { it.closeTxnId != 0L }.associateBy { it.closeTxnId }
        val acc = mutableMapOf<TradeTag, Pair<Long, Int>>()
        tags.forEach { (id, ts) ->
            val row = byId[id] ?: return@forEach
            ts.filter { it.mistake }.forEach { t ->
                val (sum, n) = acc[t] ?: (0L to 0)
                acc[t] = (sum + row.net.value) to (n + 1)
            }
        }
        return acc.map { (t, v) -> TagCost(t, Paise(v.first), v.second) }
            .sortedWith(compareBy<TagCost> { it.net.value }.thenBy { it.tag.ordinal })
    }

    /** Months that have at least one closing trade, newest first. */
    fun months(rows: List<RealisedRow>): List<YearMonth> = rows.map { YearMonth.from(it.date) }.distinct().sortedDescending()

    /** Closed trades by the financial year they were closed in, newest first. */
    fun years(rows: List<RealisedRow>): List<YearResult> = rows.groupBy { FinancialYear.of(it.date) }.map { (y, rs) ->
        fun gross(match: (InstrumentType) -> Boolean) = Paise(rs.filter { match(it.type) }.sumOf { it.gross.value })
        YearResult(y, gross { it == InstrumentType.FUTURE }, gross { it.isOption }, gross { it == InstrumentType.EQUITY },
            Paise(rs.sumOf { it.charges.value }), rs.size)
    }.sortedByDescending { it.year }
}
