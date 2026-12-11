package `in`.smkt.vimana.data.db

import `in`.smkt.vimana.core.accounting.RealisedAdjustment
import `in`.smkt.vimana.core.accounting.Side
import `in`.smkt.vimana.core.accounting.Transaction
import `in`.smkt.vimana.core.accounting.TxnKind
import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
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
    sequence = orderKey ?: id,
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

fun List<OptionChainRowEntity>.toChain(): `in`.smkt.vimana.core.market.OptionChain? {
    val f = firstOrNull() ?: return null
    return `in`.smkt.vimana.core.market.OptionChain(
        underlying = f.underlying,
        expiry = LocalDate.ofEpochDay(f.expiryEpochDay),
        underlyingPrice = Paise(f.underlyingPaise),
        lotSize = f.lotSize,
        rows = map { r ->
            `in`.smkt.vimana.core.market.OptionChainRow(
                Paise(r.strikePaise),
                r.callLtpPaise?.let(::Paise), r.callOi, r.callOiChange, r.callVolume, r.callIv,
                r.putLtpPaise?.let(::Paise), r.putOi, r.putOiChange, r.putVolume, r.putIv,
            )
        },
        stamp = `in`.smkt.vimana.core.market.DataStamp(f.source, java.time.Instant.ofEpochMilli(f.asOfMillis)),
    )
}

fun CandleEntity.toCore() = `in`.smkt.vimana.core.market.Candle(java.time.Instant.ofEpochMilli(timeMillis), open, high, low, close, volume, openInterest)
