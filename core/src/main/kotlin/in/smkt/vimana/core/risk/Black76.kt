package `in`.smkt.vimana.core.risk

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Black-76 pricing for European options using the futures price as the forward.
 * NSE stock options are European (settled in shares at expiry), so this is the model used for all
 * theoretical (non-expiry) valuations. Results are estimates, never market prices.
 */
object Black76 {

    data class Greeks(val price: Double, val delta: Double)

    /** Per unit of the contract: gamma per ₹1 move, theta per calendar day, vega per 1 volatility point (1%). */
    data class Sensitivities(val gamma: Double, val thetaPerDay: Double, val vegaPerPoint: Double)

    /**
     * Black-76 gamma, theta and vega at rate 0 (the same for calls and puts):
     * gamma = φ(d1) / (F σ √T); theta = −F φ(d1) σ / (2 √T) per year ÷ 365; vega = F φ(d1) √T ÷ 100.
     * At or after expiry, or with zero volatility, all three are 0.
     */
    fun sensitivities(forward: Double, strike: Double, years: Double, vol: Double): Sensitivities {
        require(forward > 0 && strike > 0 && vol >= 0)
        if (years <= 0.0 || vol == 0.0) return Sensitivities(0.0, 0.0, 0.0)
        val rootT = sqrt(years)
        val d1 = (ln(forward / strike) + 0.5 * vol * vol * years) / (vol * rootT)
        val pdf = exp(-0.5 * d1 * d1) / sqrt(2 * Math.PI)
        return Sensitivities(
            gamma = pdf / (forward * vol * rootT),
            thetaPerDay = -forward * pdf * vol / (2 * rootT) / DAYS_PER_YEAR,
            vegaPerPoint = forward * pdf * rootT / VOL_POINTS,
        )
    }

    private const val DAYS_PER_YEAR = 365.0
    private const val VOL_POINTS = 100.0

    fun price(isCall: Boolean, forward: Double, strike: Double, years: Double, vol: Double, rate: Double): Double =
        greeks(isCall, forward, strike, years, vol, rate).price

    fun greeks(isCall: Boolean, forward: Double, strike: Double, years: Double, vol: Double, rate: Double): Greeks {
        require(forward > 0 && strike > 0 && vol >= 0)
        if (years <= 0.0 || vol == 0.0) {
            val intrinsic = if (isCall) maxOf(forward - strike, 0.0) else maxOf(strike - forward, 0.0)
            val df = if (years > 0) exp(-rate * years) else 1.0
            val delta = when {
                isCall -> if (forward > strike) 1.0 else 0.0
                else -> if (forward < strike) -1.0 else 0.0
            }
            return Greeks(intrinsic * df, delta * df)
        }
        val sd = vol * sqrt(years)
        val d1 = (ln(forward / strike) + 0.5 * vol * vol * years) / sd
        val d2 = d1 - sd
        val df = exp(-rate * years)
        return if (isCall) Greeks(df * (forward * cdf(d1) - strike * cdf(d2)), df * cdf(d1))
        else Greeks(df * (strike * cdf(-d2) - forward * cdf(-d1)), -df * cdf(-d1))
    }

    /**
     * Implied volatility from an observed option price, by bisection. Returns null when the price is
     * outside no-arbitrage bounds (e.g. below discounted intrinsic) so no volatility is invented.
     */
    fun impliedVol(isCall: Boolean, marketPrice: Double, forward: Double, strike: Double, years: Double, rate: Double): Double? {
        if (years <= 0 || marketPrice <= 0) return null
        val df = exp(-rate * years)
        val intrinsic = df * (if (isCall) maxOf(forward - strike, 0.0) else maxOf(strike - forward, 0.0))
        val upper = df * (if (isCall) forward else strike)
        if (marketPrice < intrinsic - 1e-9 || marketPrice >= upper) return null
        var lo = 1e-4
        var hi = 5.0
        if (price(isCall, forward, strike, years, hi, rate) < marketPrice) return null
        repeat(200) {
            val mid = (lo + hi) / 2
            if (price(isCall, forward, strike, years, mid, rate) > marketPrice) hi = mid else lo = mid
            if (hi - lo < 1e-7) return (lo + hi) / 2
        }
        return (lo + hi) / 2
    }

    /** Standard normal CDF (Hart / West double-precision algorithm, accurate to ~1e-15). */
    fun cdf(x: Double): Double {
        val z = abs(x)
        val c: Double
        if (z > 37.0) {
            c = 0.0
        } else {
            val e = exp(-z * z / 2)
            c = if (z < 7.07106781186547) {
                var n = 3.52624965998911e-02 * z + 0.700383064443688
                n = n * z + 6.37396220353165; n = n * z + 33.912866078383
                n = n * z + 112.079291497871; n = n * z + 221.213596169931
                n = n * z + 220.206867912376
                var d = 8.83883476483184e-02 * z + 1.75566716318264
                d = d * z + 16.064177579207; d = d * z + 86.7807322029461
                d = d * z + 296.564248779674; d = d * z + 637.333633378831
                d = d * z + 793.826512519948; d = d * z + 440.413735824752
                e * n / d
            } else {
                var b = z + 0.65
                b = z + 4 / b; b = z + 3 / b; b = z + 2 / b; b = z + 1 / b
                e / b / 2.506628274631
            }
        }
        return if (x > 0) 1 - c else c
    }
}
