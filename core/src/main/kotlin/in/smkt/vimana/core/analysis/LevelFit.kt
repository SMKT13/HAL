package `in`.smkt.vimana.core.analysis

/**
 * Which price levels fit on a chart that spans [min] to [max]. The scale stretches to take in a level that is close, and leaves out
 * one so far away that it would flatten the price line; those are listed so the screen can name them instead of dropping them silently.
 */
class LevelFit<T> private constructor(val min: Double, val max: Double, val shown: List<T>, val above: List<T>, val below: List<T>) {
    companion object {
        /** A level may add at most this share of the chart's own span on its side. */
        const val STRETCH = 0.5

        fun <T> of(min: Double, max: Double, levels: List<T>, price: (T) -> Double): LevelFit<T> {
            val room = (max - min).coerceAtLeast(0.0) * STRETCH
            val sorted = levels.sortedByDescending(price)
            val shown = sorted.filter { price(it) in min - room..max + room }
            return LevelFit(
                minOf(min, shown.minOfOrNull(price) ?: min), maxOf(max, shown.maxOfOrNull(price) ?: max), shown,
                above = sorted.filter { price(it) > max + room }, below = sorted.filter { price(it) < min - room },
            )
        }
    }
}
