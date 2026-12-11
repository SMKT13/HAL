package `in`.smkt.halatlas.core.analysis

import `in`.smkt.halatlas.core.market.DataStamp
import `in`.smkt.halatlas.core.market.OptionChain
import `in`.smkt.halatlas.core.money.Paise
import java.time.LocalDate

enum class BuildUp(val description: String, val score: Int) {
    LONG_BUILDUP("long build-up (price up, OI up)", 1),
    SHORT_COVERING("short covering (price up, OI down)", 1),
    SHORT_BUILDUP("short build-up (price down, OI up)", -1),
    LONG_UNWINDING("long unwinding (price down, OI down)", -1);

    companion object {
        fun of(priceChange: Double, oiChange: Long): BuildUp? = when {
            priceChange > 0 && oiChange > 0 -> LONG_BUILDUP
            priceChange > 0 && oiChange < 0 -> SHORT_COVERING
            priceChange < 0 && oiChange > 0 -> SHORT_BUILDUP
            priceChange < 0 && oiChange < 0 -> LONG_UNWINDING
            else -> null
        }
    }
}

data class DerivativesSummary(
    val expiry: LocalDate,
    val stamp: DataStamp,
    val basis: Paise?,
    val basisPct: Double?,
    val pcrOi: Double?,
    val pcrVolume: Double?,
    val maxPain: Paise?,
    /** Strike with the largest put OI, often read as support. */
    val putOiSupport: Paise?,
    /** Strike with the largest call OI, often read as resistance. */
    val callOiResistance: Paise?,
    val atmIv: Double?,
    val totalCallOiChange: Long?,
    val totalPutOiChange: Long?,
    val buildUp: BuildUp?,
) {
    companion object {
        fun of(
            chain: OptionChain,
            spot: Paise?,
            futures: Paise?,
            futuresPrevClose: Paise?,
            futuresOi: Long?,
            futuresPrevOi: Long?,
        ): DerivativesSummary {
            val rows = chain.rows
            val callOi = rows.mapNotNull { it.callOi }.sum()
            val putOi = rows.mapNotNull { it.putOi }.sum()
            val callVol = rows.mapNotNull { it.callVolume }.sum()
            val putVol = rows.mapNotNull { it.putVolume }.sum()
            val hasOi = rows.any { it.callOi != null || it.putOi != null }
            val maxPain = if (!hasOi) null else rows.minByOrNull { r ->
                rows.sumOf { o ->
                    val callPain = maxOf(0L, r.strike.value - o.strike.value) * (o.callOi ?: 0)
                    val putPain = maxOf(0L, o.strike.value - r.strike.value) * (o.putOi ?: 0)
                    (callPain + putPain).toDouble()
                }
            }?.strike
            val atm = rows.minByOrNull { kotlin.math.abs(it.strike.value - chain.underlyingPrice.value) }
            val atmIv = atm?.let { r -> listOfNotNull(r.callIv, r.putIv).takeIf { it.isNotEmpty() }?.average() }
            val basis = if (spot != null && futures != null) futures - spot else null
            val buildUp = if (futures != null && futuresPrevClose != null && futuresOi != null && futuresPrevOi != null)
                BuildUp.of((futures - futuresPrevClose).rupees, futuresOi - futuresPrevOi) else null
            return DerivativesSummary(
                expiry = chain.expiry,
                stamp = chain.stamp,
                basis = basis,
                basisPct = if (basis != null && spot != null && spot.value != 0L) basis.value * 100.0 / spot.value else null,
                pcrOi = if (callOi > 0) putOi.toDouble() / callOi else null,
                pcrVolume = if (callVol > 0) putVol.toDouble() / callVol else null,
                maxPain = maxPain,
                putOiSupport = rows.filter { (it.putOi ?: 0) > 0 }.maxByOrNull { it.putOi!! }?.strike,
                callOiResistance = rows.filter { (it.callOi ?: 0) > 0 }.maxByOrNull { it.callOi!! }?.strike,
                atmIv = atmIv,
                totalCallOiChange = rows.mapNotNull { it.callOiChange }.takeIf { it.isNotEmpty() }?.sum(),
                totalPutOiChange = rows.mapNotNull { it.putOiChange }.takeIf { it.isNotEmpty() }?.sum(),
                buildUp = buildUp,
            )
        }
    }
}
