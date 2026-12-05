package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.LegacyData
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.SplitItem
import io.github.buildinprogresstech.expenses.core.Tax
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/** The repository on a real (in-memory) Room database. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ExpenseRepoTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: ExpenseRepo
    private val today = LocalDate.of(2026, 12, 3)
    private val day = LocalDate.of(2026, 11, 20)

    private val legacy = LegacyData(
        expenses = listOf(
            CoreExpense("app-1", day, "Corner Grocer", "Groceries", 50.0, source = "app", hasReceipt = true),
            CoreExpense("", day, "Old Row", "Dining", 9.5, source = "manual"),
            CoreExpense("app-2", day, "Corner Grocer", "Groceries", 20.0, source = "app", hasReceipt = true),
            CoreExpense("app-2~shopping", day, "Corner Grocer", "Shopping", 5.0, source = "app", hasReceipt = true),
        ),
        budgets = mapOf("Groceries" to 400.0),
        categories = listOf("Groceries", "Dining", "Shopping", "Pets"),
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = ExpenseRepo(db) { today }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun data() = repo.data.first()
    private suspend fun row(id: String) = data().expenses.firstOrNull { it.fileId == id }

    @Test
    fun importCopiesEverythingOnce() = runTest {
        assertFalse(repo.isImported())
        assertEquals(4, repo.importLegacy(legacy))
        assertTrue(repo.isImported())

        val d = data()
        assertEquals(84.5, d.expenses.sumOf { it.amount }, 0.001)
        assertEquals(setOf("app-1", "legacy-1", "app-2", "app-2~shopping"), d.expenses.map { it.fileId }.toSet())
        assertEquals(mapOf("Groceries" to 400.0), d.budgets)
        assertEquals(listOf("Groceries", "Dining", "Shopping", "Pets"), d.categories)
        assertTrue(row("app-1")!!.hasReceipt)

        // A second import does nothing, even with different data.
        assertEquals(0, repo.importLegacy(legacy.copy(expenses = listOf(CoreExpense("app-9", day, "X", "Other", 1.0)))))
        assertEquals(4, data().expenses.size)
    }

    @Test
    fun importKeepsExpensesAddedBefore() = runTest {
        repo.save(SaveRequest(clientId = "client-0001", date = "2026-12-01", merchant = "Cafe", category = "Dining", amount = 4.0))
        repo.importLegacy(legacy)
        assertEquals(5, data().expenses.size)
        assertEquals("manual", row("manual-client-0001")!!.source)
    }

    @Test
    fun withoutImportTheDefaultCategoriesApply() = runTest {
        assertEquals(DEFAULT_CATEGORIES, data().categories)
        val e = runCatching {
            repo.save(SaveRequest(clientId = "client-0002", date = "2026-12-01", merchant = "Vet", category = "Pets", amount = 30.0))
        }.exceptionOrNull()
        assertTrue(e is java.io.IOException && e.message!!.startsWith("category must be one of"))
    }

    @Test
    fun addEditAndDelete() = runTest {
        repo.importLegacy(legacy)
        assertEquals("Added", repo.save(SaveRequest(clientId = "client-0003", date = "2026-12-01", merchant = "Vet", category = "pets", amount = 30.0)))
        assertEquals("Pets", row("manual-client-0003")!!.category)

        val msg = repo.save(SaveRequest(fileId = "app-1", date = day.toString(), merchant = "Corner Grocer", category = "Groceries", amount = 55.0))
        assertEquals("Saved:\nAmount: $50.00 → $55.00", msg)
        assertEquals(55.0, row("app-1")!!.amount, 0.0)
        assertEquals("app", row("app-1")!!.source)

        assertEquals("Deleted, with its 1 split row", repo.delete("app-2"))
        assertNull(row("app-2"))
        assertNull(row("app-2~shopping"))
    }

    @Test
    fun refusedChangesWriteNothing() = runTest {
        repo.importLegacy(legacy)
        val before = data().expenses
        val e = runCatching {
            repo.save(SaveRequest(fileId = "app-1", date = "2027-01-01", merchant = "", category = "Groceries", amount = 1.0))
        }.exceptionOrNull()
        assertTrue(e is java.io.IOException && e.message!!.contains("date can't be in the future"))
        assertTrue(runCatching { repo.delete("app-2~shopping") }.exceptionOrNull() is java.io.IOException)
        assertEquals(before, data().expenses)
    }

    private val items = listOf(
        SplitItem("Bread", 10.0, Tax.NONE, "Groceries"),
        SplitItem("Mug", 10.0, Tax.HST, "Shopping"),
    )

    @Test
    fun splitWritesRowsAndItemsTogether() = runTest {
        repo.importLegacy(legacy)
        repo.storeReadItems("app-1", items.map { it.copy(category = "Groceries") }, subtotal = 20.0, tax = 1.3, total = 21.3)

        val read = repo.receiptItems("app-1")!!
        assertEquals(50.0, read.total, 0.0)
        assertTrue(read.split.isEmpty())

        assertEquals("Split saved:\nGroceries $38.70\nShopping $11.30", repo.saveSplit("app-1", items))
        assertEquals(38.7, row("app-1")!!.amount, 0.001)
        assertEquals(11.3, row("app-1~shopping")!!.amount, 0.001)
        assertEquals(50.0, data().expenses.filter { it.baseFileId == "app-1" }.sumOf { it.amount }, 0.001)

        val after = repo.receiptItems("app-1")!!
        assertEquals(listOf("Groceries", "Shopping"), after.items.map { it.category })
        assertEquals(listOf("Shopping" to 11.3), after.split)

        // Moving every item back removes the split row.
        assertEquals("Split removed: the whole receipt is back in Groceries", repo.saveSplit("app-1", items.map { it.copy(category = "Groceries") }))
        assertNull(row("app-1~shopping"))
        assertEquals(50.0, row("app-1")!!.amount, 0.001)
    }

    @Test
    fun aForeignReceiptIsSplitByShareInItsOwnCurrency() = runTest {
        repo.save(SaveRequest(clientId = "yen-ramen-1", date = "2026-12-01", merchant = "Ramen Shop", category = "Dining", amount = 2200.0, currency = "JPY"))
        val id = data().expenses.single { it.merchant == "Ramen Shop" }.fileId
        val yen = listOf(SplitItem("Ramen", 1100.0, null, "Dining"), SplitItem("Umbrella", 900.0, null, "Shopping"))
        repo.storeReadItems(id, yen.map { it.copy(category = "Dining") }, subtotal = 2000.0, tax = 200.0, total = 2200.0)
        val read = repo.receiptItems(id)!!
        assertEquals("JPY", read.currency)
        assertEquals("CAD", read.home)
        assertTrue(read.foreign)

        assertEquals("Split saved:\nDining ¥1,210\nShopping ¥990", repo.saveSplit(id, yen))
        assertEquals(1210.0, row(id)!!.amount, 0.0)
        assertEquals(990.0, row("$id~shopping")!!.amount, 0.0)
        assertEquals("JPY", row("$id~shopping")!!.currency)
    }

    @Test
    fun deletingAReceiptDropsItsStoredItems() = runTest {
        repo.importLegacy(legacy)
        repo.storeReadItems("app-1", items, subtotal = null, tax = null, total = null)
        assertTrue(repo.hasItems("app-1"))
        repo.delete("app-1")
        assertFalse(repo.hasItems("app-1"))
        assertTrue(db.dao().receiptItems("app-1").isEmpty())
    }
}
