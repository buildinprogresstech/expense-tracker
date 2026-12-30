package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.CategoryEdit
import io.github.buildinprogresstech.expenses.core.DEFAULT_BUDGET_GROUPS
import io.github.buildinprogresstech.expenses.core.GroupEdit
import io.github.buildinprogresstech.expenses.core.META_INCOME
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate

/** Budget plan rules on a real (in-memory) Room database. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BudgetPlanRepoTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: ExpenseRepo

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = ExpenseRepo(db) { LocalDate.of(2026, 12, 30) }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun defaultGroupsAndCategoryGroupsApplyWithNoStoredRows() = runTest {
        val d = repo.data.first()
        assertEquals(DEFAULT_BUDGET_GROUPS, d.groups)
        assertEquals("Needs", d.categoryGroups.getValue("Groceries"))
        assertEquals("Wants", d.categoryGroups.getValue("Dining"))
        assertTrue(db.dao().budgetGroups().isEmpty())
        assertEquals(null, d.income)
    }

    @Test
    fun removingNeedsMovesDefaultMappedGroceriesToChosenGroup() = runTest {
        repo.editGroups(GroupEdit.Remove("Needs", "Savings"))
        val d = repo.data.first()
        assertEquals(listOf("Wants", "Savings"), d.groups)
        assertEquals("Savings", d.categoryGroups.getValue("Groceries"))
        assertEquals("Savings", d.categoryGroups.getValue("Utilities"))
        // Materialised on the rows too.
        assertEquals("Savings", db.dao().categoryRows().first { it.name == "Groceries" }.budgetGroup)
        assertEquals(listOf("Wants", "Savings"), db.dao().budgetGroups().map { it.name })
    }

    @Test
    fun renamingWantsKeepsDiningInIt() = runTest {
        repo.setCategoryGroup("Dining", "wants")
        repo.editGroups(GroupEdit.Rename("Wants", "Fun"))
        val d = repo.data.first()
        assertEquals(listOf("Needs", "Fun", "Savings"), d.groups)
        assertEquals("Fun", d.categoryGroups.getValue("Dining"))
        assertEquals("Fun", db.dao().categoryRows().first { it.name == "Dining" }.budgetGroup)
        assertEquals("Needs", d.categoryGroups.getValue("Groceries"))
    }

    @Test
    fun setCategoryGroupChecksCategoryAndGroup() = runTest {
        repo.setCategoryGroup("Groceries", "savings")
        assertEquals("Savings", repo.data.first().categoryGroups.getValue("Groceries"))

        val badGroup = runCatching { repo.setCategoryGroup("Groceries", "Nope") }.exceptionOrNull()
        assertTrue(badGroup is IOException)
        assertEquals("Nope isn't a group", badGroup!!.message)

        val badCat = runCatching { repo.setCategoryGroup("Nope", "Wants") }.exceptionOrNull()
        assertTrue(badCat is IOException)
        assertEquals("There's no category called \"Nope\"", badCat!!.message)
        assertEquals("Savings", repo.data.first().categoryGroups.getValue("Groceries"))
    }

    @Test
    fun yearlyBudgetShowsMonthlyEquivalentAndAmountOnlySaveKeepsPeriod() = runTest {
        repo.editCategories(CategoryEdit.Add("Insurance"))
        val plans = repo.saveBudgetPlans(mapOf("Insurance" to "2400"), mapOf("Insurance" to BudgetPeriod.YEARLY))
        assertEquals(BudgetPlan(2400.0, BudgetPeriod.YEARLY), plans.getValue("Insurance"))
        var d = repo.data.first()
        assertEquals(200.0, d.budgets.getValue("Insurance"), 0.0)
        assertEquals(BudgetPlan(2400.0, BudgetPeriod.YEARLY), d.budgetPlans.getValue("Insurance"))

        repo.saveBudgets(mapOf("Insurance" to "3600"))
        d = repo.data.first()
        assertEquals(BudgetPlan(3600.0, BudgetPeriod.YEARLY), d.budgetPlans.getValue("Insurance"))
        assertEquals(300.0, d.budgets.getValue("Insurance"), 0.0)
    }

    @Test
    fun incomeIsSavedReadBackAndClearedAndRefusalsKeepIt() = runTest {
        assertEquals(5200.0, repo.saveIncome("5,200"))
        assertEquals(5200.0, repo.data.first().income)

        val e = runCatching { repo.saveIncome("-5") }.exceptionOrNull()
        assertTrue(e is IOException)
        assertEquals("Income: can't be negative", e!!.message)
        assertEquals(5200.0, repo.data.first().income)

        assertEquals(null, repo.saveIncome(""))
        assertEquals(null, repo.data.first().income)
        assertEquals(null, repo.meta(META_INCOME))
    }

    @Test
    fun addingHouseholdCategoriesWritesStyleAndGroupKeepsOtherLastAndSkipsExisting() = runTest {
        val added = repo.addHouseholdCategories(listOf("Housing", "Pets"))
        assertEquals(listOf("Housing", "Pets"), added)
        val d = repo.data.first()
        assertEquals("Other", d.categories.last())
        assertTrue(d.categories.indexOf("Housing") < d.categories.indexOf("Other"))
        assertTrue(d.categories.indexOf("Pets") < d.categories.indexOf("Other"))
        assertEquals("Needs", d.categoryGroups.getValue("Housing"))
        assertEquals("Needs", d.categoryGroups.getValue("Pets"))
        val rows = db.dao().categoryRows()
        assertEquals("🏠", rows.first { it.name == "Housing" }.emoji)
        assertEquals("Rent, mortgage, property tax, condo or HOA fees", rows.first { it.name == "Housing" }.hint)
        assertEquals("🐾", rows.first { it.name == "Pets" }.emoji)

        // Already-listed Housing is skipped when something else is picked, and refused alone.
        val again = repo.addHouseholdCategories(listOf("Housing", "Kids"))
        assertEquals(listOf("Kids"), again)
        assertEquals(1, repo.data.first().categories.count { it == "Housing" })
        val e = runCatching { repo.addHouseholdCategories(listOf("Housing")) }.exceptionOrNull()
        assertTrue(e is IOException)
        assertEquals("Pick at least one category", e!!.message)
    }

    @Test
    fun removingACategoryStillDeletesItsBudgetAndPlan() = runTest {
        repo.saveBudgetPlans(mapOf("Groceries" to "400"), emptyMap())
        repo.setCategoryGroup("Groceries", "Savings")
        repo.editCategories(CategoryEdit.Remove("Groceries"))
        val d = repo.data.first()
        assertTrue("Groceries" !in d.budgets)
        assertTrue("Groceries" !in d.budgetPlans)
        assertEquals(emptyList<BudgetRow>(), db.dao().budgets())
    }
}
