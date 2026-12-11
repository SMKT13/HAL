package `in`.smkt.halatlas.core.money

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Exact money amount in paise (1/100 rupee). All accounting is done in paise so that
 * results are deterministic and free of floating-point drift.
 */
@JvmInline
value class Paise(val value: Long) : Comparable<Paise> {
    operator fun plus(o: Paise) = Paise(Math.addExact(value, o.value))
    operator fun minus(o: Paise) = Paise(Math.subtractExact(value, o.value))
    operator fun unaryMinus() = Paise(-value)
    operator fun times(qty: Int) = Paise(Math.multiplyExact(value, qty.toLong()))
    operator fun times(qty: Long) = Paise(Math.multiplyExact(value, qty))
    override fun compareTo(other: Paise) = value.compareTo(other.value)

    val rupees: Double get() = value / 100.0
    val isNegative: Boolean get() = value < 0
    fun abs() = Paise(abs(value))

    override fun toString(): String = IndianFormat.rupees(this)

    companion object {
        val ZERO = Paise(0)

        /** Parses a rupee amount such as "4927.35" exactly. Rejects more than 2 decimals. */
        fun of(rupees: String): Paise {
            val bd = BigDecimal(rupees.trim().replace(",", ""))
            require(bd.scale() <= 2 || bd.stripTrailingZeros().scale() <= 2) { "More than 2 decimals: $rupees" }
            return Paise(bd.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact())
        }

        /** Rounds a computed rupee value (e.g. a theoretical option price) half-up to the nearest paisa. */
        fun ofRupees(rupees: Double): Paise {
            require(rupees.isFinite()) { "Non-finite amount" }
            return Paise(BigDecimal.valueOf(rupees).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact())
        }

        fun ofRupees(rupees: Long) = Paise(Math.multiplyExact(rupees, 100L))

        /** Price × quantity / divisor, rounded half-up, for proportional allocation of charges. */
        fun prorate(total: Paise, part: Int, whole: Int): Paise {
            require(whole > 0)
            return Paise((total.value.toDouble() * part / whole).roundToLong())
        }
    }
}

fun Iterable<Paise>.sum(): Paise = fold(Paise.ZERO) { a, b -> a + b }
inline fun <T> Iterable<T>.sumOfPaise(selector: (T) -> Paise): Paise = fold(Paise.ZERO) { a, t -> a + selector(t) }
