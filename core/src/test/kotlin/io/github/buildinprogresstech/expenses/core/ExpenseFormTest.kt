package io.github.buildinprogresstech.expenses.core

import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExpenseFormTest {
    private val form = ExpenseForm("14.75", false, " Corner Cafe ", "Dining", " 2026-11-26 ", " Card ", " Latte ")

    private fun ok(f: ExpenseForm, fileId: String? = "manual-abc", clientId: String? = "client-1234", foreign: Boolean = false) =
        (checkExpenseForm(f, fileId, clientId, foreign) as FormCheck.Ok).request

    private fun error(f: ExpenseForm, foreign: Boolean = false) =
        (checkExpenseForm(f, "manual-abc", null, foreign) as FormCheck.Invalid).message

    @Test
    fun `an edit becomes a trimmed save request for that row`() {
        assertEquals(
            SaveRequest(
                fileId = "manual-abc", clientId = null, date = "2026-11-26", merchant = "Corner Cafe", category = "Dining",
                amount = 14.75, paymentMethod = "Card", description = "Latte", homeAmount = null,
            ),
            ok(form),
        )
    }

    @Test
    fun `an add sends the client id and a blank payment becomes Unknown`() {
        val r = ok(form.copy(payment = "  "), fileId = null)
        assertNull(r.fileId)
        assertEquals("client-1234", r.clientId)
        assertEquals("Unknown", r.paymentMethod)
        // an edit keeps a blank payment blank
        assertEquals("", ok(form.copy(payment = "  ")).paymentMethod)
    }

    @Test
    fun `amounts may be typed with a comma or a dollar sign, and a refund is negative`() {
        assertEquals(14.5, ok(form.copy(amount = "14,50")).amount)
        assertEquals(14.5, ok(form.copy(amount = " $14.50 ")).amount)
        assertEquals(-14.5, ok(form.copy(amount = "14.50", refund = true)).amount)
    }

    @Test
    fun `the first problem is the one shown`() {
        assertEquals("Enter the amount, e.g. 45.20", error(form.copy(amount = "")))
        assertEquals("Enter the amount, e.g. 45.20", error(form.copy(amount = "abc")))
        assertEquals("Enter the amount, e.g. 45.20", error(form.copy(amount = "0")))
        assertEquals("Enter the amount, e.g. 45.20", error(form.copy(amount = "-5", merchant = "")))
        assertEquals("Enter the merchant", error(form.copy(merchant = " ", category = "")))
        assertEquals("Pick a category", error(form.copy(category = "", date = "x")))
        assertEquals("Date must be YYYY-MM-DD", error(form.copy(date = "26/11/2026")))
        assertEquals("Date must be YYYY-MM-DD", error(form.copy(date = "2026-02-30")))
    }

    @Test
    fun `a foreign expense takes the statement amount, and a blank one keeps the rate`() {
        assertEquals(19.9, ok(form.copy(homeText = " $19,90 "), foreign = true).homeAmount)
        assertNull(ok(form.copy(homeText = "  "), foreign = true).homeAmount)
        assertEquals("Enter the amount from your statement, e.g. 14.57", error(form.copy(homeText = "abc"), foreign = true))
        assertEquals("Enter the amount from your statement, e.g. 14.57", error(form.copy(homeText = "0"), foreign = true))
        assertEquals("Enter the amount from your statement, e.g. 14.57", error(form.copy(homeText = "$"), foreign = true))
        // the amount's own error comes first
        assertEquals("Enter the amount, e.g. 45.20", error(form.copy(amount = "", homeText = "abc"), foreign = true))
    }

    @Test
    fun `a home-currency expense ignores the statement amount`() {
        assertNull(ok(form.copy(homeText = "19.90")).homeAmount)
        assertNull(ok(form.copy(homeText = "abc")).homeAmount)
    }

    @Test
    fun `the chips move at the next midnight, in the phone's zone`() {
        val toronto = ZoneId.of("America/Toronto")
        fun at(t: String) = LocalDateTime.parse(t).atZone(toronto)
        assertEquals(Duration.ofMinutes(1), untilTomorrow(at("2026-11-28T23:59")))
        assertEquals(Duration.ofHours(24), untilTomorrow(at("2026-11-28T00:00")))
        // the night the clocks go back (2026-11-01) is 25 hours long
        assertEquals(Duration.ofHours(25), untilTomorrow(at("2026-11-01T00:00")))
    }
}
