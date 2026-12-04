package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
    private val latest = 1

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
