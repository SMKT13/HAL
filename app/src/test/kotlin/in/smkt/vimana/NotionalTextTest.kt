package `in`.smkt.vimana

import `in`.smkt.vimana.core.money.Paise
import `in`.smkt.vimana.ui.portfolio.notionalText
import org.junit.Assert.assertEquals
import org.junit.Test

class NotionalTextTest {
    @Test fun signGoesBeforeTheRupeeSymbol() {
        // Review 2026-12-18: a short delta read "≈ ₹−14.57 L notional"; every other amount puts the sign first.
        assertEquals("≈ \u2212₹14.57 L notional", notionalText(-300.0, Paise.of("4857.35")))
        assertEquals("≈ ₹14.57 L notional", notionalText(300.0, Paise.of("4857.35")))
        assertEquals("≈ ₹0 notional", notionalText(0.0, Paise.of("4857.35")))
    }
}
