package io.github.buildinprogresstech.expenses.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BudgetsTest {
    private val cats = listOf("Groceries", "Dining", "Other")

    private fun edit(current: Map<String, Double>, typed: Map<String, String>, currency: String = "CAD") =
        editBudgets(cats, current, typed, currency)

    @Test
    fun `typed amounts are set and overwrite`() {
        val r = edit(mapOf("Groceries" to 300.0), mapOf("Groceries" to "400", "Dining" to "150")).getOrThrow()
        assertEquals(mapOf("Groceries" to 400.0, "Dining" to 150.0), r)
    }

    @Test
    fun `untouched budgets are kept`() {
        val r = edit(mapOf("Groceries" to 300.0, "Dining" to 100.0), mapOf("Dining" to "120")).getOrThrow()
        assertEquals(mapOf("Groceries" to 300.0, "Dining" to 120.0), r)
    }

    @Test
    fun `blank and zero remove a budget`() {
        val r = edit(mapOf("Groceries" to 300.0, "Dining" to 100.0, "Other" to 50.0), mapOf("Groceries" to "  ", "Dining" to "0")).getOrThrow()
        assertEquals(mapOf("Other" to 50.0), r)
    }

    @Test
    fun `typed prices are read like any other price`() {
        val r = edit(emptyMap(), mapOf("Groceries" to "$1,234.50", "Dining" to "4,50")).getOrThrow()
        assertEquals(mapOf("Groceries" to 1234.5, "Dining" to 4.5), r)
    }

    @Test
    fun `negative, not a number and too large are refused with the category name, all reasons together`() {
        val e = edit(emptyMap(), mapOf("Groceries" to "-5", "Dining" to "abc", "Other" to "100000")).exceptionOrNull()!!
        val lines = e.message!!.lines()
        assertEquals(3, lines.size)
        assertTrue("Groceries: can't be negative" in lines)
        assertTrue("Dining: not a number" in lines)
        assertTrue("Other: too large" in lines)
    }

    @Test
    fun `one refused field changes nothing`() {
        assertTrue(edit(mapOf("Groceries" to 300.0), mapOf("Groceries" to "400", "Dining" to "abc")).isFailure)
    }

    @Test
    fun `categories are matched ignoring case and stored with the list's spelling`() {
        val r = edit(mapOf("groceries" to 300.0), mapOf("DINING" to "150")).getOrThrow()
        assertEquals(mapOf("Groceries" to 300.0, "Dining" to 150.0), r)
    }

    @Test
    fun `a typed category that isn't on the list is refused`() {
        val e = edit(emptyMap(), mapOf("Travel" to "50")).exceptionOrNull()!!
        assertEquals("Travel: not a category", e.message)
    }

    @Test
    fun `stored budgets for unlisted categories are dropped`() {
        val r = edit(mapOf("Groceries" to 300.0, "Travel" to 999.0), emptyMap()).getOrThrow()
        assertEquals(mapOf("Groceries" to 300.0), r)
    }

    @Test
    fun `currencies without decimals take whole amounts`() {
        assertEquals(mapOf("Groceries" to 25000.0), edit(emptyMap(), mapOf("Groceries" to "25,000"), "JPY").getOrThrow())
    }

    @Test
    fun `a saved budget is shown without a trailing zero decimals`() {
        assertEquals("400", budgetText(400.0, "CAD"))
        assertEquals("150.50", budgetText(150.5, "CAD"))
        assertEquals("", budgetText(null, "CAD"))
        assertEquals("", budgetText(0.0, "CAD"))
        assertEquals("25000", budgetText(25000.0, "JPY"))
    }

    @Test
    fun `after a category edit only listed categories keep a budget`() {
        val kept = budgetsAfterCategoryEdit(listOf("Groceries", "Other"), mapOf("Groceries" to 300.0, "dining" to 100.0, "OTHER" to 5.0))
        assertEquals(mapOf("Groceries" to 300.0, "OTHER" to 5.0), kept)
    }
}
