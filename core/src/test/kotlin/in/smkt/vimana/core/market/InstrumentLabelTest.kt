package `in`.smkt.vimana.core.market

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InstrumentLabelTest {
    @Test fun storedKeysReadAsNames() {
        assertEquals("HAL FUT 29 DEC", Instrument.labelOf("HAL:FUTURE:2026-12-29"))
        assertEquals("HAL 4400 PE 29 DEC", Instrument.labelOf("HAL:PUT:2026-12-29:440000"))
        assertEquals("HAL 5000 PE 25 JAN", Instrument.labelOf("HAL:PUT:2027-01-25:500000"))
        assertEquals("HAL 4450.50 CE 29 DEC", Instrument.labelOf("HAL:CALL:2026-12-29:445050"))
        assertEquals("HAL", Instrument.labelOf("HAL:EQUITY"))
    }

    @Test fun aKeyRoundTrips() {
        val k = "HAL:PUT:2026-12-29:440000"
        assertEquals(k, Instrument.fromKey(k)!!.key)
    }

    @Test fun anUnreadableKeyIsShownAsItIs() {
        assertNull(Instrument.fromKey("NSE_FO|12345"))
        assertEquals("NSE_FO|12345", Instrument.labelOf("NSE_FO|12345"))
        assertEquals("HAL:PUT:2026-12-29", Instrument.labelOf("HAL:PUT:2026-12-29"))
    }
}
