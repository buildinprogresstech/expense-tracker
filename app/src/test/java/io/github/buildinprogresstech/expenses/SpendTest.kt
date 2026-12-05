package io.github.buildinprogresstech.expenses

import io.github.buildinprogresstech.expenses.core.FX_FETCHED
import io.github.buildinprogresstech.expenses.core.applyRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/** Totals count foreign expenses at their home amount (all data is made up). */
class SpendTest {
    private val day = LocalDate.of(2026, 11, 21)
    private val month = YearMonth.of(2026, 11)
    private fun cad(id: String, category: String, amount: Double) = CoreExpense(id, day, "Shop", category, amount)
    private val yen = CoreExpense("j1", day, "Ramen Bar", "Dining", 1500.0, "JPY")

    private fun data(vararg rows: CoreExpense) = ExpenseData(
        expenses = rows.map { Expense.of(it) },
        budgets = mapOf("Dining" to 50.0),
    )

    @Test
    fun theHomeAmountCountsAndAWaitingExpenseDoesNot() {
        val waiting = data(cad("c1", "Dining", 10.0), yen)
        val dining = monthSpend(waiting, month, "CAD").first { it.category == "Dining" }
        assertEquals(10.0, dining.spent, 0.0001)

        val done = data(cad("c1", "Dining", 10.0), applyRate(yen, "CAD", 0.0092, FX_FETCHED))
        assertEquals(23.8, monthSpend(done, month, "CAD").first { it.category == "Dining" }.spent, 0.0001)
    }

    @Test
    fun theFxFieldsSurviveTheTripThroughTheScreenModel() {
        val done = applyRate(yen, "CAD", 0.0092, FX_FETCHED)
        val e = Expense.of(done)
        assertEquals(13.8, e.spend("CAD")!!, 0.0001)
        assertEquals(done, e.toCore())
        assertTrue(Expense.of(yen).waiting("CAD"))
        assertNull(Expense.of(yen).spend("CAD"))
        assertFalse(Expense.of(cad("c1", "Dining", 1.0)).waiting("CAD"))
        assertEquals("¥1,500", Expense.of(yen).amountText("CAD"))
    }
}
