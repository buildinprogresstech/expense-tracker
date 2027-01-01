package io.github.buildinprogresstech.expenses

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.Backup
import io.github.buildinprogresstech.expenses.core.BackupBudget
import io.github.buildinprogresstech.expenses.core.BackupBudgetLine
import io.github.buildinprogresstech.expenses.core.BackupExpense
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.DEFAULT_BUDGET_GROUPS
import io.github.buildinprogresstech.expenses.core.DEFAULT_CATEGORIES
import io.github.buildinprogresstech.expenses.core.GroupEdit
import io.github.buildinprogresstech.expenses.core.LineEdit
import io.github.buildinprogresstech.expenses.core.META_INCOME
import io.github.buildinprogresstech.expenses.core.categoryGroups as coreCategoryGroups
import io.github.buildinprogresstech.expenses.core.CategoryEdit
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.SplitItem
import io.github.buildinprogresstech.expenses.core.Tax
import io.github.buildinprogresstech.expenses.core.backupFileName
import io.github.buildinprogresstech.expenses.core.decodeBackup
import io.github.buildinprogresstech.expenses.core.encodeBackup
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/** In-memory stand-in for the Drive folder; can be told to fail. */
class FakeTarget : BackupTarget {
    val files = linkedMapOf<String, ByteArray>()
    var failUpload = false
    var failDelete = false
    var failList = false
    var signInNeeded = false
    /** When set, uploads and downloads wait for it, to let tests overlap two runs. */
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    var inFlight = 0
    var maxInFlight = 0

    private suspend fun <T> tracked(block: suspend () -> T): T {
        inFlight++; maxInFlight = maxOf(maxInFlight, inFlight)
        try { gate?.await(); return block() } finally { inFlight-- }
    }

    override suspend fun list(): List<String> { if (failList) throw IOException("offline"); return files.keys.toList() }
    override suspend fun upload(name: String, bytes: ByteArray) = tracked { if (signInNeeded) throw DriveSignInNeeded("Google Drive needs you to sign in again"); if (failUpload) throw IOException("Drive is full"); files[name] = bytes }
    var downloads = 0
    override suspend fun download(name: String): ByteArray = tracked { downloads++; files[name] ?: throw IOException("no such file: $name") }
    override suspend fun delete(name: String) { if (failDelete) throw IOException("offline"); files.remove(name) }
}

/** Backup and restore against real in-memory databases, with made-up data only. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BackupTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val dbs = mutableListOf<AppDatabase>()
    private val today = LocalDate.of(2026, 12, 3)
    private val day = LocalDate.of(2026, 11, 20)
    private var now = Instant.parse("2026-12-04T03:00:00Z")
    private lateinit var phone: ExpenseRepo
    private val drive = FakeTarget()

    private fun newRepo(): ExpenseRepo {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        dbs += db
        return ExpenseRepo(db) { today }
    }

    private fun runner(repo: ExpenseRepo, target: BackupTarget? = drive) = BackupRunner(repo, { target }, { now })

    @Before
    fun setUp() {
        phone = newRepo()
    }

    @After
    fun tearDown() = dbs.forEach { it.close() }

    /** A phone with something in every table: old receipts, a split receipt with items, edited categories, settings. */
    private suspend fun fill(repo: ExpenseRepo) {
        repo.addRead(CoreExpense("drive-1", day, "Hardware Barn", "Home Improvement", 120.0, paymentMethod = "Visa", description = "shelves", source = "drive", hasReceipt = true))
        repo.addRead(CoreExpense("manual-old", day.minusDays(40), "Old Row", "Dining", 9.5, source = "manual"))
        repo.saveBudgets(mapOf("Groceries" to "400", "Dining" to "150.25"))
        repo.saveSettings(AppSettings(regionId = "BC", currency = "CAD"))
        repo.editCategories(CategoryEdit.Add("Pets"))
        repo.markSetUp()
        repo.addRead(CoreExpense("app-1", day, "Corner Grocer", "Groceries", 50.0, source = "app", hasReceipt = true))
        val items = listOf(
            SplitItem("Organic bananas", 3.49, Tax.NONE, "Groceries", readName = "ORG BNNA"),
            SplitItem("Dog treats", 10.0, Tax.HST, "Groceries"),
            SplitItem("Bread", 32.0, null, "Groceries"),
        )
        repo.storeReadItems("app-1", items, subtotal = 45.49, tax = 1.2, total = 50.0)
        repo.saveSplit("app-1", listOf(items[0], items[1].copy(category = "Pets"), items[2].copy(tax = Tax.NONE)))
        repo.save(SaveRequest(clientId = "client-0001", date = "2026-12-01", merchant = "Cafe", category = "Dining", amount = -4.0, currency = "USD"))
        repo.setMeta(BackupRunner.LAST_OK_AT, "2026-12-01T03:00:00Z")
        repo.setMeta("legacy_imported_at", "2026-12-05T12:00:00Z")   // left by the n8n import on a real phone
        repo.setKept(listOf("app-1", "drive-1"), keep = true)
    }

    @Test
    fun aBackupRestoredOnANewPhoneGivesBackEverything() = runTest {
        fill(phone)
        val before = phone.snapshot(now)
        assertTrue(before.expenses.size >= 4 && before.receipts.single().items.size == 3)

        val newPhone = newRepo()
        newPhone.restore(decodeBackup(encodeBackup(before)).getOrThrow())
        assertEquals(before, newPhone.snapshot(now))

        // And the app sees it the same way.
        assertEquals(phone.data.first(), newPhone.data.first())
        assertEquals(phone.settings(), newPhone.settings())
        assertEquals(phone.receiptItems("app-1"), newPhone.receiptItems("app-1"))
        assertTrue(newPhone.isSetUp())
        assertEquals("2026-12-05T12:00:00Z", newPhone.meta("legacy_imported_at"))   // stays after a restore
        assertEquals(setOf("app-1", "drive-1"), newPhone.kept())
    }

    @Test
    fun foreignAmountsKeepTheirHomeAmountAndWhereItCameFrom() = runTest {
        fill(phone)
        val fetched = io.github.buildinprogresstech.expenses.core.applyRate(
            CoreExpense("app-yen", day, "Ramen Shop", "Dining", 2200.0, "JPY", source = "app"), "CAD", 0.0092, io.github.buildinprogresstech.expenses.core.FX_FETCHED,
        )
        phone.addRead(fetched)
        phone.save(SaveRequest(clientId = "client-pho1", date = "2026-12-01", merchant = "Pho Place", category = "Dining", amount = 98_765.0, currency = "VND", homeAmount = 5.5))
        phone.save(SaveRequest(clientId = "client-wait", date = "2026-12-01", merchant = "Tea", category = "Dining", amount = 500.0, currency = "THB", homeAmount = null))

        val newPhone = newRepo()
        newPhone.restore(decodeBackup(encodeBackup(phone.snapshot(now))).getOrThrow())
        val rows = newPhone.data.first().expenses.associateBy { it.merchant }
        assertEquals(phone.data.first().expenses.associateBy { it.merchant }, rows)
        assertEquals(io.github.buildinprogresstech.expenses.core.FX_FETCHED, rows.getValue("Ramen Shop").fxSource)
        assertEquals(io.github.buildinprogresstech.expenses.core.FX_MANUAL, rows.getValue("Pho Place").fxSource)
        assertEquals(5.5, rows.getValue("Pho Place").homeAmount!!, 0.0)
    }

    @Test
    fun aVersion1BackupsForeignRowWaitsForARateAfterARestore() = runTest {
        val old = Backup(
            version = 1,
            createdAt = "2026-12-04T03:15:00Z",
            expenses = listOf(BackupExpense("app-1", "2026-11-30", "Ramen", "Dining", 1500.0, "JPY")),
            categories = listOf("Dining"),
        )
        val newPhone = newRepo()
        newPhone.restore(decodeBackup(encodeBackup(old)).getOrThrow())
        assertEquals(1, newPhone.waitingForRate.first())
    }

    @Test
    fun backupBookkeepingIsNotInTheBackupAndSurvivesARestore() = runTest {
        fill(phone)
        val b = phone.snapshot(now)
        assertFalse(b.meta.keys.any { it.startsWith("backup.") })

        val newPhone = newRepo()
        newPhone.setMeta(BackupRunner.LAST_OK_AT, "2026-12-03T03:00:00Z")
        newPhone.restore(b)
        assertEquals("2026-12-03T03:00:00Z", newPhone.meta(BackupRunner.LAST_OK_AT))
    }

    @Test
    fun aRestoreReplacesWhatWasOnThePhone() = runTest {
        fill(phone)
        val b = phone.snapshot(now)
        val newPhone = newRepo()
        newPhone.addRead(CoreExpense("app-9", today, "Stray Shop", "Other", 1.0, source = "app", hasReceipt = true))
        newPhone.storeReadItems("app-9", listOf(SplitItem("Thing", 1.0, Tax.NONE, "Other")), null, null, null)
        newPhone.saveSettings(AppSettings(currency = "EUR"))
        newPhone.setKept(listOf("app-9"), keep = true)
        newPhone.saveIncome("999")
        newPhone.restore(b)
        assertEquals(setOf("app-1", "drive-1"), newPhone.kept())
        assertNull(newPhone.expense("app-9"))
        assertNull(newPhone.receiptItems("app-9"))
        assertEquals("CAD", newPhone.settings().currency)
        assertNull(newPhone.data.first().income)
    }

    @Test
    fun aBadBackupChangesNothing() = runTest {
        fill(phone)
        val before = phone.snapshot(now)
        val bad = Backup(createdAt = now.toString(), expenses = listOf(
            BackupExpense("x", "2026-01-01", "M", "Other", 1.0, "CAD"), BackupExpense("x", "2026-01-02", "M", "Other", 2.0, "CAD"),
        ))
        val e = runCatching { phone.restore(bad) }.exceptionOrNull()
        assertTrue(e is IOException && e.message!!.contains("expenses listed twice: x"))
        assertEquals(before, phone.snapshot(now))
    }

    @Test
    fun anEmptyPhoneBacksUpAndRestoresToo() = runTest {
        val b = phone.snapshot(now)
        assertEquals(Backup(createdAt = now.toString()), b)
        val other = newRepo()
        fill(other)
        fillPlan(other)
        other.restore(b)
        assertEquals(b, other.snapshot(now))
        assertFalse(other.isSetUp())
        assertEquals(DEFAULT_BUDGET_GROUPS, other.data.first().groups)
        assertNull(other.data.first().income)
        assertTrue(other.data.first().budgetPlans.values.all { it.period == BudgetPeriod.MONTHLY })
    }

    // --- budget plan in backups (v4) ---

    private suspend fun fillPlan(repo: ExpenseRepo) {
        if ("Pets" !in repo.categoryList()) repo.editCategories(CategoryEdit.Add("Pets"))
        repo.editGroups(GroupEdit.Add("Fun"))
        repo.editGroups(GroupEdit.Rename("Wants", "Extras"))
        repo.setCategoryGroup("Dining", "Fun")
        repo.saveBudgetPlans(mapOf("Pets" to "2400"), mapOf("Pets" to BudgetPeriod.YEARLY))
        repo.saveIncome("5,200")
    }

    @Test
    fun budgetPlanSurvivesARestore() = runTest {
        fill(phone)
        fillPlan(phone)
        val b = phone.snapshot(now)
        assertEquals(5, b.version)
        assertEquals("yearly", b.budgets.single { it.category == "Pets" }.period)
        assertTrue(b.categoryGroups.isNotEmpty())
        assertTrue(b.categoryGroups.none { it.group.isEmpty() })
        assertEquals("5200.0", b.meta[META_INCOME])

        val newPhone = newRepo()
        newPhone.restore(decodeBackup(encodeBackup(b)).getOrThrow())
        assertEquals(b, newPhone.snapshot(now))
        assertEquals(phone.data.first(), newPhone.data.first())

        val d = newPhone.data.first()
        assertEquals(listOf("Needs", "Extras", "Savings", "Fun"), d.groups)
        assertEquals("Fun", d.categoryGroups.getValue("Dining"))
        assertEquals(BudgetPlan(2400.0, BudgetPeriod.YEARLY), d.budgetPlans.getValue("Pets"))
        assertEquals(200.0, d.budgets.getValue("Pets"), 0.0)
        assertEquals(5200.0, d.income)
    }

    @Test
    fun aVersion3BackupGivesDefaultGroupsAndMonthlyBudgets() = runTest {
        fill(phone)
        fillPlan(phone)
        val v3 = Backup(
            version = 3,
            createdAt = "2026-12-04T03:15:00Z",
            budgets = listOf(BackupBudget("Groceries", 400.0)),
            categories = listOf("Groceries", "Dining", "Other"),
        )
        phone.restore(decodeBackup(encodeBackup(v3)).getOrThrow())
        val d = phone.data.first()
        assertEquals(DEFAULT_BUDGET_GROUPS, d.groups)
        assertEquals(BudgetPlan(400.0, BudgetPeriod.MONTHLY), d.budgetPlans.getValue("Groceries"))
        assertTrue(d.budgetPlans.values.all { it.period == BudgetPeriod.MONTHLY })
        assertEquals(coreCategoryGroups(d.categories, emptyMap(), DEFAULT_BUDGET_GROUPS), d.categoryGroups)
        assertNull(d.income)
        val snap = phone.snapshot(now)
        assertTrue(snap.budgetGroups.isEmpty())
        assertTrue(snap.categoryGroups.isEmpty())
    }

    // --- budget lines in backups (v5) ---

    private suspend fun fillLines(repo: ExpenseRepo) {
        // fill gave Utilities no budget (region BC, so Hydro), making four starter lines u-0..u-3.
        repo.editLines(LineEdit.Split("Utilities", List(5) { "u-$it" }))
        repo.saveBudgetPlans(emptyMap(), emptyMap(), mapOf("u-0" to "120", "u-1" to "90", "u-2" to "40", "u-3" to "160"), emptyMap())

        // fill gave Travel no budget: t-0 is Big trip (yearly) and t-1 Weekend trips (monthly): 3200 + 80 * 12 = 4160.
        repo.editLines(LineEdit.Split("Travel", listOf("t-0", "t-1")))
        repo.saveBudgetPlans(emptyMap(), emptyMap(), mapOf("t-0" to "3200", "t-1" to "80"), emptyMap())

        // fill gave Groceries a 400 budget: g-0 is "Budget so far" (400), and setting 350 adds an Adjustment of -50.
        repo.editLines(LineEdit.Split("Groceries", List(3) { "g-$it" }))
        repo.applyBudgetChanges(mapOf("Groceries" to 350.0))

        repo.editLines(LineEdit.Split("Health", List(3) { "h-$it" }))
        repo.saveBudgetPlans(emptyMap(), emptyMap(), mapOf("h-0" to "40", "h-1" to "30"), emptyMap())
        repo.editCategories(CategoryEdit.Remove("Health"))
    }

    @Test
    fun budgetLinesSurviveARestoreOnANewPhone() = runTest {
        fill(phone)
        fillLines(phone)
        val b = phone.snapshot(now)
        assertEquals(5, b.version)
        assertTrue(b.budgetLines.any { it.kind == "adjustment" })
        assertTrue(b.budgetLines.any { it.category.isEmpty() && it.removedFrom == "Health" })
        assertFalse(b.budgetLines.any { it.category == "Health" })

        val newPhone = newRepo()
        newPhone.restore(decodeBackup(encodeBackup(b)).getOrThrow())
        assertEquals(b, newPhone.snapshot(now))
        assertEquals(phone.data.first(), newPhone.data.first())

        val plans = newPhone.data.first().budgetPlans
        assertEquals(BudgetPlan(410.0, BudgetPeriod.MONTHLY), plans["Utilities"])
        assertEquals(BudgetPlan(4160.0, BudgetPeriod.YEARLY), plans["Travel"])
        assertEquals(BudgetPlan(350.0, BudgetPeriod.MONTHLY), plans["Groceries"])
    }

    @Test
    fun aVersion4BackupRestoredOnAPhoneWithLinesClearsThem() = runTest {
        fill(phone)
        fillLines(phone)
        assertTrue(phone.snapshot(now).budgetLines.isNotEmpty())

        val v4 = Backup(
            version = 4,
            createdAt = now.toString(),
            budgets = listOf(BackupBudget("Utilities", 300.0)),
            categories = DEFAULT_CATEGORIES,
        )
        phone.restore(decodeBackup(encodeBackup(v4)).getOrThrow())
        assertTrue(phone.data.first().budgetLines.isEmpty())
        assertEquals(BudgetPlan(300.0, BudgetPeriod.MONTHLY), phone.data.first().budgetPlans["Utilities"])
        assertTrue(phone.snapshot(now).budgetLines.isEmpty())
    }

    @Test
    fun restoreUsesTheLinesTotalOverTheStoredBudgetAndListedSpelling() = runTest {
        val b = Backup(
            version = 5,
            createdAt = now.toString(),
            budgets = listOf(BackupBudget("Utilities", 999.0), BackupBudget("Other", 50.0)),
            categories = listOf("Utilities", "Other"),
            budgetLines = listOf(
                BackupBudgetLine("l-1", "Utilities", "Hydro", 120.0, position = 0),
                BackupBudgetLine("l-2", "utilities", "Water", 40.0, position = 1),
            ),
        )
        phone.restore(b)
        val d = phone.data.first()
        assertEquals(BudgetPlan(160.0, BudgetPeriod.MONTHLY), d.budgetPlans["Utilities"])
        assertEquals(BudgetPlan(50.0, BudgetPeriod.MONTHLY), d.budgetPlans["Other"])
        assertEquals(2, d.budgetLines.size)
        assertTrue(d.budgetLines.all { it.category == "Utilities" })
    }

    @Test
    fun restoreOfALineWhoseTotalIsZeroDropsTheBudgetButKeepsTheLine() = runTest {
        val b = Backup(
            version = 5,
            createdAt = now.toString(),
            budgets = listOf(BackupBudget("Utilities", 200.0)),
            categories = listOf("Utilities", "Other"),
            budgetLines = listOf(BackupBudgetLine("l-0", "Utilities", "Hydro", 0.0)),
        )
        phone.restore(b)
        assertFalse("Utilities" in phone.data.first().budgetPlans)
        assertEquals(1, phone.data.first().budgetLines.size)
    }

    @Test
    fun restoreWithAnEmptyCategoryListKeepsDefaultCategoryLinesAssigned() = runTest {
        val b = Backup(
            version = 5,
            createdAt = now.toString(),
            categories = emptyList(),
            budgetLines = listOf(BackupBudgetLine("l-1", "Utilities", "Hydro", 120.0)),
        )
        phone.restore(b)
        val d = phone.data.first()
        assertEquals("Utilities", d.budgetLines.single().category)
        assertEquals(BudgetPlan(120.0, BudgetPeriod.MONTHLY), d.budgetPlans["Utilities"])
    }

    @Test
    fun aBackupWithDuplicateLineIdsChangesNothing() = runTest {
        fill(phone)
        fillLines(phone)
        val before = phone.snapshot(now)
        val bad = before.copy(budgetLines = before.budgetLines + before.budgetLines.first().copy(name = "Another"))
        val e = runCatching { phone.restore(bad) }.exceptionOrNull()
        assertTrue(e is IOException && e.message!!.contains("budget lines listed twice"))
        assertEquals(before, phone.snapshot(now))
    }

    // --- the runner and the Drive folder ---

    @Test
    fun eachRunUploadsOneFileAndKeepsTheSevenNewest() = runTest {
        fill(phone)
        drive.files["notes.txt"] = "mine".toByteArray()
        val r = runner(phone)
        val names = (1..9).map {
            val out = r.backUp() as BackupOutcome.Done
            now += Duration.ofDays(1)
            out.name
        }
        assertEquals(names.takeLast(7).toSet() + "notes.txt", drive.files.keys)
        val status = r.status()
        assertEquals(names.last(), status.lastName)
        assertEquals(now - Duration.ofDays(1), status.lastOkAt)
        assertNull(status.lastError)
    }

    @Test
    fun whatIsUploadedRestoresOnAnotherPhone() = runTest {
        fill(phone)
        val name = (runner(phone).backUp() as BackupOutcome.Done).name
        assertEquals(backupFileName(now), name)

        val newPhone = newRepo()
        val r = runner(newPhone)
        val (newest, summary) = r.newest()!!
        assertEquals(name, newest)
        assertEquals(phone.snapshot(now).expenses.size, summary.expenses)
        r.restore(newest)
        assertEquals(phone.snapshot(now), newPhone.snapshot(now))
    }

    @Test
    fun restoringTheBackupJustLookedAtDownloadsItOnlyOnce() = runTest {
        fill(phone)
        runner(phone).backUp()
        val r = runner(newRepo())
        val (name, _) = r.newest()!!
        r.restore(name)
        assertEquals(1, drive.downloads)
        r.restore(name)   // the look is used up: a second restore reads the file again
        assertEquals(2, drive.downloads)
    }

    @Test
    fun restoringADifferentBackupThanTheOneLookedAtDownloadsIt() = runTest {
        fill(phone)
        runner(phone).backUp()
        val r = runner(newRepo())
        r.newest()
        r.restore(backupFileName(now))
        assertEquals(1, drive.downloads)  // same name as the newest: reused
        r.newest()
        now = now.plusSeconds(3600); runner(phone).backUp()
        r.restore(backupFileName(now))    // not the one looked at: downloaded
        assertEquals(3, drive.downloads)
    }

    @Test
    fun aBackupLookedAtIsForgottenWhenDisconnectedOrWhenTheNextLookFindsNone() = runTest {
        fill(phone)
        runner(phone).backUp()
        val r = runner(newRepo())
        val (name, _) = r.newest()!!
        r.forgetLooked()
        r.restore(name)
        assertEquals(2, drive.downloads)
        r.newest()
        drive.files.clear()
        assertNull(r.newest())
        runCatching { r.restore(name) }   // gone from Drive: read again, not served from memory
        assertEquals(4, drive.downloads)
    }

    @Test
    fun aFailedUploadIsRecordedAndDeletesNothing() = runTest {
        fill(phone)
        val r = runner(phone)
        r.backUp()
        val kept = drive.files.keys.toSet()
        drive.failUpload = true
        now += Duration.ofDays(1)
        val e = runCatching { r.backUp() }.exceptionOrNull()
        assertTrue(e is IOException)
        assertEquals(kept, drive.files.keys)
        val status = r.status()
        assertEquals("Drive is full", status.lastError)
        assertEquals(now, status.lastErrorAt)

        drive.failUpload = false
        r.backUp()
        assertNull(r.status().lastError)
    }

    @Test
    fun oldBackupsThatCantBeDeletedDontFailTheBackup() = runTest {
        fill(phone)
        val r = runner(phone)
        repeat(7) { r.backUp(); now += Duration.ofDays(1) }
        drive.failDelete = true
        val out = r.backUp() as BackupOutcome.Done
        assertEquals(1, out.notDeleted.size)
        assertEquals(8, drive.files.size)
        drive.failDelete = false
        drive.failList = true
        now += Duration.ofDays(1)
        assertTrue(r.backUp() is BackupOutcome.Done)
        drive.failList = false
        now += Duration.ofDays(1)
        r.backUp()
        assertEquals(7, drive.files.size)
    }

    @Test
    fun aDamagedFileInDriveIsRefusedAndTheDataStays() = runTest {
        fill(phone)
        val before = phone.snapshot(now)
        drive.files[backupFileName(now)] = "garbage".toByteArray()
        val r = runner(phone)
        val e = runCatching { r.restore(backupFileName(now)) }.exceptionOrNull()
        assertEquals("This isn't a backup file from this app", e?.message)
        assertEquals(before, phone.snapshot(now))
    }

    @Test
    fun withoutDriveNothingHappens() = runTest {
        fill(phone)
        val r = runner(phone, target = null)
        assertEquals(BackupOutcome.NotSetUp, r.backUp())
        assertNull(r.newest())
        assertNull(r.status().lastError)
    }

    @Test
    fun aPhoneThatIsntSetUpUploadsNothingAndKeepsTheRealBackups() = runTest {
        fill(phone)
        val drive = FakeTarget()
        runner(phone, drive).backUp()
        val real = drive.files.keys.single()

        val fresh = newRepo()                       // a new phone, connected to the same Drive before restoring
        assertEquals(BackupOutcome.PhoneEmpty, runner(fresh, drive).backUp())
        assertEquals(listOf(real), drive.files.keys.toList())
        assertEquals(real, runner(fresh, drive).newest()?.first)
        assertNull(fresh.meta(BackupRunner.LAST_ERROR))
    }

    // --- the daily job ---

    @Test
    fun theJobRetriesNetworkTroubleAFewTimesThenWaitsForTomorrow() = runTest {
        fill(phone)
        val r = runner(phone)
        assertEquals(ListenableWorker.Result.success(), runBackup(r, 0))
        drive.failUpload = true
        (0 until BackupWorker.MAX_TRIES - 1).forEach { assertEquals(ListenableWorker.Result.retry(), runBackup(r, it)) }
        assertEquals(ListenableWorker.Result.failure(), runBackup(r, BackupWorker.MAX_TRIES - 1))
        assertEquals(ListenableWorker.Result.success(), runBackup(runner(phone, target = null), 0))
    }

    @Test
    fun theJobDoesNotRetryWhenTheUserMustSignInAgain() = runTest {
        fill(phone)
        drive.signInNeeded = true
        assertEquals(ListenableWorker.Result.failure(), runBackup(runner(phone), 0))
    }

    // --- signing in again ---

    @Test
    fun aFailedSignInIsRememberedUntilALaterBackupWorks() = runTest {
        fill(phone)
        drive.signInNeeded = true
        try { runner(phone).backUp(); org.junit.Assert.fail() } catch (e: DriveSignInNeeded) {}
        assertTrue(runner(phone).status().needsSignIn)
        // an ordinary network failure doesn't ask for a sign-in
        val other = newRepo(); fill(other)
        drive.signInNeeded = false; drive.failUpload = true
        try { runner(other).backUp(); org.junit.Assert.fail() } catch (e: IOException) {}
        assertFalse(runner(other).status().needsSignIn)

        drive.failUpload = false
        now = now.plusSeconds(60)
        runner(phone).backUp()
        assertFalse(runner(phone).status().needsSignIn)
    }

    @Test
    fun aLateFailureFromAnOlderAttemptDoesNotHideANewerSuccess() = runTest {
        fill(phone)
        val started = now
        now = now.plusSeconds(60)
        runner(phone).backUp()                      // the newer attempt worked
        phone.setMeta(BackupRunner.NEEDS_SIGN_IN_AT, started.toString())   // the older one reports its failure afterwards
        assertFalse(runner(phone).status().needsSignIn)
    }

    @Test
    fun disconnectingForgetsTheOldProblem() = runTest {
        fill(phone)
        drive.signInNeeded = true
        try { runner(phone).backUp() } catch (e: IOException) {}
        runner(phone).clearProblems()
        val s = runner(phone).status()
        assertFalse(s.needsSignIn); assertNull(s.lastError); assertNull(s.lastErrorAt)
    }

    @Test
    fun restoreAndBackUpTakeTurns() = runTest {
        fill(phone)
        val r = runner(phone)
        r.backUp()
        val name = drive.files.keys.single()
        drive.gate = kotlinx.coroutines.CompletableDeferred()
        val both = listOf(async { r.restore(name) }, async { r.backUp() })
        // Let the second one get as far as it can (real time: the database runs on its own threads), then release both.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { kotlinx.coroutines.delay(300) }
        drive.gate!!.complete(Unit)
        both.awaitAll()
        assertEquals(1, drive.maxInFlight)
    }

    @Test
    fun aSignInRefusalIsNotRetriedEvenWhenWrapped() = runTest {
        val wrapped = object : BackupTarget {
            override suspend fun list() = emptyList<String>()
            override suspend fun upload(name: String, bytes: ByteArray) { throw IOException("upload failed", DriveSignInNeeded("sign in")) }
            override suspend fun download(name: String) = ByteArray(0)
            override suspend fun delete(name: String) {}
        }
        fill(phone)
        assertEquals(ListenableWorker.Result.failure(), runBackup(runner(phone, wrapped), 0))
    }

    @Test
    fun theJobIsScheduledOnceADayWithANetwork() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        BackupWorker.schedule(context)
        BackupWorker.schedule(context)
        val infos = WorkManager.getInstance(context).getWorkInfosForUniqueWork(BackupWorker.NAME).get()
        val info = infos.single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(Duration.ofDays(1).toMillis(), info.periodicityInfo!!.repeatIntervalMillis)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        assertTrue(info.constraints.requiresBatteryNotLow())

        BackupWorker.cancel(context)
        val after = WorkManager.getInstance(context).getWorkInfosForUniqueWork(BackupWorker.NAME).get()
        assertTrue(after.all { it.state == WorkInfo.State.CANCELLED })
    }
}
