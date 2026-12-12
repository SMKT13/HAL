package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.strategy.Direction
import java.time.Instant

/** What the owner actually did on a signal ("Took it"). Prices are in the signal's traded contract. */
data class YourTrade(
    val signalId: Long,
    val entryTime: Instant,
    val entry: Paise,
    /** Units (lots × lot size). */
    val quantity: Int,
    val exitTime: Instant?,
    val exit: Paise?,
    val charges: Paise,
) {
    init {
        require(entry.value > 0 && quantity > 0) { "Entry price and quantity must be positive" }
        require((exit == null) == (exitTime == null)) { "Exit needs both a price and a time" }
        require(exit == null || exit.value > 0) { "Exit price must be positive" }
        require(exitTime == null || !exitTime.isBefore(entryTime)) { "Exit cannot be before entry" }
        require(charges.value >= 0)
    }
}

object YourTrades {
    /**
     * Your result as an [Outcome]: Live until you record an exit, then Closed. R uses the signal's
     * stop for futures and the premium paid for bought options, as the model's scorecard does.
     */
    fun outcome(signal: Signal, t: YourTrade): Outcome {
        val exit = t.exit ?: return Outcome.Live(t.entryTime, t.entry)
        val sign = if (!signal.isOption && signal.side == Direction.SHORT) -1 else 1
        val gross = Paise((exit.value - t.entry.value) * sign * t.quantity)
        val net = gross - t.charges
        val riskPerUnit = if (signal.isOption) t.entry.value else kotlin.math.abs(t.entry.value - signal.stop.value)
        val risk = riskPerUnit * t.quantity
        return Outcome.Closed(t.entryTime, t.entry, t.exitTime!!, exit, ExitReason.MANUAL, gross, net,
            if (risk > 0) net.value.toDouble() / risk else 0.0, 1.0)
    }

    /** Your net minus the model's net over signals that both closed: negative means execution cost you. */
    fun gap(model: List<ScoredSignal>, yours: List<ScoredSignal>): Paise? {
        val m = model.associate { it.signal.id to (it.outcome as? Outcome.Closed)?.net }
        val pairs = yours.mapNotNull { y -> (y.outcome as? Outcome.Closed)?.net?.let { yn -> m[y.signal.id]?.let { yn to it } } }
        if (pairs.isEmpty()) return null
        return Paise(pairs.sumOf { it.first.value - it.second.value })
    }
}
