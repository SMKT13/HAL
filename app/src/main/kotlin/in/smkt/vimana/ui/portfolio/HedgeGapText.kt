package `in`.smkt.vimana.ui.portfolio

import `in`.smkt.vimana.core.risk.HedgeGap
import java.time.format.DateTimeFormatter
import java.util.Locale

private val GAP_DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** Under the coverage figure, so "100%" is never read as lasting for the whole trade. */
internal fun gapShort(g: HedgeGap): String = "Only until ${g.hedgeEnds.format(GAP_DAY)}"

internal fun gapSentence(g: HedgeGap): String = "Hedge gap: after ${g.hedgeEnds.format(GAP_DAY)}, ${g.unprotectedQty} qty has no protection" +
    (g.until?.let { " until ${it.format(GAP_DAY)}" } ?: "") + ". The maximum loss shown holds only up to ${g.hedgeEnds.format(GAP_DAY)}."
