package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.util.Locale

/** Which kind of idea a dashboard shows. */
enum class KindFilter(val label: String) { ALL("All"), FUTURES("Futures"), OPTIONS("Options") }

/** Look-back windows for the dashboard and the backtest lab. [days] null means everything stored. */
enum class Period(val label: String, val days: Long?) {
    D30("30D", DAYS_30), D90("90D", DAYS_90), D180("180D", DAYS_180), Y1("1Y", DAYS_YEAR), ALL("All", null);

    /** First calendar day inside the window ending [today], or null for all. */
    fun from(today: LocalDate): LocalDate? = days?.let { today.minusDays(it - 1) }
}

private const val DAYS_30 = 30L
private const val DAYS_90 = 90L
private const val DAYS_180 = 180L
private const val DAYS_YEAR = 365L

/** Dashboard filters. A null [source] or [rules] means all. */
data class DashboardFilter(
    val source: SignalSource? = null,
    val kind: KindFilter = KindFilter.ALL,
    val period: Period = Period.ALL,
    val rules: String? = null,
)

/** One computed number with the formula and inputs behind it, shown on tap. */
data class Metric(val label: String, val value: String?, val formula: String, val sign: Paise? = null)

object Dashboard {
    private const val PCT = 100.0

    fun filter(items: List<ScoredSignal>, f: DashboardFilter, today: LocalDate): List<ScoredSignal> {
        val from = f.period.from(today)
        return items.filter { s ->
            val sig = s.signal
            val isOption = sig.instrument.type == InstrumentType.CALL || sig.instrument.type == InstrumentType.PUT
            val kindOk = when (f.kind) { KindFilter.ALL -> true; KindFilter.FUTURES -> !isOption; KindFilter.OPTIONS -> isOption }
            val day = sig.issuedAt.atZone(SignalScorer.IST).toLocalDate()
            kindOk && (f.source == null || sig.source == f.source) && (f.rules == null || sig.rules.id == f.rules) &&
                (from == null || !day.isBefore(from))
        }
    }

    /** Scorecards per briefing mode, in mode order; a mode with no ideas still gets a row. */
    fun byMode(items: List<ScoredSignal>): Map<SignalSource, Scorecard> =
        SignalSource.entries.associateWith { m -> Scorecard.of(items.filter { it.signal.source == m }) }

    /** Rule versions present, oldest first. */
    fun rules(items: List<ScoredSignal>): List<String> = items.map { it.signal.rules.id }.distinct().sorted()

    fun metrics(sc: Scorecard): List<Metric> = listOf(
        Metric("Net P&L", money(sc.net), "Sum of net results of ${sc.trades} closed ideas = gross ${money(sc.gross)} − charges " +
            "${money(sc.fees)} − slippage ${money(sc.slippage)}", sc.net),
        Metric("Win : loss", "${sc.wins} : ${sc.losses}", "Closed ideas with net > ₹0 : closed ideas with net < ₹0. Ties count in neither."),
        Metric("Win rate", sc.winRate?.let { pct(it) + range(sc) },
            "Wins ÷ closed = ${sc.wins} ÷ ${sc.trades}. Range is the Wilson 95% interval; it is wide until there are many trades."),
        Metric("Expectancy", if (sc.trades > 0) money(Paise(sc.net.value / sc.trades)) else null,
            "Average net per closed idea = net ÷ closed = ${money(sc.net)} ÷ ${sc.trades}. " +
                "The same as (win rate × average win) − (loss rate × average loss)."),
        Metric("Average R", sc.averageR?.let { fmt(it) },
            "Mean over closed ideas of net result ÷ risk at the actual entry (1R = |entry − stop| × quantity)."),
        Metric("Profit factor", sc.profitFactor?.let { fmt(it) },
            "Sum of winning nets ÷ sum of losing nets. Shown as — until there is at least one loss."),
        Metric("Max drawdown", money(Paise(-sc.maxDrawdown.value)),
            "Largest fall from a running peak of cumulative net P&L, in exit order."),
        Metric("Trigger rate", sc.triggerRate?.let { pct(it) },
            "Ideas whose entry was reached ÷ (reached + expired untriggered) = ${sc.triggered} ÷ ${sc.triggered + sc.expiredUntriggered}"),
        Metric("Ambiguous / not taken / no data", "${sc.ambiguous} / ${sc.notTaken} / ${sc.unscored}",
            "Ambiguous: one bar touched both stop and Target 2 (rule v3.1), left out of P&L. Not taken: another idea of the same " +
                "kind was active. No data: price bars missing."),
    )

    private fun money(p: Paise) = IndianFormat.rupees(p, showPaise = false, signed = true)
    private fun pct(x: Double) = String.format(Locale.ROOT, "%.0f%%", x * PCT)
    private fun fmt(x: Double) = String.format(Locale.ROOT, "%.2f", x)
    private fun range(sc: Scorecard): String {
        val lo = sc.winRateLow
        val hi = sc.winRateHigh
        return if (lo == null || hi == null) "" else " (${pct(lo)}–${pct(hi)})"
    }
}
