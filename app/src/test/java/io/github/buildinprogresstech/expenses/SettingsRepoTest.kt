package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.BackupCategoryStyle
import io.github.buildinprogresstech.expenses.core.CategoryEdit
import io.github.buildinprogresstech.expenses.core.CategoryStyle
import io.github.buildinprogresstech.expenses.core.DEFAULT_CATEGORIES
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.SplitItem
import io.github.buildinprogresstech.expenses.core.Tax
import io.github.buildinprogresstech.expenses.core.TaxRegions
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

/** Settings, categories and first-run state in the database, and how they change saving and splitting. Made-up data. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SettingsRepoTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: ExpenseRepo

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = ExpenseRepo(db) { LocalDate.of(2026, 12, 3) }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun settingsAreStoredAndFollowed() = runTest {
        assertEquals(AppSettings(), repo.settings())
        repo.saveSettings(AppSettings(regionId = "BC", currency = "usd"))
        assertEquals(AppSettings(regionId = "BC", currency = "USD"), repo.settings())
        assertEquals("USD", repo.settings.first().currency)
    }

    @Test
    fun badSettingsAreRefusedAndNothingChanges() = runTest {
        val e = runCatching { repo.saveSettings(AppSettings(currency = "dollars")) }.exceptionOrNull()
        assertTrue(e is IOException && e.message!!.startsWith("Currency must be"))
        assertEquals(AppSettings(), repo.settings())
    }

    @Test
    fun aNewExpenseGetsTheUsersCurrency() = runTest {
        repo.saveSettings(AppSettings(currency = "EUR"))
        repo.save(SaveRequest(clientId = "client-0001", date = "2026-12-01", merchant = "Cafe", category = "Dining", amount = 4.0))
        assertEquals("EUR", repo.data.first().expenses.single().currency)
    }

    @Test
    fun aSplitUsesTheRegionsRates() = runTest {
        repo.saveSettings(AppSettings(regionId = "BC"))
        repo.addRead(CoreExpense("app-1", LocalDate.of(2026, 11, 30), "Corner Store", "Groceries", 162.0, source = "app", hasReceipt = true))
        val items = listOf(SplitItem("Lamp", 100.0, Tax.HST, "Groceries"), SplitItem("Bread", 50.0, Tax.NONE, "Groceries"))
        repo.storeReadItems("app-1", items, subtotal = 150.0, tax = null, total = 162.0)
        val msg = repo.saveSplit("app-1", listOf(items[0].copy(category = "Shopping"), items[1]))
        assertEquals("Split saved:\nGroceries \$50.00\nShopping \$112.00", msg)
    }

    @Test
    fun categoriesAreEditedAndExpensesKeepTheirs() = runTest {
        repo.addRead(CoreExpense("app-1", LocalDate.of(2026, 11, 30), "Pet Shop", "Entertainment", 20.0, source = "app", hasReceipt = true))
        assertEquals(DEFAULT_CATEGORIES, repo.categoryList())
        repo.editCategories(CategoryEdit.Add("Pets"))
        repo.editCategories(CategoryEdit.Remove("Entertainment"))
        val cats = repo.categoryList()
        assertEquals("Pets", cats[cats.size - 2])
        assertEquals("Other", cats.last())
        assertFalse("Entertainment" in cats)
        assertEquals(cats, repo.data.first().categories)
        assertEquals("Entertainment", repo.expense("app-1")!!.category)

        val e = runCatching { repo.editCategories(CategoryEdit.Add("pets")) }.exceptionOrNull()
        assertEquals("pets is already a category", e?.message)
    }

    @Test
    fun aCategoryStyleSurvivesAddMoveAndIsGoneAfterRemove() = runTest {
        repo.editCategories(CategoryEdit.Add("Baby"))          // the list was still the defaults: it is stored first
        repo.styleCategory("baby", "👶", "diapers, formula")
        repo.styleCategory("Groceries", "🍕", null)
        assertEquals(CategoryStyle("👶", "diapers, formula"), repo.data.first().categoryStyles["baby"])
        assertEquals(mapOf("Baby" to "diapers, formula"), repo.categoryHints())

        repo.editCategories(CategoryEdit.Add("Pets"))
        repo.editCategories(CategoryEdit.Move("Baby", -1))
        repo.editCategories(CategoryEdit.Move("Groceries", +1))
        val styles = repo.data.first().categoryStyles
        assertEquals(CategoryStyle("👶", "diapers, formula"), styles["baby"])
        assertEquals(CategoryStyle("🍕", ""), styles["groceries"])

        repo.editCategories(CategoryEdit.Remove("Baby"))
        assertEquals(null, repo.data.first().categoryStyles["baby"])
        repo.editCategories(CategoryEdit.Add("Baby"))
        assertEquals(null, repo.data.first().categoryStyles["baby"])
        assertEquals(emptyMap<String, String>(), repo.categoryHints())
    }

    @Test
    fun aBadStyleIsRefusedAndNothingChanges() = runTest {
        val msgs = listOf(
            runCatching { repo.styleCategory("Groceries", "🦄", null) }.exceptionOrNull()?.message,
            runCatching { repo.styleCategory("Groceries", null, "a\nb") }.exceptionOrNull()?.message,
            runCatching { repo.styleCategory("Nope", "🍕", null) }.exceptionOrNull()?.message,
        )
        assertEquals(listOf("Pick an emoji from the list", "The hint must be a single line", "There's no category called \"Nope\""), msgs)
        assertEquals(emptyMap<String, CategoryStyle>(), repo.data.first().categoryStyles)
    }

    @Test
    fun stylesGoThroughABackupAndAnOldBackupClearsThem() = runTest {
        repo.styleCategory("Dining", "🍕", "restaurants, takeout")
        val backup = repo.snapshot(java.time.Instant.parse("2026-12-04T03:15:00Z"))
        assertEquals(listOf(BackupCategoryStyle("Dining", "🍕", "restaurants, takeout")), backup.categoryStyles)

        repo.styleCategory("Dining", "", "")
        repo.restore(backup)
        assertEquals(CategoryStyle("🍕", "restaurants, takeout"), repo.data.first().categoryStyles["dining"])

        repo.restore(backup.copy(version = 2, categoryStyles = emptyList()))
        assertEquals(emptyMap<String, CategoryStyle>(), repo.data.first().categoryStyles)
    }

    @Test
    fun setupIsRememberedOnce() = runTest {
        assertFalse(repo.isSetUp())
        repo.markSetUp()
        assertTrue(repo.isSetUp())
        assertEquals(TaxRegions.ONTARIO, repo.settings().region)
    }
}
