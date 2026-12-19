package `in`.smkt.vimana.core.planning

import `in`.smkt.vimana.core.analysis.MoveRanges
import `in`.smkt.vimana.core.analysis.WindowMoves
import `in`.smkt.vimana.core.money.Paise

/** How often HAL has moved at least as far as a pace needs. Thresholds are on the share of past windows. */
enum class PaceFit(val label: String) {
    /** Half or more of past windows moved this far. */
    COMMON("Often"),
    /** 20–50% of windows. */
    STRETCH("Sometimes"),
    /** 5–20% of windows. */
    RARE("Rarely"),
    /** Under 5% of windows. */
    EXTREME("Almost never"),
    ;

    companion object {
        private const val COMMON_SHARE = 0.5
        private const val STRETCH_SHARE = 0.2
        private const val RARE_SHARE = 0.05

        fun of(share: Double): PaceFit = when {
            share >= COMMON_SHARE -> COMMON
            share >= STRETCH_SHARE -> STRETCH
            share >= RARE_SHARE -> RARE
            else -> EXTREME
        }
    }
}

/** One horizon of the check: what the pace needs from HAL's price, and how often HAL has moved that far. */
data class PaceNeed(
    val sessions: Int,
    /** Rupees needed over the horizon. */
    val needed: Paise,
    /** Points of HAL's price per share, needed / quantity. */
    val points: Double,
    /** [points] as a percent of the last close. */
    val pct: Double,
    /** Share (0–1) of past windows of [sessions] whose move, either way, was at least [pct]. */
    val shareOfWindows: Double,
    /** Median move over such windows, percent. */
    val medianPct: Double?,
    val windows: Int,
    val fit: PaceFit,
)

/**
 * Turns the recovery pace (rupees a day and a month) into the HAL price move it needs, for a chosen quantity
 * (lots × lot size), and compares it with HAL's own history. It assumes every rupee comes from catching that
 * move in your favour with that quantity, before charges, so it is a best case: arithmetic on past prices, not a forecast.
 */
data class PaceReality(val quantity: Int, val lastClose: Double, val day: PaceNeed, val month: PaceNeed) {
    companion object {
        /** Null when there is no pace (no target or nothing left), no quantity, or too little history. */
        fun of(neededPerSession: Paise?, neededPerMonth: Paise?, quantity: Int?, moves: MoveRanges?): PaceReality? {
            val m = moves?.takeIf { it.lastClose > 0 }
            val qty = quantity?.takeIf { it > 0 }
            val sized = if (m != null && qty != null) m to qty else null
            val month = neededPerMonth?.takeIf { it.value > 0 }
            if (sized == null || month == null || neededPerSession == null) return null
            val (mv, q) = sized
            val d = need(neededPerSession, q, mv.lastClose, mv.day)
            val mo = need(month, q, mv.lastClose, mv.month)
            return if (d == null || mo == null) null else PaceReality(q, mv.lastClose, d, mo)
        }

        private fun need(needed: Paise, qty: Int, close: Double, w: WindowMoves): PaceNeed? {
            val points = needed.rupees / qty
            val pct = points / close * PCT
            val share = w.shareAtLeast(pct) ?: return null
            return PaceNeed(w.sessions, needed, points, pct, share, w.medianPct, w.samples, PaceFit.of(share))
        }

        private const val PCT = 100.0
    }
}
