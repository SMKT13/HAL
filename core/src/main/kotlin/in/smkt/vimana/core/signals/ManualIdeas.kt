package `in`.smkt.vimana.core.signals

import `in`.smkt.vimana.core.market.Instrument
import `in`.smkt.vimana.core.market.InstrumentType
import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.core.portfolio.CsvImport
import `in`.smkt.vimana.core.strategy.Direction
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException

/**
 * An idea you enter yourself. For CE and PE the levels are on the future of the same expiry (CE = long
 * view, PE = short view) and you buy the option, as with the rule ideas. Futures are long only under v3.x.
 */
data class ManualIdea(
    val date: LocalDate,
    val type: InstrumentType,
    val expiry: LocalDate,
    val strike: Paise?,
    val entryLow: Paise,
    val entryHigh: Paise,
    val stop: Paise,
    val target1: Paise,
    val target2: Paise,
    val validity: Validity = Validity.INTRADAY,
    val note: String = "",
)

data class ManualImport(val signals: List<Signal>, val errors: List<String>)

object ManualIdeas {
    val HEADER = listOf("date", "instrument", "expiry", "strike", "entry_low", "entry_high", "stop", "target1", "target2", "validity", "note")
    private val BEFORE_OPEN: LocalTime = LocalTime.of(8, 45)

    /** The idea as a tracked signal, or the reason it cannot be one. A past date is issued at 08:45 that day. */
    fun build(i: ManualIdea, underlying: String, lotSize: Int, today: LocalDate, now: Instant, rules: RuleVersion): Result<Signal> = runCatching {
        require(!i.date.isAfter(today)) { "Date ${i.date} is in the future" }
        require(!i.expiry.isBefore(i.date)) { "Expiry ${i.expiry} is before the date" }
        val future = Instrument(underlying, InstrumentType.FUTURE, i.expiry, lotSize = lotSize)
        val issuedAt = if (i.date == today) now else i.date.atTime(BEFORE_OPEN).atZone(SignalScorer.IST).toInstant()
        val why = "Manual: ${i.note.ifBlank { "entered by you" }}"
        when (i.type) {
            InstrumentType.FUTURE -> Signal(0, future, Direction.LONG, i.entryLow, i.entryHigh, i.stop, i.target1, i.target2, i.validity,
                SignalSource.MANUAL, issuedAt, rules, reason = why)
            InstrumentType.CALL, InstrumentType.PUT -> {
                val strike = requireNotNull(i.strike) { "An option needs a strike" }
                val view = if (i.type == InstrumentType.CALL) Direction.LONG else Direction.SHORT
                Signal(0, Instrument(underlying, i.type, i.expiry, strike, lotSize), Direction.LONG, i.entryLow, i.entryHigh, i.stop,
                    i.target1, i.target2, i.validity, SignalSource.MANUAL, issuedAt, rules, reason = why, levelsOn = future, levelSide = view)
            }
            InstrumentType.EQUITY -> throw IllegalArgumentException("Only HAL futures, CE and PE can be tracked")
        }
    }

    /** Reads a CSV with [HEADER] columns. Each bad row is reported by line and skipped; good rows are kept. */
    fun parseCsv(text: String, underlying: String, lotSize: Int, today: LocalDate, now: Instant, rules: RuleVersion): ManualImport {
        val lines = text.removePrefix("﻿").lines().filter { it.isNotBlank() }
        val header = lines.firstOrNull()?.let { CsvImport.split(it).map { h -> h.trim().lowercase() } }.orEmpty()
        val missing = HEADER.take(REQUIRED).filter { it !in header }
        if (missing.isNotEmpty()) return ManualImport(emptyList(), listOf("Missing columns: ${missing.joinToString()}"))
        val ok = mutableListOf<Signal>()
        val errors = mutableListOf<String>()
        lines.drop(1).forEachIndexed { n, line ->
            val cells = CsvImport.split(line)
            fun col(name: String) = header.indexOf(name).let { if (it < 0 || it >= cells.size) "" else cells[it].trim() }
            row(::col).mapCatching { build(it, underlying, lotSize, today, now, rules).getOrThrow() }
                .onSuccess(ok::add).onFailure { errors += "Line ${n + 2}: ${it.message}" }
        }
        return ManualImport(ok, errors)
    }

    private fun row(col: (String) -> String): Result<ManualIdea> = runCatching {
        fun price(name: String) = try { Paise.of(col(name)) } catch (e: IllegalArgumentException) { throw IllegalArgumentException("$name is not a price", e) }
        val type = when (col("instrument").uppercase()) {
            "FUT", "FUTURE" -> InstrumentType.FUTURE
            "CE", "CALL" -> InstrumentType.CALL
            "PE", "PUT" -> InstrumentType.PUT
            else -> throw IllegalArgumentException("instrument must be FUT, CE or PE")
        }
        ManualIdea(
            date = day(col("date"), "date"), type = type, expiry = day(col("expiry"), "expiry"),
            strike = col("strike").takeIf { it.isNotEmpty() }?.let { price("strike") },
            entryLow = price("entry_low"), entryHigh = price("entry_high"), stop = price("stop"),
            target1 = price("target1"), target2 = price("target2"),
            validity = if (col("validity").uppercase().startsWith("NEXT")) Validity.NEXT_SESSION else Validity.INTRADAY,
            note = col("note"),
        )
    }

    private fun day(s: String, name: String): LocalDate = try {
        LocalDate.parse(s)
    } catch (e: DateTimeParseException) {
        throw IllegalArgumentException("$name must be YYYY-MM-DD", e)
    }

    /** date … target2 must be present; validity and note are optional. */
    private const val REQUIRED = 9
}
