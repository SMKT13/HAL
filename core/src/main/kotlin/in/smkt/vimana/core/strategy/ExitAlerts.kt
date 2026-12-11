package `in`.smkt.vimana.core.strategy

import `in`.smkt.vimana.core.money.Paise

/**
 * Turns a live price into exit-rule alerts for an open plan, using the same rules as
 * [StrategyEvaluator] (Original v1). It only reports; it never closes anything.
 */
object ExitAlerts {
    enum class Kind(val label: String) {
        STOP_LOSS("Stop-loss hit"),
        T1_REACHED("T1 reached"),
        T1_FALLBACK("Fell back below T1"),
        TARGET_2("T2 reached"),
    }

    data class Alert(val kind: Kind, val price: Paise, val level: Paise, val action: String)

    /**
     * [t1AlreadyReached] is true once T1 has been touched (from candles or an earlier alert),
     * which switches the rules from "SL or T1" to "T2 or fall-back below T1".
     */
    fun check(plan: TradePlan, price: Paise, t1AlreadyReached: Boolean): Alert? {
        if (!plan.isValid()) return null
        val long = plan.direction == Direction.LONG
        // "Beyond" and "below" are in the trade's favourable direction, so shorts mirror longs.
        fun atOrBeyond(level: Paise) = if (long) price >= level else price <= level
        fun below(level: Paise) = if (long) price < level else price > level
        fun atOrBelow(level: Paise) = if (long) price <= level else price >= level
        val sl = plan.stopLoss!!; val t1 = plan.target1!!; val t2 = plan.target2!!
        return when {
            atOrBeyond(t2) -> Alert(Kind.TARGET_2, price, t2, "Exit at T2 per plan.")
            !t1AlreadyReached && atOrBelow(sl) -> Alert(Kind.STOP_LOSS, price, sl, "Exit at stop-loss per plan.")
            !t1AlreadyReached && atOrBeyond(t1) -> Alert(Kind.T1_REACHED, price, t1, "Hold for T2; exit at T1 if price falls back below it.")
            t1AlreadyReached && below(t1) -> Alert(Kind.T1_FALLBACK, price, t1, "Exit at T1 per the fall-back rule.")
            else -> null
        }
    }
}
