package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.buildinprogresstech.expenses.core.BudgetLine
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Database upgrades, checked against the schema files in app/schemas. Each new version adds a Migration in
 * AppDatabase.MIGRATIONS, and a test here that fills the old version with made-up rows and checks they survive.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class MigrationTest {
    private val name = "migration-test.db"
    private val latest = 7

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    /** The entities match the committed schema of the current version (a schema change without a version bump fails). */
    @Test
    fun currentSchemaMatchesItsFile() {
        helper.createDatabase(name, latest).close()
        helper.runMigrationsAndValidate(name, latest, true, *AppDatabase.MIGRATIONS).close()
    }

    /** Every older version upgrades to the current one, and Room opens the result. */
    @Test
    fun everyVersionUpgradesToTheLatest() {
        for (from in 1 until latest) {
            val file = "from-$from.db"
            helper.createDatabase(file, from).close()
            helper.runMigrationsAndValidate(file, latest, true, *AppDatabase.MIGRATIONS).close()
        }
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        try {
            assertEquals("bump latest here with each new database version", latest, db.openHelper.writableDatabase.version)
        } finally {
            db.close()
        }
    }

    /** Version 1 to 2 adds kept_receipts; every row already there stays, and nothing starts out kept. */
    @Test
    fun version1To2KeepsEveryRow() {
        helper.createDatabase(name, 1).use { db ->
            db.execSQL("INSERT INTO expenses VALUES ('app-1','2026-11-20','Corner Grocer','Groceries',12.5,'CAD','Visa','','','app',1)")
            db.execSQL("INSERT INTO expenses VALUES ('app-1~shopping','2026-11-20','Corner Grocer','Shopping',3.0,'CAD','Visa','','','app',1)")
            db.execSQL("INSERT INTO categories VALUES ('Groceries', 0)")
            db.execSQL("INSERT INTO meta VALUES ('setting.currency', 'CAD')")
        }
        helper.runMigrationsAndValidate(name, 2, true, *AppDatabase.MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM expenses").use { it.moveToFirst(); assertEquals(2, it.getInt(0)) }
            db.query("SELECT COUNT(*) FROM kept_receipts").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        }
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java, name)
            .addMigrations(*AppDatabase.MIGRATIONS).build()
        try {
            runBlocking {
                val dao = room.dao()
                assertEquals(listOf("Groceries"), dao.categories())
                assertEquals("CAD", dao.meta("setting.currency"))
                dao.keep(listOf(KeptReceiptRow("app-1")))
                assertEquals(listOf("app-1"), dao.kept())
            }
        } finally {
            room.close()
        }
    }

    /** Version 2 to 3 adds the home-amount columns (empty for every old row) and the fx_rates cache. */
    @Test
    fun version2To3KeepsEveryRowAndLeavesRatesEmpty() {
        helper.createDatabase(name, 2).use { db ->
            db.execSQL("INSERT INTO expenses VALUES ('app-1','2026-11-20','Corner Grocer','Groceries',12.5,'CAD','Visa','','','app',1)")
            db.execSQL("INSERT INTO expenses VALUES ('app-2','2026-11-21','Ramen Bar','Dining',1500.0,'JPY','Visa','','','app',0)")
            db.execSQL("INSERT INTO kept_receipts VALUES ('app-1')")
        }
        helper.runMigrationsAndValidate(name, 3, true, *AppDatabase.MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM expenses").use { it.moveToFirst(); assertEquals(2, it.getInt(0)) }
            db.query("SELECT homeAmount, homeCurrency, fxRate, fxSource FROM expenses WHERE fileId = 'app-2'").use {
                it.moveToFirst()
                assertEquals(true, it.isNull(0))
                assertEquals(true, it.isNull(1))
                assertEquals(true, it.isNull(2))
                assertEquals("", it.getString(3))
            }
            db.query("SELECT COUNT(*) FROM fx_rates").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
            db.query("SELECT COUNT(*) FROM kept_receipts").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        }
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java, name)
            .addMigrations(*AppDatabase.MIGRATIONS).build()
        try {
            runBlocking {
                val dao = room.dao()
                val jpy = dao.expense("app-2")!!.toCore()
                assertEquals("JPY", jpy.currency)
                assertEquals(null, jpy.homeAmount)
                dao.upsert(listOf(ExpenseRow.of(jpy.copy(homeAmount = 13.8, homeCurrency = "CAD", fxRate = 0.0092, fxSource = "fetched"))))
                assertEquals(13.8, dao.expense("app-2")!!.toCore().homeAmount)
                dao.upsertFxRates(listOf(FxRateRow("2026-11-21", "JPY", "CAD", 0.0092, "frankfurter", "2026-11-22")))
                assertEquals(0.0092, dao.fxRate("2026-11-21", "JPY", "CAD")!!.rate, 0.0)
            }
        } finally {
            room.close()
        }
    }

    /** Version 3 to 4 adds the empty gemini_usage table; counts for the same day and model add up. */
    @Test
    fun version3To4KeepsEveryRowAndAddsUsage() {
        helper.createDatabase(name, 3).use { db ->
            db.execSQL("INSERT INTO expenses VALUES ('app-1','2026-11-20','Corner Grocer','Groceries',12.5,'CAD','Visa','','','app',1,NULL,NULL,NULL,'')")
            db.execSQL("INSERT INTO fx_rates VALUES ('2026-11-21','JPY','CAD',0.0092,'frankfurter','2026-11-22')")
            db.execSQL("INSERT INTO meta VALUES ('setting.currency','CAD')")
        }
        helper.runMigrationsAndValidate(name, 4, true, *AppDatabase.MIGRATIONS).use { db ->
            db.query("SELECT COUNT(*) FROM expenses").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            db.query("SELECT COUNT(*) FROM fx_rates").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            db.query("SELECT COUNT(*) FROM meta").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
            db.query("SELECT COUNT(*) FROM gemini_usage").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        }
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java, name)
            .addMigrations(*AppDatabase.MIGRATIONS).build()
        try {
            runBlocking {
                val dao = room.dao()
                dao.addUsage("2026-12-13", "gemini-3.5-flash", 1, 0, 1200, 300)
                dao.addUsage("2026-12-13", "gemini-3.5-flash", 1, 1, 0, 0)
                dao.addUsage("2026-12-13", "gemini-3.1-flash-lite", 1, 0, 10, 5)
                assertEquals(null, dao.dailyLimitHit("2026-12-13", "gemini-3.5-flash")?.takeIf { it })
                dao.flagDailyLimit("2026-12-13", "gemini-3.5-flash", 20)
                dao.flagDailyLimit("2026-12-14", "gemini-3.5-flash", 0)
                assertEquals(true, dao.dailyLimitHit("2026-12-13", "gemini-3.5-flash"))
                assertEquals(false, dao.dailyLimitHit("2026-12-13", "gemini-3.1-flash-lite"))
                dao.addUsage("2026-12-14", "gemini-3.5-flash", 1, 0, 5, 5) // keeps its flag
                val rows = dao.observeUsageSince("2026-12-13").first().associateBy { it.day to it.model }
                val flash = rows.getValue("2026-12-13" to "gemini-3.5-flash")
                assertEquals(2L, flash.requests)
                assertEquals(1L, flash.limited)
                assertEquals(1200L, flash.promptTokens)
                assertEquals(300L, flash.outputTokens)
                assertEquals(true, flash.dailyLimitHit)
                assertEquals(20L, flash.dailyLimit)
                assertEquals(true, rows.getValue("2026-12-14" to "gemini-3.5-flash").dailyLimitHit)
                dao.deleteUsageBefore("2026-12-14")
                assertEquals(1, dao.observeUsageSince("2026-01-01").first().size)
            }
        } finally {
            room.close()
        }
    }

    /** Version 4 to 5 adds emoji and hint to categories: every category, its order and its name stay, both start empty. */
    @Test
    fun version4To5KeepsCategoriesWithEmptyStyles() {
        helper.createDatabase(name, 4).use { db ->
            db.execSQL("INSERT INTO categories VALUES ('Groceries', 0)")
            db.execSQL("INSERT INTO categories VALUES ('Baby', 1)")
            db.execSQL("INSERT INTO categories VALUES ('Other', 2)")
            db.execSQL("INSERT INTO budgets VALUES ('Groceries', 400.0)")
        }
        helper.runMigrationsAndValidate(name, 5, true, *AppDatabase.MIGRATIONS).use { db ->
            db.query("SELECT name, position, emoji, hint FROM categories ORDER BY position").use {
                val rows = generateSequence { if (it.moveToNext()) listOf(it.getString(0), it.getInt(1).toString(), it.getString(2), it.getString(3)) else null }.toList()
                assertEquals(listOf(listOf("Groceries", "0", "", ""), listOf("Baby", "1", "", ""), listOf("Other", "2", "", "")), rows)
            }
            db.query("SELECT COUNT(*) FROM budgets").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        }
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java, name)
            .addMigrations(*AppDatabase.MIGRATIONS).build()
        try {
            runBlocking {
                val dao = room.dao()
                assertEquals(listOf("Groceries", "Baby", "Other"), dao.categories())
                dao.updateCategoryStyle("Baby", "👶", "diapers")
                assertEquals(CategoryRow("Baby", 1, "👶", "diapers"), dao.categoryRows()[1])
            }
        } finally {
            room.close()
        }
    }

    /** Version 5 to 6 adds groups and periods: budgets stay monthly, categories ungrouped, groups empty. */
    @Test
    fun version5To6KeepsBudgetsMonthlyAndCategoriesUngrouped() {
        helper.createDatabase(name, 5).use { db ->
            db.execSQL("INSERT INTO categories (name, position, emoji, hint) VALUES ('Groceries', 0, '🛒', 'food')")
            db.execSQL("INSERT INTO categories (name, position, emoji, hint) VALUES ('Baby', 1, '', '')")
            db.execSQL("INSERT INTO categories (name, position, emoji, hint) VALUES ('Other', 2, '', '')")
            db.execSQL("INSERT INTO budgets (category, amount) VALUES ('Groceries', 400.0)")
        }
        helper.runMigrationsAndValidate(name, 6, true, *AppDatabase.MIGRATIONS).use { db ->
            db.query("SELECT category, amount, period FROM budgets").use {
                it.moveToFirst()
                assertEquals(listOf("Groceries", "400.0", "monthly"), listOf(it.getString(0), it.getDouble(1).toString(), it.getString(2)))
            }
            db.query("SELECT name, position, emoji, budgetGroup FROM categories ORDER BY position").use {
                val rows = generateSequence {
                    if (it.moveToNext()) listOf(it.getString(0), it.getInt(1).toString(), it.getString(2), it.getString(3)) else null
                }.toList()
                assertEquals(
                    listOf(listOf("Groceries", "0", "🛒", ""), listOf("Baby", "1", "", ""), listOf("Other", "2", "", "")),
                    rows,
                )
            }
            db.query("SELECT COUNT(*) FROM budget_groups").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        }
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java, name)
            .addMigrations(*AppDatabase.MIGRATIONS).build()
        try {
            runBlocking {
                val dao = room.dao()
                assertEquals(BudgetRow("Groceries", 400.0, "monthly"), dao.budgets().single())
                dao.updateCategoryGroup("Baby", "Needs")
                val rows = dao.categoryRows()
                assertEquals(listOf("Groceries", "Baby", "Other"), rows.map { it.name })
                assertEquals("Needs", rows[1].budgetGroup)
                assertEquals("🛒", rows[0].emoji)
                assertEquals("Needs", dao.observeCategories().first().single { it.name == "Baby" }.budgetGroup)

                assertEquals(emptyList<BudgetGroupRow>(), dao.budgetGroups())
                dao.replaceBudgetGroups(listOf(BudgetGroupRow("Wants", 5), BudgetGroupRow("Needs", 9)))
                assertEquals(listOf(BudgetGroupRow("Wants", 0), BudgetGroupRow("Needs", 1)), dao.budgetGroups())
                assertEquals(listOf("Wants", "Needs"), dao.observeBudgetGroups().first().map { it.name })

                dao.setMeta(MetaRow("budget.income", "5200.0"))
                assertEquals("5200.0", dao.meta("budget.income"))
                dao.deleteMeta("budget.income")
                assertEquals(null, dao.meta("budget.income"))
            }
        } finally {
            room.close()
        }
    }

    /** Version 6 to 7 adds budget_lines: budgets, categories and meta stay, lines start empty, defaults apply. */
    @Test
    fun version6To7KeepsBudgetsAndStartsWithoutLines() {
        helper.createDatabase(name, 6).use { db ->
            db.execSQL("INSERT INTO categories (name, position, emoji, hint, budgetGroup) VALUES ('Groceries',0,'🛒','','Needs'),('Travel',1,'','','Wants')")
            db.execSQL("INSERT INTO budgets (category, amount, period) VALUES ('Groceries',400.0,'monthly'),('Travel',3200.0,'yearly')")
            db.execSQL("INSERT INTO meta VALUES ('budget.income','5200.0')")
        }
        helper.runMigrationsAndValidate(name, 7, true, *AppDatabase.MIGRATIONS).use { db ->
            db.query("SELECT category, amount, period FROM budgets ORDER BY category").use {
                val rows = generateSequence {
                    if (it.moveToNext()) listOf(it.getString(0), it.getDouble(1).toString(), it.getString(2)) else null
                }.toList()
                assertEquals(listOf(listOf("Groceries", "400.0", "monthly"), listOf("Travel", "3200.0", "yearly")), rows)
            }
            db.query("SELECT name, position, emoji, hint, budgetGroup FROM categories ORDER BY position").use {
                val rows = generateSequence {
                    if (it.moveToNext()) {
                        listOf(it.getString(0), it.getInt(1).toString(), it.getString(2), it.getString(3), it.getString(4))
                    } else {
                        null
                    }
                }.toList()
                assertEquals(listOf(listOf("Groceries", "0", "🛒", "", "Needs"), listOf("Travel", "1", "", "", "Wants")), rows)
            }
            db.query("SELECT key, value FROM meta").use {
                it.moveToFirst()
                assertEquals(listOf("budget.income", "5200.0"), listOf(it.getString(0), it.getString(1)))
            }
            db.query("SELECT COUNT(*) FROM budget_lines").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }

            db.execSQL("INSERT INTO budget_lines (id, category, name, amount, position) VALUES ('l-1','Groceries','Weekly shop',600.0,0)")
            db.query("SELECT period, kind, removedFrom FROM budget_lines WHERE id = 'l-1'").use {
                it.moveToFirst()
                assertEquals(listOf("monthly", "line", ""), listOf(it.getString(0), it.getString(1), it.getString(2)))
            }
            db.execSQL("DELETE FROM budget_lines WHERE id = 'l-1'")
        }
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java, name)
            .addMigrations(*AppDatabase.MIGRATIONS).build()
        try {
            runBlocking {
                val dao = room.dao()
                dao.replaceBudgetLines(listOf(BudgetLineRow("l-2", "Travel", "Big trip", 3200.0, "yearly", "line", 0)))
                assertEquals(
                    BudgetLine("l-2", "Travel", "Big trip", 3200.0, BudgetPeriod.YEARLY),
                    dao.budgetLines().single().toCore(),
                )
                assertEquals(1, dao.observeBudgetLines().first().size)
                assertEquals(
                    listOf(BudgetRow("Groceries", 400.0, "monthly"), BudgetRow("Travel", 3200.0, "yearly")),
                    dao.budgets(),
                )
            }
        } finally {
            room.close()
        }
    }

    /** Rows written with plain SQL at version 1 read back through Room. */
    @Test
    fun version1RowsReadBack() {
        helper.createDatabase(name, 1).use { db ->
            db.execSQL(
                "INSERT INTO expenses VALUES ('app-1','2026-11-20','Corner Grocer','Groceries',12.5,'CAD','Visa','','','app',1)",
            )
            db.execSQL("INSERT INTO budgets VALUES ('Groceries', 400.0)")
            db.execSQL("INSERT INTO receipt_reads VALUES ('app-1', 11.06, 1.44, 12.5)")
            db.execSQL("INSERT INTO receipt_items VALUES ('app-1', 0, 'Mug', 'MUG 12OZ', 11.06, 'hst', 'Groceries')")
        }
        val room = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java, name)
            .addMigrations(*AppDatabase.MIGRATIONS).build()
        try {
            runBlocking {
                val dao = room.dao()
                val e = dao.expenses().single().toCore()
                assertEquals("Corner Grocer", e.merchant)
                assertEquals(true, e.hasReceipt)
                assertEquals(1.44, dao.receiptRead("app-1")!!.tax!!, 0.0)
                assertEquals("MUG 12OZ", dao.receiptItems("app-1").single().readName)
            }
        } finally {
            room.close()
        }
    }
}
