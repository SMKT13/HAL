package `in`.smkt.vimana.ui.plan

import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.risk.HedgeAnalysis
import `in`.smkt.vimana.core.strategy.ClosingLevels
import `in`.smkt.vimana.core.strategy.ClosingStatus
import `in`.smkt.vimana.data.PortfolioState
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class ExitTone { PLAIN, NEAR, OUT }

/** The exit row in words; [unset] while no closing price is chosen. */
internal data class ExitText(val detail: String, val value: String?, val tone: ExitTone, val unset: Boolean = false)

/** The exit row in words. [s] is null without a long position. */
internal fun exitText(l: ClosingLevels?, s: ClosingStatus?, phoneAlerts: Boolean): ExitText {
    val set = l?.exitBelow
    return when {
        set == null -> ExitText("Choose the closing price to get out at, and Vimana tells you when a day ends below it.", "Set", ExitTone.PLAIN, unset = true)
        s == null -> ExitText("Close below ${level(set)}. It counts while you hold HAL futures or shares.", null, ExitTone.PLAIN)
        s.exitOn != null && s.exitClose != null -> ExitText(
            "HAL closed at ${level(s.exitClose!!)} on ${day(s.exitOn!!)}, below your ${level(s.exitLevel)}. Your rule says close the position.",
            "Exit", ExitTone.OUT)
        else -> insideText(l, s, phoneAlerts)
    }
}

private fun insideText(l: ClosingLevels, s: ClosingStatus, phoneAlerts: Boolean): ExitText {
    val away = s.away
    val detail = listOfNotNull(
        "Close below ${level(s.exitLevel)}." + (s.close?.let { " HAL closed at ${level(it)} on ${day(s.asOf!!)}." } ?: " No closing price stored yet."),
        s.stepUpAbove?.let { up -> "Moves to ${level(l.exitAfterStepUp!!)} after a close above ${level(up)}." },
        s.stepUpOn?.let { "Moved up after the close on ${day(it)}." },
        if (s.setBeforePosition) "Set before you opened this position: check it and save again." else null,
        if (phoneAlerts) null else "Phone alerts are off in Settings.",
    ).joinToString(" ")
    val near = away != null && away.value < s.exitLevel.value * NEAR_SHARE
    return ExitText(detail, away?.let { "${level(it)} away" }, if (near) ExitTone.NEAR else ExitTone.PLAIN)
}

internal data class CoverText(val detail: String, val value: String, val full: Boolean)

/** How many of the futures lots have a put, and until when; null without a long futures position. */
internal fun lotsCovered(p: PortfolioState): CoverText? {
    val lot = p.legs.map { it.position.instrument }
        .firstOrNull { it.underlying == MarketKeys.UNDERLYING && it.type == InstrumentType.FUTURE && it.expiry?.isBefore(p.today) == false }?.lotSize
    return p.hedge?.let { lotsCovered(it, lot) }
}

internal fun lotsCovered(h: HedgeAnalysis, lot: Int?): CoverText? {
    if (h.exposureQty <= 0 || lot == null || lot <= 0) return null
    fun lots(q: Int) = if (q % lot == 0) "${q / lot}" else "%.1f".format(Locale.ROOT, q.toDouble() / lot)
    val value = "${lots(h.hedgedQty)} of ${lots(h.exposureQty)} " + if (h.exposureQty == lot) "lot" else "lots"
    val gap = h.gap
    return CoverText(when {
        h.hedgedQty == 0 -> "No puts under your futures."
        gap != null -> "Puts until ${day(gap.hedgeEnds)}."
        else -> "Puts last as long as your futures."
    }, value, h.unhedgedQty == 0)
}

/** A HAL level: "1,000", with paise only when it has any. */
internal fun level(p: Paise): String = if (p.value % PAISE == 0L) IndianFormat.group(p.value / PAISE) else IndianFormat.price(p)

private fun day(d: LocalDate): String = d.format(DAY)
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private const val PAISE = 100L
private const val NEAR_SHARE = 0.03
