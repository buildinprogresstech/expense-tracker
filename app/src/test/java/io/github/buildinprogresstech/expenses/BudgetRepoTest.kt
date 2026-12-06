package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.CategoryEdit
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

/** Budgets on a real (in-memory) Room database. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BudgetRepoTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: ExpenseRepo

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = ExpenseRepo(db) { LocalDate.of(2026, 12, 3) }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun budgets() = repo.data.first().budgets

    @Test
    fun savedBudgetsAreReadBack() = runTest {
        repo.saveBudgets(mapOf("Groceries" to "400", "Dining" to "150.50"))
        assertEquals(mapOf("Groceries" to 400.0, "Dining" to 150.5), budgets())
        repo.saveBudgets(mapOf("Dining" to ""))
        assertEquals(mapOf("Groceries" to 400.0), budgets())
    }

    @Test
    fun aRefusalLeavesTheTableUnchanged() = runTest {
        repo.saveBudgets(mapOf("Groceries" to "400"))
        val e = runCatching { repo.saveBudgets(mapOf("Groceries" to "500", "Dining" to "abc")) }.exceptionOrNull()
        assertTrue(e is IOException)
        assertEquals("Dining: not a number", e!!.message)
        assertEquals(mapOf("Groceries" to 400.0), budgets())
    }

    @Test
    fun removingACategoryDeletesItsBudgetAndKeepsTheOthers() = runTest {
        repo.saveBudgets(mapOf("Groceries" to "400", "Dining" to "150"))
        repo.editCategories(CategoryEdit.Remove("Dining"))
        assertEquals(mapOf("Groceries" to 400.0), budgets())
    }

    @Test
    fun removingACategoryStoredWithOtherCapitalsStillDeletesItsBudget() = runTest {
        db.openHelper.writableDatabase.execSQL("INSERT INTO budgets(category, amount) VALUES ('dining', 150.0)")
        repo.editCategories(CategoryEdit.Remove("Dining"))
        assertEquals(0, db.openHelper.readableDatabase.query("SELECT * FROM budgets").use { it.count })
    }

    @Test
    fun budgetsOfUnlistedCategoriesDontCount() = runTest {
        db.openHelper.writableDatabase.execSQL("INSERT INTO budgets(category, amount) VALUES ('Travelx', 99.0), ('Groceries', 400.0)")
        assertEquals(mapOf("Groceries" to 400.0), budgets())
    }
}
