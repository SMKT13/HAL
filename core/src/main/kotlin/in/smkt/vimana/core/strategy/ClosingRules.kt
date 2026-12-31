package `in`.smkt.vimana.core.strategy

import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.analysis.DayBar
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.market.MarketKeys
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate

/**
 * The owner's own HAL closing prices to act on, for a long futures or share position. They are entered in the app; Vimana
 * suggests none. Closes count from [setOn], the last session when they were saved.
 */
data class ClosingLevels(
    /** Close the position when HAL ends a day below this; null = no closing-price rule. */
    val exitBelow: Paise?,
    /** After a day that ends above this, the exit moves to [exitAfterStepUp]. */
    val stepUpAbove: Paise?,
    val exitAfterStepUp: Paise?,
    val setOn: LocalDate,
    /** The day the exit moved up, kept when a price is changed later: [setOn] is then after that day. Null when it hasn't, or not before [setOn]. */
    val steppedUpOn: LocalDate? = null,
) {
    /** Why these can't be saved together, or null when they can. */
    fun problem(): String? = when {
        exitBelow == null -> "Enter the price to exit below."
        stepUpAbove == null && exitAfterStepUp == null -> null
        stepUpAbove == null || exitAfterStepUp == null -> "Fill in both step-up prices, or leave both empty."
        stepUpAbove <= exitBelow -> "The step-up price must be above your exit."
        exitAfterStepUp <= exitBelow || exitAfterStepUp >= stepUpAbove -> "The new exit must be between your exit and the step-up price."
        else -> null
    }
}

/** Where HAL's closes stand against [ClosingLevels] for the position held now. */
data class ClosingStatus(
    /** The exit in force after the last close. */
    val exitLevel: Paise,
    /** The last finished day's close; null when no daily prices are stored. */
    val close: Paise?,
    val asOf: LocalDate?,
    /** [close] less [exitLevel]: negative when it is below. */
    val away: Paise?,
    /** The close that would still move the exit up; null when there is none or it has happened. */
    val stepUpAbove: Paise?,
    /** The day the exit moved up. */
    val stepUpOn: LocalDate?,
    /** The first day HAL closed below the exit in force that day. It stays set while the position is open, whatever HAL does next. */
    val exitOn: LocalDate?,
    val exitClose: Paise?,
    /** Since when the position has been held; see [ClosingRules.heldLongSince]. */
    val heldSince: LocalDate,
    /** True when the levels were saved before this position was opened, so they may belong to an earlier one. */
    val setBeforePosition: Boolean,
    private val stepLevel: Paise?,
) {
    /** The step-up price that was passed on [stepUpOn]. */
    val stepUpPassed: Paise? get() = stepLevel?.takeIf { stepUpOn != null }
}

/** One phone alert from a [ClosingStatus]; [key] makes it fire once per day and level. */
data class ClosingAlert(val key: String, val title: String, val body: String)

/** Checks the owner's closing-price rules against finished days only: a low or a live price never triggers one. Analysis only. */
object ClosingRules {
    /** [bars] are finished days, oldest first. Null without an exit level or without a long position ([heldSince] null). */
    fun status(l: ClosingLevels, bars: List<DayBar>, heldSince: LocalDate?): ClosingStatus? {
        val first = l.exitBelow
        if (first == null || heldSince == null) return null
        val step = l.stepUpAbove?.let { above -> l.exitAfterStepUp?.let { above to it } }
        // A new position starts again from the first exit.
        val steppedBefore = l.steppedUpOn?.takeIf { !it.isBefore(heldSince) }
        val (exit, stepOn, out) = walk(first, step, steppedBefore, bars.filter { !it.date.isBefore(maxOf(l.setOn, heldSince)) })
        val last = bars.lastOrNull()
        val close = last?.let { Paise.ofRupees(it.close) }
        return ClosingStatus(
            exitLevel = exit, close = close, asOf = last?.date, away = close?.let { it - exit },
            stepUpAbove = step?.first?.takeIf { stepOn == null }, stepUpOn = stepOn,
            exitOn = out?.date, exitClose = out?.let { Paise.ofRupees(it.close) },
            heldSince = heldSince, setBeforePosition = l.setOn.isBefore(heldSince), stepLevel = l.stepUpAbove,
        )
    }

    private data class Walk(val exit: Paise, val stepOn: LocalDate?, val out: DayBar?)

    /** Goes through the days in order until one closes below the exit in force. [step] is the close to beat and the exit after it. */
    private fun walk(first: Paise, step: Pair<Paise, Paise>?, steppedBefore: LocalDate?, bars: List<DayBar>): Walk {
        if (step == null) return Walk(first, null, bars.firstOrNull { Paise.ofRupees(it.close) < first })
        var stepOn = steppedBefore
        var exit = if (stepOn == null) first else step.second
        var out: DayBar? = null
        for (b in bars) {
            val c = Paise.ofRupees(b.close)
            if (c < exit) { out = b; break }
            // Moves the exit for the days after this one.
            if (stepOn == null && c > step.first) { stepOn = b.date; exit = step.second }
        }
        return Walk(exit, stepOn, out)
    }

    /**
     * What to store when the owner saves [new] over [old], whose standing is [now]. The same prices keep the days already counted,
     * from the present position's entry on. Changed prices count from the last session, but an exit that has moved up stays up,
     * unless the step-up is taken away or raised: that asks for a close HAL may not have had yet.
     */
    fun saved(new: ClosingLevels, old: ClosingLevels?, now: ClosingStatus?): ClosingLevels? = when {
        new.exitBelow == null -> null
        old == null -> new
        old.copy(setOn = new.setOn, steppedUpOn = new.steppedUpOn) == new -> old.copy(setOn = maxOf(old.setOn, now?.heldSince ?: old.setOn))
        else -> {
            val before = old.stepUpAbove
            val after = new.stepUpAbove
            new.copy(steppedUpOn = now?.stepUpOn?.takeIf { before != null && after != null && after <= before })
        }
    }

    /** The exit first, then the step-up. Both may be due when several days arrive at once. */
    fun alerts(s: ClosingStatus, price: (Paise) -> String): List<ClosingAlert> = buildList {
        val exitClose = s.exitClose
        if (s.exitOn != null && exitClose != null) add(ClosingAlert("close:exit:${s.exitOn}:${s.exitLevel.value}",
            "HAL closed below your exit",
            "HAL closed at ${price(exitClose)} on ${s.exitOn}, below your ${price(s.exitLevel)}. Your rule says close the futures; " +
                "they next trade when the market opens. Vimana places no trades."))
        val passed = s.stepUpPassed
        if (s.stepUpOn != null && passed != null) add(ClosingAlert("close:step:${s.stepUpOn}:${passed.value}",
            "HAL closed above ${price(passed)}: your exit moves up",
            "From the day after ${s.stepUpOn}, your exit is a close below ${price(s.exitLevel)}."))
    }

    /**
     * Since when HAL futures and shares together have been a net long at the end of every day; null when they are not now. A roll
     * done within one day does not restart it. A future counts up to its expiry day.
     */
    fun heldLongSince(txns: List<Transaction>, today: LocalDate): LocalDate? {
        val linear = txns.filter { it.instrument.underlying == MarketKeys.UNDERLYING &&
            (it.instrument.type == InstrumentType.FUTURE || it.instrument.type == InstrumentType.EQUITY) }
        val days = (linear.map { it.date } + linear.mapNotNull { it.instrument.expiry?.plusDays(1) }).filter { !it.isAfter(today) }.toSortedSet()
        var since: LocalDate? = null
        for (d in days) {
            val net = linear.filter { !it.date.isAfter(d) && it.instrument.expiry?.isBefore(d) != true }
                .sumOf { if (it.side == Side.BUY) it.quantity else -it.quantity }
            since = if (net > 0) since ?: d else null
        }
        return since
    }
}
