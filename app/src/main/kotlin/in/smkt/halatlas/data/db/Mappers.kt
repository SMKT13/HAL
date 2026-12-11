package `in`.smkt.halatlas.data.db

import `in`.smkt.halatlas.core.accounting.RealisedAdjustment
import `in`.smkt.halatlas.core.accounting.Side
import `in`.smkt.halatlas.core.accounting.Transaction
import `in`.smkt.halatlas.core.accounting.TxnKind
import `in`.smkt.halatlas.core.market.Instrument
import `in`.smkt.halatlas.core.market.InstrumentType
import `in`.smkt.halatlas.core.money.Paise
import java.time.LocalDate

fun TransactionEntity.instrument() = Instrument(
    underlying = underlying,
    type = InstrumentType.valueOf(instrumentType),
    expiry = expiryEpochDay?.let(LocalDate::ofEpochDay),
    strike = strikePaise?.let(::Paise),
    lotSize = lotSize,
)

fun TransactionEntity.toCore() = Transaction(
    id = id,
    instrument = instrument(),
    side = Side.valueOf(side),
    quantity = quantity,
    price = Paise(pricePaise),
    date = LocalDate.ofEpochDay(tradeEpochDay),
    charges = Paise(chargesPaise),
    kind = TxnKind.valueOf(kind),
    notes = notes,
    tradePlanId = tradePlanId,
)

fun Transaction.toEntity(source: String, externalRef: String?, now: Long) = TransactionEntity(
    id = 0,
    instrumentKey = instrument.key,
    underlying = instrument.underlying,
    instrumentType = instrument.type.name,
    expiryEpochDay = instrument.expiry?.toEpochDay(),
    strikePaise = instrument.strike?.value,
    lotSize = instrument.lotSize,
    side = side.name,
    quantity = quantity,
    pricePaise = price.value,
    tradeEpochDay = date.toEpochDay(),
    chargesPaise = charges.value,
    kind = kind.name,
    notes = notes,
    tradePlanId = tradePlanId,
    source = source,
    externalRef = externalRef,
    createdAtMillis = now,
)

fun RealisedAdjustmentEntity.toCore() = RealisedAdjustment(id, LocalDate.ofEpochDay(epochDay), Paise(amountPaise), note)
