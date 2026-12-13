package `in`.smkt.vimana.core.signals

import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/** Candle length the lab replays on. Only stored, real candles are used; none are made up. */
enum class LabInterval(val label: String, val storedAs: String, val barMinutes: Int) {
    M1("1 min", "1m", 1),
    M30("30 min", "30m", THIRTY),
    D1("Daily", "1d", SignalScorer.DAILY_BAR),
}

private const val THIRTY = 30

/** A custom lab window, both ends inclusive. */
data class LabWindow(val from: LocalDate, val to: LocalDate)

sealed interface LabRangeCheck {
    data class Ok(val window: LabWindow) : LabRangeCheck
    data class Invalid(val message: String) : LabRangeCheck
}

/** Checks the lab's Custom dates (YYYY-MM-DD). The message is shown inline under the fields. */
object LabRange {
    const val MAX_DAYS = 400L

    fun check(fromText: String, toText: String, today: LocalDate): LabRangeCheck {
        val from = date(fromText)
        val to = date(toText)
        val problem = when {
            fromText.isBlank() || toText.isBlank() -> "Enter both dates as YYYY-MM-DD."
            from == null -> "Start date is not a valid date (use YYYY-MM-DD)."
            to == null -> "End date is not a valid date (use YYYY-MM-DD)."
            from.isAfter(to) -> "Start date is after the end date."
            to.isAfter(today) -> "End date is in the future."
            ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS -> "The range is longer than $MAX_DAYS days."
            else -> null
        }
        return if (problem != null || from == null || to == null) LabRangeCheck.Invalid(problem ?: "Invalid dates.")
        else LabRangeCheck.Ok(LabWindow(from, to))
    }

    private fun date(s: String): LocalDate? = try {
        LocalDate.parse(s.trim())
    } catch (_: DateTimeParseException) {
        null
    }
}
