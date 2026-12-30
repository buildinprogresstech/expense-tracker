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

    private fun editPlans(
        current: Map<String, BudgetPlan>,
        typed: Map<String, String>,
        periods: Map<String, BudgetPeriod> = emptyMap(),
    ) = editBudgetPlans(cats + "Insurance", current, typed, periods, "CAD")

    @Test
    fun `a yearly amount is stored as typed with YEARLY`() {
        val r = editPlans(emptyMap(), mapOf("Insurance" to "2400"), mapOf("Insurance" to BudgetPeriod.YEARLY)).getOrThrow()
        assertEquals(mapOf("Insurance" to BudgetPlan(2400.0, BudgetPeriod.YEARLY)), r)
        assertEquals(200.0, r.getValue("Insurance").monthly)
    }

    @Test
    fun `a period-only change keeps the amount and a typed amount keeps the period`() {
        val current = mapOf("Insurance" to BudgetPlan(2400.0, BudgetPeriod.YEARLY), "Groceries" to BudgetPlan(300.0))
        val switched = editPlans(current, emptyMap(), mapOf("Insurance" to BudgetPeriod.MONTHLY)).getOrThrow()
        assertEquals(BudgetPlan(2400.0, BudgetPeriod.MONTHLY), switched.getValue("Insurance"))
        assertEquals(BudgetPlan(300.0), switched.getValue("Groceries"))

        val retyped = editPlans(current, mapOf("Insurance" to "1200")).getOrThrow()
        assertEquals(BudgetPlan(1200.0, BudgetPeriod.YEARLY), retyped.getValue("Insurance"))
    }

    @Test
    fun `a period-only change on a category without a budget stores nothing`() {
        val r = editPlans(emptyMap(), emptyMap(), mapOf("Insurance" to BudgetPeriod.YEARLY, "Dining" to BudgetPeriod.YEARLY)).getOrThrow()
        assertEquals(emptyMap(), r)
    }

    @Test
    fun `blank or zero removes even with a period`() {
        val current = mapOf("Insurance" to BudgetPlan(2400.0, BudgetPeriod.YEARLY), "Groceries" to BudgetPlan(300.0))
        val r = editPlans(current, mapOf("Insurance" to "  ", "Groceries" to "0"), mapOf("Insurance" to BudgetPeriod.MONTHLY)).getOrThrow()
        assertEquals(emptyMap(), r)
    }

    @Test
    fun `refused fields list every reason and return failure`() {
        val e = editPlans(
            mapOf("Groceries" to BudgetPlan(300.0)),
            mapOf("Groceries" to "400", "Dining" to "abc", "Other" to "-1"),
            mapOf("Travel" to BudgetPeriod.YEARLY),
        ).exceptionOrNull()!!
        assertEquals(setOf("Dining: not a number", "Other: can't be negative", "Travel: not a category"), e.message!!.lines().toSet())
        assertEquals(3, e.message!!.lines().size)
    }

    @Test
    fun `a period change on a non-listed category is refused`() {
        val e = editPlans(emptyMap(), emptyMap(), mapOf("Travel" to BudgetPeriod.MONTHLY)).exceptionOrNull()!!
        assertEquals("Travel: not a category", e.message)
    }
}
