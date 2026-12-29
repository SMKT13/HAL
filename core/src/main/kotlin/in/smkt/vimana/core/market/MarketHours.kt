package `in`.smkt.vimana.core.market

import java.time.LocalTime

/**
 * NSE's hours (IST) for HAL, a share with futures and options, since 7 December 2026. Kept in one place because NSE has changed
 * them twice: on 3 August 2026 (closing auction 15:15 to 15:35, derivatives to 15:40) and again on 7 December.
 */
object MarketHours {
    val OPEN: LocalTime = LocalTime.of(9, 15)

    /** Normal trading in the share ends and the closing auction starts. */
    val CASH_CLOSE: LocalTime = LocalTime.of(15, 30)

    /** HAL futures and options stop trading, on expiry day too. The auction's trades are confirmed by now. */
    val DERIVATIVES_CLOSE: LocalTime = LocalTime.of(15, 45)

    /** The post-close session starts at the official closing price, so the day's close is known from here on. */
    val CLOSE_KNOWN: LocalTime = LocalTime.of(15, 50)
}
