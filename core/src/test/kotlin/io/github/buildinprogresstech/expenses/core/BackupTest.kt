package io.github.buildinprogresstech.expenses.core

import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupTest {
    private val sample = Backup(
        createdAt = "2026-12-04T03:15:00Z",
        expenses = listOf(
            BackupExpense("app-1", "2026-11-30", "Corner Grocer", "Groceries", 38.70, "CAD", "Visa", "weekly shop", "", "app", true),
            BackupExpense("app-1~shopping", "2026-11-30", "Corner Grocer", "Shopping", 11.30, "CAD", source = "app"),
            BackupExpense("manual-7", "2026-11-02", "Bookshop", "Shopping", -12.5, "USD"),
        ),
        budgets = listOf(BackupBudget("Groceries", 600.0), BackupBudget("Dining", 0.1 + 0.2)),
        categories = listOf("Groceries", "Shopping", "Pets", "Other"),
        receipts = listOf(
            BackupReceipt("app-1", 44.25, 5.75, 50.0, listOf(
                BackupItem("Organic bananas", "ORG BNNA", 3.49, "none", "Groceries"),
                BackupItem("Tape", "TAPE 2PK", 10.0, null, "Shopping"),
            )),
            BackupReceipt("app-2"),
        ),
        meta = mapOf(AppSettings.KEY_REGION to "BC", "setup_done_at" to "2026-12-01T10:00:00Z"),
        keptReceipts = listOf("app-1"),
    )

    private fun gz(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    private fun error(bytes: ByteArray) = decodeBackup(bytes).exceptionOrNull()?.message

    @Test
    fun `a backup comes back exactly as it was written`() {
        assertEquals(sample, decodeBackup(encodeBackup(sample)).getOrThrow())
        // Amounts survive to the last bit, nulls stay null.
        val back = decodeBackup(encodeBackup(sample)).getOrThrow()
        assertEquals(0.1 + 0.2, back.budgets[1].amount)
        assertNull(back.receipts[0].items[1].tax)
        assertNull(back.receipts[1].total)
    }

    @Test
    fun `expenses and items convert to and from the core types unchanged`() {
        val e = Expense("app-9", LocalDate.of(2026, 1, 31), "Cafe", "Dining", 4.5, "EUR", "Cash", "latte", "IMG_1.jpg", "app", true)
        assertEquals(e, BackupExpense.of(e).toExpense())
        val i = SplitItem("Diapers", 24.99, Tax.GST, "Baby", readName = "DIAPR SZ3")
        assertEquals(i, BackupItem.of(i).toSplitItem())
    }

    @Test
    fun `fields an older app doesn't know are ignored, missing optional ones get defaults`() {
        val text = """{"format":"$BACKUP_FORMAT","version":1,"createdAt":"2026-12-04T03:15:00Z","somethingNew":[1,2],
            "expenses":[{"fileId":"a","date":"2026-01-01","merchant":"M","category":"Other","amount":1.0,"currency":"CAD","extra":true}]}"""
        val b = decodeBackup(gz(text)).getOrThrow()
        assertEquals(1, b.expenses.size)
        assertEquals(false, b.expenses[0].hasReceipt)
        assertEquals(emptyList(), b.categories)
    }

    @Test
    fun `other files and damaged ones are refused with a readable reason`() {
        assertEquals("This isn't a backup file from this app", error("not gzip at all".toByteArray()))
        assertEquals("This isn't a backup file from this app", error(gz("""{"format":"photos","version":1,"createdAt":"2026-12-04T03:15:00Z"}""")))
        assertEquals("The backup file is damaged and can't be read", error(gz("{\"format\":")))
        assertEquals("The backup file is damaged and can't be read", error(encodeBackup(sample).copyOf(40)))
    }

    @Test
    fun `a backup from a newer app is refused`() {
        val msg = error(encodeBackup(sample.copy(version = BACKUP_VERSION + 1)))
        assertEquals("This backup was made by a newer version of the app. Update the app, then restore it.", msg)
    }

    @Test
    fun `contents are checked before anything is restored`() {
        val bad = sample.copy(
            createdAt = "yesterday",
            expenses = sample.expenses + sample.expenses[0].copy(date = "2026-13-01") + BackupExpense("", "2026-01-01", "M", "Other", Double.NaN, "CAD"),
            categories = sample.categories + "pets",
            keptReceipts = listOf("app-1", "app-1"),
        )
        val problems = checkBackup(bad)
        assertTrue("no valid creation time" in problems, problems.toString())
        assertTrue("app-1 has no valid date" in problems, problems.toString())
        assertTrue("an expense has no id" in problems && " has no valid amount" in problems, problems.toString())
        assertTrue("expenses listed twice: app-1" in problems, problems.toString())
        assertTrue("categories listed twice: pets" in problems, problems.toString())
        assertTrue("kept receipts listed twice: app-1" in problems, problems.toString())
        // NaN can't be written to JSON at all, so a file can only carry the other problems.
        val badFile = bad.copy(expenses = bad.expenses.dropLast(1))
        assertTrue(error(encodeBackup(badFile))!!.startsWith("The backup file is damaged: "))
        assertEquals(emptyList(), checkBackup(sample))
    }

    @Test
    fun `backup bookkeeping in meta stays on the phone`() {
        assertTrue(isBackedUpMeta(AppSettings.KEY_CURRENCY))
        assertTrue(isBackedUpMeta("legacy_imported_at"))
        assertTrue(!isBackedUpMeta("backup.last_ok_at"))
    }

    @Test
    fun `the summary tells what a restore brings back`() {
        val s = sample.summary()
        assertEquals(BackupSummary(Instant.parse("2026-12-04T03:15:00Z"), 3, LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 2)), s)
    }

    // --- file names and keeping the newest ---

    @Test
    fun `file names carry the time and read back`() {
        val t = Instant.parse("2026-12-04T03:15:09.123Z")
        assertEquals("expenses-backup-2026-12-04T031509Z.json.gz", backupFileName(t))
        assertEquals(Instant.parse("2026-12-04T03:15:09Z"), backupTime(backupFileName(t)))
        assertNull(backupTime("expenses-backup-2026-12-04T031509Z.json"))
        assertNull(backupTime("notes.txt"))
        assertNull(backupTime("expenses-backup-2026-13-04T031509Z.json.gz"))
    }

    private fun day(d: Int) = backupFileName(Instant.parse("2026-12-%02dT03:00:00Z".format(d)))

    @Test
    fun `the seven newest are kept, whatever order the folder lists them in`() {
        val names = (1..10).map(::day).shuffled(kotlin.random.Random(4))
        assertEquals(setOf(day(1), day(2), day(3)), backupsToDelete(names).toSet())
        assertEquals(emptyList(), backupsToDelete((1..7).map(::day)))
        assertEquals(day(10), newestBackup(names))
    }

    @Test
    fun `the backup just made is kept even when the clock ran backwards`() {
        val names = (2..8).map(::day) + day(1)   // day(1) was just uploaded, with a clock that's a week behind
        assertEquals(listOf(day(2)), backupsToDelete(names, justMade = day(1)))
        assertEquals(listOf(day(1)), backupsToDelete(names))
    }

    @Test
    fun `files that aren't backups are never deleted`() {
        val names = (1..8).map(::day) + listOf("notes.txt", "expenses-backup-old.json.gz", "receipt.jpg")
        assertEquals(listOf(day(1)), backupsToDelete(names))
        assertNull(newestBackup(listOf("notes.txt")))
        assertEquals(listOf(day(1), day(2)).toSet(), backupsToDelete((1..3).map(::day), keep = 1).toSet())
    }

    @Test
    fun `a phone that isn't set up is not backed up`() {
        assertEquals(false, shouldBackUp(setUp = false))
        assertEquals(true, shouldBackUp(setUp = true))
    }

    @Test
    fun `a Drive token only counts when it includes the permission asked for`() {
        val drive = "https://www.googleapis.com/auth/drive.file"
        assertEquals(true, grantsScope(listOf("email", drive), drive))
        assertEquals(false, grantsScope(listOf("email"), drive))
        assertEquals(false, grantsScope(emptyList(), drive))
        assertEquals(false, grantsScope(null, drive))
    }
}
