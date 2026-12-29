package `in`.smkt.vimana.core.widget

import `in`.smkt.vimana.core.money.IndianFormat
import `in`.smkt.vimana.core.money.Paise
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Direction of the day's move, for colour. */
enum class Move { UP, DOWN, FLAT, UNKNOWN }

/** Everything the home screen widget shows, already formatted. */
data class WidgetText(
    val price: String,
    val change: String,
    val move: Move,
    val asOf: String,
    /** Your P&L and loss left; null unless the owner turned it on. */
    val mine: String?,
    /** What TalkBack reads for the whole widget. */
    val description: String,
    /** "Day 5,655 to 5,718"; null without that session's bars. */
    val day: String? = null,
    val chart: WidgetChart? = null,
)

object WidgetTexts {
    private const val PCT = 100.0
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")
    private val DAY_TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)
    private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    /**
     * [asOf] is when the price was stored, in IST, and [now] the current IST time: a price from an earlier day shows
     * its date, and so does your P&L when [pnlDay], the session it is from, is before today. Missing values show a dash,
     * never zero. Your own figures are built only when [showMine] is on.
     */
    @Suppress("LongParameterList")
    fun build(
        last: Paise?, previousClose: Paise?, asOf: ZonedDateTime?, now: ZonedDateTime,
        showMine: Boolean, todayPnl: Paise?, lossLeft: Paise?, pnlDay: LocalDate? = null,
        chart: WidgetChart? = null,
    ): WidgetText {
        val change = if (last != null && previousClose != null && previousClose.value != 0L) last - previousClose else null
        val price = last?.let { IndianFormat.price(it) } ?: DASH
        val changeText = changeText(change, previousClose)
        val time = asOf?.let { if (it.toLocalDate() == now.toLocalDate()) TIME.format(it) else DAY_TIME.format(it) } ?: "Not updated yet"
        val mine = if (showMine) mine(todayPnl, lossLeft, pnlDay?.takeIf { it != now.toLocalDate() }) else null
        val day = dayText(chart)
        val said = buildString {
            append("HAL ").append(if (last == null) "price unavailable" else price)
            if (change != null) append(", ").append(changeText)
            append(", as of ").append(time)
            day?.let { append(". ").append(it) }
            mine?.let { append(". ").append(it.replace("\n", ", ")) }
        }
        return WidgetText(price, changeText, move(change), time, mine, said, day, chart)
    }

    private fun dayText(chart: WidgetChart?) =
        chart?.let { "Day " + IndianFormat.group(Math.round(it.low)) + " to " + IndianFormat.group(Math.round(it.high)) }

    private fun move(change: Paise?) = when {
        change == null -> Move.UNKNOWN
        change.value > 0 -> Move.UP
        change.value < 0 -> Move.DOWN
        else -> Move.FLAT
    }

    private fun changeText(change: Paise?, previousClose: Paise?): String {
        if (change == null || previousClose == null) return DASH
        val sign = if (change.value > 0) "+" else ""
        return sign + IndianFormat.price(change) + " (" + IndianFormat.percent(change.rupees / previousClose.rupees * PCT, 2) + ")"
    }

    private fun mine(todayPnl: Paise?, lossLeft: Paise?, earlier: LocalDate?) = listOf(
        (earlier?.let(DAY::format) ?: "Today") + " " + (todayPnl?.let { IndianFormat.rupees(it, showPaise = false, signed = true) } ?: DASH),
        "Loss left " + (lossLeft?.let { IndianFormat.rupees(it, showPaise = false) } ?: DASH),
    ).joinToString("\n")

    /** Shown when the app's data could not be read. */
    fun unavailable(): WidgetText =
        WidgetText(DASH, "Open Vimana to update", Move.UNKNOWN, "", null, "HAL price unavailable. Open Vimana to update.")

    /** True when the stored price is from before today. */
    fun isStale(asOf: ZonedDateTime?, today: LocalDate) = asOf == null || asOf.toLocalDate().isBefore(today)

    private const val DASH = "—"
}
