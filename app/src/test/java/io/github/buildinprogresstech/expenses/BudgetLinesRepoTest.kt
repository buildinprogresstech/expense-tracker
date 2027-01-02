package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.CategoryEdit
import io.github.buildinprogresstech.expenses.core.LineEdit
import io.github.buildinprogresstech.expenses.core.LineKind
import io.github.buildinprogresstech.expenses.core.budgetReview
import io.github.buildinprogresstech.expenses.core.fullMonthsBefore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/** Budget line rules on a real (in-memory) Room database. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BudgetLinesRepoTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: ExpenseRepo

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = ExpenseRepo(db) { TODAY }
    }

    @After
    fun tearDown() = db.close()

    private fun ids(n: Int) = (1..n).map { "line-$it" }

    private fun lineId(d: ExpenseData, category: String, name: String): String =
        d.budgetLines.single { it.category == category && it.name == name }.id

    @Test
    fun splitUtilitiesWithBudgetKeepsTotalAndWritesFiveLines() = runTest {
        repo.saveBudgetPlans(mapOf("Utilities" to "390"), emptyMap())
        repo.editLines(LineEdit.Split("Utilities", ids(5)))

        val d = repo.data.first()
        assertEquals(5, d.budgetLines.size)
        assertEquals(listOf("Budget so far", "Hydro", "Heating", "Water", "Phone & internet"), d.budgetLines.map { it.name })
        assertEquals(390.0, d.budgetLines.first().amount, 0.0)
        assertEquals(BudgetPlan(390.0, BudgetPeriod.MONTHLY), d.budgetPlans.getValue("Utilities"))
        assertEquals(390.0, d.budgets.getValue("Utilities"), 0.0)
    }

    @Test
    fun savingLineAmountsUpdatesBudgetsInTheSameEmission() = runTest {
        repo.editLines(LineEdit.Split("Utilities", ids(5)))
        assertFalse("Utilities" in repo.data.first().budgets)
        val d0 = repo.data.first()
        val typed = mapOf(
            lineId(d0, "Utilities", "Hydro") to "120",
            lineId(d0, "Utilities", "Heating") to "90",
            lineId(d0, "Utilities", "Water") to "40",
            lineId(d0, "Utilities", "Phone & internet") to "160",
        )
        val saved = repo.saveBudgetPlans(emptyMap(), emptyMap(), lineTyped = typed)
        assertEquals(BudgetPlan(410.0, BudgetPeriod.MONTHLY), saved.getValue("Utilities"))

        val d = repo.data.first()
        assertEquals(BudgetPlan(410.0, BudgetPeriod.MONTHLY), d.budgetPlans.getValue("Utilities"))
        assertEquals(410.0, d.budgets.getValue("Utilities"), 0.0)
    }

    @Test
    fun typingPlainAmountOrPeriodForLinedCategoryIsRefused() = runTest {
        repo.editLines(LineEdit.Split("Utilities", ids(5)))
        val before = repo.data.first()

        val e1 = runCatching { repo.saveBudgetPlans(mapOf("Utilities" to "500"), emptyMap()) }.exceptionOrNull()
        assertTrue(e1 is IOException)
        assertEquals("Utilities is broken down into items: change them instead", e1!!.message)

        val e2 = runCatching {
            repo.saveBudgetPlans(emptyMap(), mapOf("utilities" to BudgetPeriod.YEARLY))
        }.exceptionOrNull()
        assertTrue(e2 is IOException)
        assertEquals("Utilities is broken down into items: change them instead", e2!!.message)

        val after = repo.data.first()
        assertEquals(before.budgetLines, after.budgetLines)
        assertEquals(before.budgetPlans, after.budgetPlans)
        assertEquals(before.budgets, after.budgets)
    }

    @Test
    fun refusedLineAmountChangesNeitherLinesNorBudgets() = runTest {
        repo.saveBudgetPlans(mapOf("Utilities" to "390"), emptyMap())
        repo.editLines(LineEdit.Split("Utilities", ids(5)))
        val before = repo.data.first()
        val waterId = lineId(before, "Utilities", "Water")

        val e = runCatching {
            repo.saveBudgetPlans(
                mapOf("Dining" to "500"),
                emptyMap(),
                lineTyped = mapOf(waterId to "abc"),
            )
        }.exceptionOrNull()
        assertTrue(e is IOException)
        assertEquals("Utilities · Water: not a number", e!!.message)

        val after = repo.data.first()
        assertEquals(before.budgetLines, after.budgetLines)
        assertEquals(before.budgetPlans, after.budgetPlans)
        assertEquals(before.budgets, after.budgets)
        assertFalse("Dining" in after.budgets)
    }

    @Test
    fun removingCategoryMakesLinesUnassignedAndReAddingDoesNotBringThemBack() = runTest {
        repo.saveBudgetPlans(mapOf("Utilities" to "390"), emptyMap())
        repo.editLines(LineEdit.Split("Utilities", ids(5)))

        repo.editCategories(CategoryEdit.Remove("Utilities"))
        val removed = repo.data.first()
        assertEquals(5, removed.budgetLines.size)
        assertTrue(removed.budgetLines.all { it.category.isEmpty() && it.removedFrom == "Utilities" })
        assertFalse("Utilities" in removed.budgetPlans)
        assertFalse("Utilities" in removed.budgets)
        assertTrue(db.dao().budgets().none { it.category == "Utilities" })

        repo.editCategories(CategoryEdit.Add("Utilities"))
        val readded = repo.data.first()
        assertEquals(removed.budgetLines, readded.budgetLines)
        assertTrue(readded.budgetLines.all { it.category.isEmpty() && it.removedFrom == "Utilities" })
        assertFalse("Utilities" in readded.budgetPlans)
        assertFalse("Utilities" in readded.budgets)
    }

    @Test
    fun applyBudgetChangesWritesAdjustmentAndBudgetEqualsTarget() = runTest {
        repo.editLines(LineEdit.Split("Utilities", ids(5)))
        val d0 = repo.data.first()
        repo.saveBudgetPlans(
            emptyMap(),
            emptyMap(),
            lineTyped = mapOf(
                lineId(d0, "Utilities", "Hydro") to "120",
                lineId(d0, "Utilities", "Water") to "40",
            ),
        )
        assertEquals(160.0, repo.data.first().budgets.getValue("Utilities"), 0.0)

        val returned = repo.applyBudgetChanges(mapOf("Utilities" to 200.0))
        assertEquals(BudgetPlan(200.0, BudgetPeriod.MONTHLY), returned.getValue("Utilities"))

        val d = repo.data.first()
        assertEquals(BudgetPlan(200.0, BudgetPeriod.MONTHLY), d.budgetPlans.getValue("Utilities"))
        assertEquals(200.0, d.budgets.getValue("Utilities"), 0.0)
        val adj = d.budgetLines.single { it.category == "Utilities" && it.kind == LineKind.ADJUSTMENT }
        assertEquals(40.0, adj.amount, 0.0)
        assertEquals(160.0 + adj.amount, d.budgetPlans.getValue("Utilities").amount, 0.0)
    }

    @Test
    fun yearlyLineMakesPlanYearlyAndReviewUsesTwelveMonthWindow() = runTest {
        repo.editLines(LineEdit.Split("Travel", ids(2)))
        val d0 = repo.data.first()
        repo.saveBudgetPlans(
            emptyMap(),
            emptyMap(),
            lineTyped = mapOf(
                lineId(d0, "Travel", "Big trip") to "2400",
                lineId(d0, "Travel", "Weekend trips") to "100",
            ),
        )
        val d = repo.data.first()
        assertEquals(BudgetPlan(3600.0, BudgetPeriod.YEARLY), d.budgetPlans.getValue("Travel"))
        assertEquals(300.0, d.budgets.getValue("Travel"), 0.0)

        // 12 × 400 = 4800 over the year (> 3600 × 1.15), but never over 3600 in any single month.
        val months = fullMonthsBefore(TODAY, 12)
        val expenses = months.mapIndexed { i, ym ->
            val date = if (i == 0) ym.atDay(1) else ym.atDay(15)
            CoreExpense("made-up-$i", date, "Made-up travel", "Travel", 400.0)
        }
        db.dao().upsert(expenses.map(ExpenseRow::of))
        val withExpenses = repo.data.first()

        val items = budgetReview(
            withExpenses.categories,
            withExpenses.budgetPlans,
            withExpenses.categoryGroups,
            withExpenses.expenses.map { it.toCore() },
            "CAD",
            TODAY,
            15,
            emptySet(),
        )
        assertEquals(listOf("Travel"), items.map { it.over.category })
        val over = items.single().over
        assertEquals(BudgetPeriod.YEARLY, over.plan.period)
        assertEquals(months, over.months)
        assertEquals(4800.0, over.typical, 0.0)
    }

    companion object {
        private val TODAY: LocalDate = LocalDate.of(2026, 12, 30)
    }
}
