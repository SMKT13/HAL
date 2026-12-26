package `in`.smkt.vimana.ui.analysis

import `in`.smkt.vimana.core.analysis.LevelFit
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.risk.PriceLadder
import `in`.smkt.vimana.core.risk.PriceLadder.Mark
import java.util.Locale

/** One of your own prices drawn across the chart. */
internal data class ChartLevel(val name: String, val price: Double, val kind: Kind) {
    enum class Kind { ENTRY, WARNING, PUT }
}

/** Your entry, the trend rule's warning line and the options you hold, from the same ladder Position shows. */
internal fun chartLevels(l: PriceLadder?): List<ChartLevel> = l?.rungs.orEmpty().flatMap { r ->
    r.marks.mapNotNull { m ->
        when (m) {
            is Mark.Entry -> ChartLevel("Entry", r.price.rupees, ChartLevel.Kind.ENTRY)
            Mark.Warning -> ChartLevel("Warning", r.price.rupees, ChartLevel.Kind.WARNING)
            is Mark.Strike -> ChartLevel(optionName(m.instrument), r.price.rupees, ChartLevel.Kind.PUT)
            Mark.Worst -> ChartLevel("Floor", r.price.rupees, ChartLevel.Kind.PUT).takeIf { l?.floor == PriceLadder.Floor.STOPS_BELOW }
            else -> null
        }
    }
}.distinctBy { it.name to it.price }

private fun optionName(i: Instrument) =
    "${i.strike?.let { "%.0f".format(Locale.ROOT, it.rupees) }} ${if (i.type == InstrumentType.PUT) "put" else "call"}"

/** "Below this chart: Floor 5,000", so a level that does not fit is named rather than missing. Null when all of them fit. */
internal fun levelsOffChart(fit: LevelFit<ChartLevel>): String? {
    fun line(where: String, levels: List<ChartLevel>) =
        if (levels.isEmpty()) null else "$where this chart: " + levels.joinToString(", ") { levelText(it) }
    return listOfNotNull(line("Above", fit.above), line("Below", fit.below)).joinToString(". ").ifEmpty { null }
}

/** "Entry 5,761"; a put's own name already says its price. */
internal fun levelText(l: ChartLevel) =
    if (l.kind == ChartLevel.Kind.PUT && l.name != "Floor") l.name else "${l.name} ${IndianFormat.group(Math.round(l.price))}"
