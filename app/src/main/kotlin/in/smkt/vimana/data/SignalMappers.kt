package `in`.smkt.vimana.data

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.signals.Briefing
import `in`.smkt.vimana.core.signals.Excursion
import `in`.smkt.vimana.core.signals.ExitReason
import `in`.smkt.vimana.core.signals.Outcome
import `in`.smkt.vimana.core.signals.RuleVersion
import `in`.smkt.vimana.core.signals.Signal
import `in`.smkt.vimana.core.signals.SignalSource
import `in`.smkt.vimana.core.signals.TradeCosts
import `in`.smkt.vimana.core.signals.Validity
import `in`.smkt.vimana.core.signals.YourTrade
import `in`.smkt.vimana.core.strategy.Direction
import `in`.smkt.vimana.data.db.SignalEntity
import `in`.smkt.vimana.data.db.SignalTakeEntity
import `in`.smkt.vimana.data.db.toCore
import java.time.Instant
import java.time.LocalDate

internal fun SignalEntity.instrumentKey(): String = instrument().key

internal fun SignalEntity.instrument() = Instrument(underlying, InstrumentType.valueOf(instrumentType), expiryEpochDay?.let(LocalDate::ofEpochDay),
    strikePaise?.let(::Paise), lotSize)

internal fun SignalEntity.toSignal() = Signal(
    id, instrument(), Direction.valueOf(side), Paise(entryLowPaise), Paise(entryHighPaise), Paise(stopPaise), Paise(target1Paise), Paise(target2Paise),
    Validity.valueOf(validity), SignalSource.valueOf(source), Instant.ofEpochMilli(issuedAtMillis),
    RuleVersion.byId(ruleVersion), regime, reason,
    levelsOn = levelSide?.let { Instrument(underlying, InstrumentType.FUTURE, expiryEpochDay?.let(LocalDate::ofEpochDay), lotSize = lotSize) },
    levelSide = levelSide?.let(Direction::valueOf) ?: Direction.valueOf(side),
)

private fun SignalEntity.excursion() = if (mfePaise != null && maePaise != null) Excursion(Paise(mfePaise), Paise(maePaise)) else null

/** Rows locked before v7 have only the total; it is shown as fees. */
private fun SignalEntity.storedCosts() = when {
    feesPaise != null -> TradeCosts(Paise(feesPaise), Paise(slippagePaise ?: 0))
    else -> TradeCosts(Paise(costPaise ?: ((grossPaise ?: 0) - (netPaise ?: 0))), Paise.ZERO)
}

internal fun SignalEntity.toOutcome(): Outcome = when (status) {
    "LIVE" -> Outcome.Live(Instant.ofEpochMilli(entryTimeMillis!!), entryPaise?.let(::Paise), t1HitAtMillis?.let(Instant::ofEpochMilli), excursion())
    "CLOSED" -> Outcome.Closed(Instant.ofEpochMilli(entryTimeMillis!!), Paise(entryPaise!!), Instant.ofEpochMilli(exitTimeMillis!!), Paise(exitPaise!!),
        ExitReason.valueOf(exitReason!!), Paise(grossPaise!!), Paise(netPaise!!), r ?: 0.0, completeness ?: 0.0,
        t1HitAtMillis?.let(Instant::ofEpochMilli), excursion(), storedCosts())
    "AMBIGUOUS" -> Outcome.Ambiguous(Instant.ofEpochMilli(entryTimeMillis!!), Paise(entryPaise!!), Instant.ofEpochMilli(exitTimeMillis!!), completeness ?: 0.0)
    "EXPIRED" -> Outcome.Expired
    "INVALIDATED" -> Outcome.Invalidated(Instant.ofEpochMilli(issuedAtMillis))
    "UNSCORED" -> Outcome.Unscored(completeness ?: 0.0)
    "NOT_TAKEN" -> Outcome.NotTaken(note ?: "")
    else -> Outcome.Waiting
}

internal fun Signal.toEntity(day: LocalDate, late: Boolean) = SignalEntity(
    ruleVersion = rules.id, source = source.name, validity = validity.name, underlying = instrument.underlying,
    instrumentType = instrument.type.name, expiryEpochDay = instrument.expiry?.toEpochDay(), strikePaise = instrument.strike?.value,
    lotSize = instrument.lotSize, side = side.name, entryLowPaise = entryLow.value, entryHighPaise = entryHigh.value, stopPaise = stop.value,
    target1Paise = target1.value, target2Paise = target2.value, issuedAtMillis = issuedAt.toEpochMilli(), tradeEpochDay = day.toEpochDay(),
    levelSide = if (isOption) levelSide.name else null,
    regime = regime, reason = if (late) "Issued after 08:55 (app was not refreshed in the pre-market window). $reason" else reason,
)

internal fun SignalTakeEntity.toCore() = YourTrade(
    signalId, Instant.ofEpochMilli(entryTimeMillis), Paise(entryPaise), quantity,
    exitTimeMillis?.let(Instant::ofEpochMilli), exitPaise?.let(::Paise), Paise(chargesPaise),
)


/** Briefing inputs from stored data only. Sample trades are not counted as open positions. */
