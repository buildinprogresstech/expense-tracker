package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MoneyTest {
    @Test
    fun `the home currency keeps the dollar look whatever its code`() {
        assertEquals("$1,234.50", formatMoney(1234.5, "CAD", "CAD"))
        assertEquals("-$20.00", formatMoney(-20.0, "USD", "USD"))
    }

    @Test
    fun `currencies without decimals are written without them`() {
        assertEquals("¥15,000", formatMoney(15000.0, "JPY", "CAD"))
        assertEquals("2,500,000 VND", formatMoney(2_500_000.0, "VND", "CAD"))
        assertEquals("150,000 KRW", formatMoney(150_000.0, "KRW", "CAD"))
        assertEquals(0, fractionDigits("JPY"))
    }

    @Test
    fun `currencies with decimals keep two`() {
        assertEquals("฿420.00", formatMoney(420.0, "THB", "CAD"))
        assertEquals("-€8.40", formatMoney(-8.4, "EUR", "CAD"))
        assertEquals(2, fractionDigits("THB"))
        assertEquals(2, fractionDigits("XXQ"))
    }

    @Test
    fun `the amount limit depends on the currency`() {
        assertTrue(amountTooLarge(100_000.0, "CAD", "CAD"))
        assertFalse(amountTooLarge(99_999.99, "CAD", "CAD"))
        assertFalse(amountTooLarge(2_500_000.0, "VND", "CAD"))
        assertTrue(amountTooLarge(-1e10, "VND", "CAD"))
    }

    @Test
    fun `typed prices follow the currency`() {
        assertEquals(25000.0, parsePrice("25,000", "VND"))
        assertEquals(1100.0, parsePrice("¥1,100", "JPY"))
        assertEquals(4.5, parsePrice("4,50", "CAD"))
        assertEquals(1234.5, parsePrice("$1,234.50", "CAD"))
        assertEquals(-2.0, parsePrice("-2", "CAD"))
        assertEquals(1.235, parsePrice("1,2349", "KWD"))
        assertNull(parsePrice("", "CAD"))
        assertNull(parsePrice("abc", "JPY"))
    }
}
