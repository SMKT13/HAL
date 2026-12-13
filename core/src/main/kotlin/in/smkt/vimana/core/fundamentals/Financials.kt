package `in`.smkt.vimana.core.fundamentals

import java.time.YearMonth

/** A stored fundamentals value: metric name, period (YYYY-MM or "Latest") and value. */
data class FundamentalValue(val metric: String, val period: String, val value: Double)

enum class FinPeriod(val label: String, val suffix: String) { QUARTERLY("Quarterly", "quarterly"), ANNUAL("Annual", "annual") }

enum class FinMetric(val label: String, val unit: String) {
    REVENUE("Revenue", "₹ cr"),
    OPERATING("Operating profit", "₹ cr"),
    MARGIN("Operating margin", "%"),
    PAT("Net profit (PAT)", "₹ cr"),
    EPS("EPS (basic)", "₹"),
}

data class FinBar(val period: YearMonth, val value: Double)

/**
 * Revenue, operating profit, net profit and EPS as Upstox reports them, oldest first. Operating margin is
 * worked out here: operating profit ÷ revenue × 100 for the same period. Upstox gives no EBITDA figure,
 * so none is shown; EPS is annual only.
 */
object Financials {
    fun metricName(m: FinMetric, p: FinPeriod): String = when (m) {
        FinMetric.EPS -> "EPS basic (₹, annual)"
        else -> "${m.label.substringBefore(" (")} (₹ cr, ${p.suffix})"
    }

    fun series(rows: List<FundamentalValue>, m: FinMetric, p: FinPeriod): List<FinBar> = when {
        m == FinMetric.EPS && p == FinPeriod.QUARTERLY -> emptyList()
        m == FinMetric.MARGIN -> {
            val rev = raw(rows, metricName(FinMetric.REVENUE, p)).associate { it.period to it.value }
            raw(rows, metricName(FinMetric.OPERATING, p)).mapNotNull { op ->
                rev[op.period]?.takeIf { it > 0 }?.let { FinBar(op.period, op.value / it * PCT) }
            }
        }
        else -> raw(rows, metricName(m, p))
    }

    /** Newest quarter of quarterly results, for the stale-quarter warning. */
    fun latestQuarter(rows: List<FundamentalValue>): YearMonth? =
        raw(rows, metricName(FinMetric.REVENUE, FinPeriod.QUARTERLY)).maxOfOrNull { it.period }

    private fun raw(rows: List<FundamentalValue>, metric: String): List<FinBar> =
        rows.filter { it.metric == metric }.mapNotNull { r -> runCatching { FinBar(YearMonth.parse(r.period), r.value) }.getOrNull() }
            .sortedBy { it.period }

    private const val PCT = 100.0
}

/** Shareholding pattern by quarter, from Upstox share holdings. Values are % of total shares. */
object Shareholding {
    const val PREFIX = "Shareholding: "
    private val LABELS = mapOf(
        "promoters" to "Promoters", "fii" to "Foreign institutions (FII)", "mutual_funds" to "Mutual funds",
        "other_dii" to "Other domestic institutions", "retail_and_other" to "Retail and others",
    )

    fun label(category: String): String = LABELS[category] ?: category.replace('_', ' ').replaceFirstChar { it.uppercase() }

    /** Latest quarter's split, with the change in percentage points from the previous stored quarter. */
    fun latest(rows: List<FundamentalValue>): Pair<YearMonth, List<Triple<String, Double, Double?>>>? {
        val share = rows.filter { it.metric.startsWith(PREFIX) }
            .mapNotNull { r -> runCatching { Triple(r.metric.removePrefix(PREFIX).removeSuffix(" (%)"), YearMonth.parse(r.period), r.value) }.getOrNull() }
        val last = share.maxOfOrNull { it.second } ?: return null
        val prev = share.map { it.second }.filter { it < last }.maxOrNull()
        val items = share.filter { it.second == last }.map { (name, _, v) ->
            Triple(name, v, prev?.let { p -> share.firstOrNull { it.first == name && it.second == p }?.let { v - it.third } })
        }.sortedByDescending { it.second }
        return last to items
    }
}
