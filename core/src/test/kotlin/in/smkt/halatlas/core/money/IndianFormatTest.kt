package `in`.smkt.halatlas.core.money

import kotlin.test.*

class IndianFormatTest {
    @Test fun grouping() {
        assertEquals("0", IndianFormat.group(0))
        assertEquals("999", IndianFormat.group(999))
        assertEquals("1,000", IndianFormat.group(1000))
        assertEquals("1,67,040", IndianFormat.group(167040))
        assertEquals("12,34,56,789", IndianFormat.group(123456789))
        assertEquals("-86,380", IndianFormat.group(-86380))
    }
    @Test fun rupees() {
        assertEquals("-₹1,67,040.00", IndianFormat.rupees(Paise.of("-167040")))
        assertEquals("₹4,927.35", IndianFormat.rupees(Paise.of("4927.35")))
        assertEquals("+₹8,835", IndianFormat.rupees(Paise.of("8835"), showPaise = false, signed = true))
        assertEquals("-₹0.05", IndianFormat.rupees(Paise(-5)))
    }
    @Test fun compact() {
        assertEquals("1.23 Cr", IndianFormat.compact(12_300_000))
        assertEquals("4.5 L", IndianFormat.compact(450_000))
    }
    @Test fun parsing() {
        assertEquals(492735L, Paise.of("4,927.35").value)
        assertEquals(492730L, Paise.of("4927.3").value)
        assertFailsWith<IllegalArgumentException> { Paise.of("1.234") }
        assertEquals(Paise(1000), Paise.ofRupees(9.995))
    }
}
