package `in`.smkt.halatlas.core.money

import kotlin.math.abs
import kotlin.math.roundToLong

/** Indian digit grouping (12,34,56,789) used everywhere amounts or volumes are shown. */
object IndianFormat {

    fun group(n: Long): String {
        val digits = abs(n).toString()
        val sign = if (n < 0) "-" else ""
        if (digits.length <= 3) return sign + digits
        val last3 = digits.takeLast(3)
        val rest = digits.dropLast(3)
        val sb = StringBuilder()
        rest.reversed().chunked(2).forEachIndexed { i, c -> if (i > 0) sb.append(','); sb.append(c) }
        return sign + sb.reverse().toString() + "," + last3
    }

    /** "-₹1,67,040.00"; set [showPaise] false to get "-₹1,67,040" (rounded half-up). */
    fun rupees(p: Paise, showPaise: Boolean = true, signed: Boolean = false): String {
        val neg = p.value < 0
        val absPaise = abs(p.value)
        val sign = when {
            neg -> "-"
            signed && p.value > 0 -> "+"
            else -> ""
        }
        return if (showPaise) {
            "$sign₹${group(absPaise / 100)}.${(absPaise % 100).toString().padStart(2, '0')}"
        } else {
            "$sign₹${group((absPaise + 50) / 100)}"
        }
    }

    /** Price without currency symbol, e.g. "4,927.35". */
    fun price(p: Paise): String {
        val a = abs(p.value)
        return (if (p.value < 0) "-" else "") + group(a / 100) + "." + (a % 100).toString().padStart(2, '0')
    }

    /** Compact volume/OI form: 1.23 Cr, 4.5 L, 12.3 K. */
    fun compact(n: Long): String {
        val a = abs(n).toDouble()
        val sign = if (n < 0) "-" else ""
        return when {
            a >= 1e7 -> sign + trim(a / 1e7) + " Cr"
            a >= 1e5 -> sign + trim(a / 1e5) + " L"
            a >= 1e3 -> sign + trim(a / 1e3) + " K"
            else -> sign + a.roundToLong()
        }
    }

    fun percent(x: Double, decimals: Int = 2, signed: Boolean = true): String {
        val s = "%.${decimals}f".format(x)
        return if (signed && x > 0) "+$s%" else "$s%"
    }

    private fun trim(x: Double) = "%.2f".format(x).trimEnd('0').trimEnd('.')
}
