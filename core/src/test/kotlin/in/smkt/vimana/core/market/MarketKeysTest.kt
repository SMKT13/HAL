package `in`.smkt.vimana.core.market

import java.time.LocalDate
import kotlin.test.*

class MarketKeysTest {
    @Test fun nearestFutureSkipsExpiredContracts() {
        val keys = listOf("HAL:FUTURE:2026-11-25", "HAL:FUTURE:2027-01-27", "HAL:FUTURE:2026-12-29", "HAL:EQUITY", "HAL:PUT:2026-12-29:440000")
        assertEquals("HAL:FUTURE:2026-12-29", MarketKeys.nearestFuture(keys, LocalDate.of(2026, 12, 11)) { it })
        assertEquals("HAL:FUTURE:2026-12-29", MarketKeys.nearestFuture(keys, LocalDate.of(2026, 12, 29)) { it }, "expiry day itself still counts")
        assertEquals("HAL:FUTURE:2027-01-27", MarketKeys.nearestFuture(keys, LocalDate.of(2026, 12, 30)) { it })
        assertNull(MarketKeys.nearestFuture(keys, LocalDate.of(2027, 2, 1)) { it })
    }
}
