package io.github.buildinprogresstech.expenses

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.buildinprogresstech.expenses.core.SplitItem
import io.github.buildinprogresstech.expenses.core.Tax
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/**
 * The on-device database. Every schema change bumps [version], gets a Migration in [MIGRATIONS], a new schema file
 * in app/schemas (exported by the build, committed) and a test in MigrationTest.
 */
@Database(
    version = 3,
    exportSchema = true,
    entities = [
        ExpenseRow::class, BudgetRow::class, CategoryRow::class, ReceiptReadRow::class, ReceiptItemRow::class, MetaRow::class,
        KeptReceiptRow::class, FxRateRow::class,
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): ExpenseDao

    companion object {
        const val NAME = "expenses.db"

        /** Add each Migration(n, n + 1) here. */
        val MIGRATIONS = arrayOf<androidx.room.migration.Migration>(
            // 2: receipt photos the user keeps from the clean-up.
            object : androidx.room.migration.Migration(1, 2) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `kept_receipts` (`stem` TEXT NOT NULL, PRIMARY KEY(`stem`))")
                }
            },
            // 3: foreign expenses' home amounts, and a cache of fetched exchange rates.
            object : androidx.room.migration.Migration(2, 3) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE `expenses` ADD COLUMN `homeAmount` REAL")
                    db.execSQL("ALTER TABLE `expenses` ADD COLUMN `homeCurrency` TEXT")
                    db.execSQL("ALTER TABLE `expenses` ADD COLUMN `fxRate` REAL")
                    db.execSQL("ALTER TABLE `expenses` ADD COLUMN `fxSource` TEXT NOT NULL DEFAULT ''")
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `fx_rates` (`date` TEXT NOT NULL, `base` TEXT NOT NULL, `quote` TEXT NOT NULL, " +
                            "`rate` REAL NOT NULL, `source` TEXT NOT NULL, `fetchedAt` TEXT NOT NULL, PRIMARY KEY(`date`, `base`, `quote`))",
                    )
                }
            },
        )

        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}

/** One expense. date is ISO yyyy-MM-dd; amount is signed (negative = refund). */
@Entity(tableName = "expenses", indices = [Index("date")])
data class ExpenseRow(
    @PrimaryKey val fileId: String,
    val date: String,
    val merchant: String,
    val category: String,
    val amount: Double,
    val currency: String,
    val paymentMethod: String,
    val description: String,
    val sourceFile: String,
    val source: String,
    val hasReceipt: Boolean,
    /** What the amount counts as in [homeCurrency]; null while waiting for a rate (see :core's Fx.kt). */
    val homeAmount: Double? = null,
    val homeCurrency: String? = null,
    val fxRate: Double? = null,
    @ColumnInfo(defaultValue = "''") val fxSource: String = "",
) {
    fun toCore() = CoreExpense(
        fileId, LocalDate.parse(date), merchant, category, amount, currency, paymentMethod, description, sourceFile, source, hasReceipt,
        homeAmount, homeCurrency, fxRate, fxSource,
    )

    companion object {
        fun of(e: CoreExpense) = ExpenseRow(
            e.fileId, e.date.toString(), e.merchant, e.category, e.amount, e.currency, e.paymentMethod, e.description,
            e.sourceFile, e.source, e.hasReceipt, e.homeAmount, e.homeCurrency, e.fxRate, e.fxSource,
        )
    }
}

/** Monthly budget of one category. */
@Entity(tableName = "budgets")
data class BudgetRow(@PrimaryKey val category: String, val amount: Double)

/** The category list, in the order the app shows it. */
@Entity(tableName = "categories")
data class CategoryRow(@PrimaryKey val name: String, val position: Int)

/** The totals printed on a receipt whose line items were read. Null = not read. */
@Entity(tableName = "receipt_reads")
data class ReceiptReadRow(@PrimaryKey val fileId: String, val subtotal: Double?, val tax: Double?, val total: Double?)

/** One line item of a read receipt, as the user last left it in the split screen. tax: hst, gst, none or null. */
@Entity(
    tableName = "receipt_items",
    primaryKeys = ["fileId", "position"],
    foreignKeys = [ForeignKey(entity = ReceiptReadRow::class, parentColumns = ["fileId"], childColumns = ["fileId"], onDelete = ForeignKey.CASCADE)],
)
data class ReceiptItemRow(
    val fileId: String,
    val position: Int,
    val name: String,
    val readName: String,
    val price: Double,
    val tax: String?,
    val category: String,
) {
    fun toCore() = SplitItem(name = name, price = price, tax = Tax.of(tax), category = category, readName = readName)
}

/** A receipt photo the user keeps from the clean-up, by its file name's stem (:core's receiptStem). */
@Entity(tableName = "kept_receipts")
data class KeptReceiptRow(@PrimaryKey val stem: String)

/**
 * A fetched exchange rate: 1 [base] = [rate] [quote] on [date]. A cache only (not backed up; rates can be fetched again).
 * source "unsupported" means the service has no such currency; its rate is 0 and must never be used, and
 * [fetchedAt] (ISO date) lets the worker try again later.
 */
@Entity(tableName = "fx_rates", primaryKeys = ["date", "base", "quote"])
data class FxRateRow(val date: String, val base: String, val quote: String, val rate: Double, val source: String, val fetchedAt: String)

/** Small key/value facts about the database itself, e.g. when the old data was imported. */
@Entity(tableName = "meta")
data class MetaRow(@PrimaryKey val key: String, val value: String)

@Dao
abstract class ExpenseDao {
    @Query("SELECT * FROM expenses ORDER BY date DESC, fileId")
    abstract fun observeExpenses(): Flow<List<ExpenseRow>>

    @Query("SELECT * FROM expenses")
    abstract suspend fun expenses(): List<ExpenseRow>

    @Query("SELECT * FROM expenses WHERE fileId = :fileId")
    abstract suspend fun expense(fileId: String): ExpenseRow?

    @Upsert
    abstract suspend fun upsert(rows: List<ExpenseRow>)

    /** Rows whose fileId is already stored are left as they are (their rowid comes back as -1). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertNew(rows: List<ExpenseRow>): List<Long>

    @Query("DELETE FROM expenses WHERE fileId IN (:ids)")
    abstract suspend fun deleteExpenses(ids: List<String>)

    @Query("SELECT * FROM budgets")
    abstract fun observeBudgets(): Flow<List<BudgetRow>>

    @Upsert
    abstract suspend fun upsertBudgets(rows: List<BudgetRow>)

    @Query("SELECT * FROM categories ORDER BY position")
    abstract fun observeCategories(): Flow<List<CategoryRow>>

    @Query("SELECT name FROM categories ORDER BY position")
    abstract suspend fun categories(): List<String>

    @Query("DELETE FROM categories")
    abstract suspend fun clearCategories()

    @Insert
    abstract suspend fun insertCategories(rows: List<CategoryRow>)

    @Transaction
    open suspend fun replaceCategories(names: List<String>) {
        clearCategories()
        insertCategories(names.mapIndexed { i, n -> CategoryRow(n, i) })
    }

    @Query("SELECT * FROM receipt_reads WHERE fileId = :fileId")
    abstract suspend fun receiptRead(fileId: String): ReceiptReadRow?

    @Query("SELECT * FROM receipt_items WHERE fileId = :fileId ORDER BY position")
    abstract suspend fun receiptItems(fileId: String): List<ReceiptItemRow>

    @Upsert
    abstract suspend fun upsertReceiptRead(row: ReceiptReadRow)

    @Query("DELETE FROM receipt_items WHERE fileId = :fileId")
    abstract suspend fun clearReceiptItems(fileId: String)

    @Insert
    abstract suspend fun insertReceiptItems(rows: List<ReceiptItemRow>)

    @Query("DELETE FROM receipt_reads WHERE fileId IN (:ids)")
    abstract suspend fun deleteReceiptReads(ids: List<String>)

    /** Stores a receipt's line items (replacing any before) and, when given, its printed totals. */
    @Transaction
    open suspend fun saveReceiptItems(fileId: String, items: List<SplitItem>, read: ReceiptReadRow? = null) {
        upsertReceiptRead(read ?: receiptRead(fileId) ?: ReceiptReadRow(fileId, null, null, null))
        clearReceiptItems(fileId)
        insertReceiptItems(items.mapIndexed { i, it -> ReceiptItemRow(fileId, i, it.name, it.readName, it.price, it.tax?.key, it.category) })
    }

    @Query("SELECT value FROM meta WHERE `key` = :key")
    abstract suspend fun meta(key: String): String?

    @Query("SELECT * FROM meta")
    abstract fun observeMeta(): Flow<List<MetaRow>>

    @Query("SELECT * FROM meta")
    abstract suspend fun allMeta(): List<MetaRow>

    @Upsert
    abstract suspend fun setMetas(rows: List<MetaRow>)

    @Upsert
    abstract suspend fun setMeta(row: MetaRow)

    // --- whole tables, for backup and restore ---

    @Query("SELECT * FROM budgets ORDER BY category")
    abstract suspend fun budgets(): List<BudgetRow>

    @Query("SELECT * FROM receipt_reads ORDER BY fileId")
    abstract suspend fun allReceiptReads(): List<ReceiptReadRow>

    @Query("SELECT * FROM receipt_items ORDER BY fileId, position")
    abstract suspend fun allReceiptItems(): List<ReceiptItemRow>

    @Query("DELETE FROM expenses")
    abstract suspend fun clearExpenses()

    @Query("DELETE FROM budgets")
    abstract suspend fun clearBudgets()

    @Query("DELETE FROM budgets WHERE category IN (:categories)")
    abstract suspend fun deleteBudgets(categories: List<String>)

    /** Also removes every receipt_items row (foreign key, cascade). */
    @Query("DELETE FROM receipt_reads")
    abstract suspend fun clearReceiptReads()

    @Query("DELETE FROM meta WHERE `key` LIKE :pattern AND `key` NOT IN (:keep)")
    abstract suspend fun deleteMetaLikeExcept(pattern: String, keep: List<String>)

    @Query("DELETE FROM meta WHERE `key` NOT LIKE 'backup.%'")
    abstract suspend fun clearMetaExceptBackup()

    @Insert
    abstract suspend fun insertReceiptReads(rows: List<ReceiptReadRow>)

    // --- receipt photos kept from the clean-up ---

    @Query("SELECT stem FROM kept_receipts ORDER BY stem")
    abstract fun observeKept(): Flow<List<String>>

    @Query("SELECT stem FROM kept_receipts ORDER BY stem")
    abstract suspend fun kept(): List<String>

    @Upsert
    abstract suspend fun keep(rows: List<KeptReceiptRow>)

    @Query("DELETE FROM kept_receipts WHERE stem IN (:stems)")
    abstract suspend fun unkeep(stems: List<String>)

    @Query("DELETE FROM kept_receipts")
    abstract suspend fun clearKept()

    // --- exchange-rate cache ---

    @Query("SELECT * FROM fx_rates WHERE date = :date AND base = :base AND quote = :quote")
    abstract suspend fun fxRate(date: String, base: String, quote: String): FxRateRow?

    @Upsert
    abstract suspend fun upsertFxRates(rows: List<FxRateRow>)

    @Query("DELETE FROM fx_rates")
    abstract suspend fun clearFxRates()
}
