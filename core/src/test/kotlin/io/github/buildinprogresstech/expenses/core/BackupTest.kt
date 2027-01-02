package io.github.buildinprogresstech.expenses.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.GZIPInputStream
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
            BackupExpense("app-3", "2026-11-20", "Ramen Shop", "Dining", 2200.0, "JPY", homeAmount = 20.24, homeCurrency = "CAD", fxRate = 0.0092, fxSource = FX_FETCHED),
            BackupExpense("app-4", "2026-11-21", "Pho Place", "Dining", 98765.0, "VND", homeAmount = 5.5, homeCurrency = "CAD", fxRate = 5.5 / 98765, fxSource = FX_MANUAL),
        ),
        budgets = listOf(BackupBudget("Groceries", 600.0), BackupBudget("Dining", 0.1 + 0.2)),
        categories = listOf("Groceries", "Shopping", "Pets", "Other"),
        categoryStyles = listOf(BackupCategoryStyle("Pets", "🐶", "food, vet, grooming"), BackupCategoryStyle("Shopping", emoji = "🎁")),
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
    fun `readAtMost allows up to max and stops reading once over it`() {
        assertEquals(2, readAtMost(ByteArrayInputStream(byteArrayOf(1, 2)), 5)?.size)          // under
        assertEquals(listOf<Byte>(1, 2), readAtMost(ByteArrayInputStream(byteArrayOf(1, 2)), 2)?.toList()) // exactly at
        assertNull(readAtMost(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 2))                    // over
        var reads = 0
        val endless = object : InputStream() {
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                reads++
                return len
            }
        }
        assertNull(readAtMost(endless, 100 * 1024))
        assertTrue(reads <= 3, "stopped after $reads chunk reads")
    }

    @Test
    fun `a backup larger than maxJson is refused as too large, not damaged`() {
        val bytes = encodeBackup(sample)
        val uncompressed = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }.size
        assertTrue(uncompressed > 100)
        assertEquals(BACKUP_TOO_LARGE, decodeBackup(bytes, maxJson = 100).exceptionOrNull()?.message)
        assertEquals(sample, decodeBackup(bytes).getOrThrow())
        assertEquals(sample, decodeBackup(bytes, maxJson = uncompressed).getOrThrow())
        assertEquals(BACKUP_TOO_LARGE, decodeBackup(bytes, maxJson = uncompressed - 1).exceptionOrNull()?.message)
    }

    @Test
    fun `the listing seed backup fixture decodes with its sample expenses and budgets`() {
        val bytes = javaClass.getResourceAsStream("/backup-v5-seed.json.gz")!!.readBytes()
        val b = decodeBackup(bytes).getOrThrow()
        assertEquals(12, b.expenses.size)
        assertEquals(5, b.budgets.size)
        assertEquals(BackupBudget("Home Improvement", 1200.0, "yearly"), b.budgets.single { it.category == "Home Improvement" })
        assertEquals("5200.0", b.meta["budget.income"])
        assertTrue(!b.meta["setup_done_at"].isNullOrBlank())
    }

    @Test
    fun `expenses and items convert to and from the core types unchanged`() {
        val e = Expense("app-9", LocalDate.of(2026, 1, 31), "Cafe", "Dining", 4.5, "EUR", "Cash", "latte", "IMG_1.jpg", "app", true)
        assertEquals(e, BackupExpense.of(e).toExpense())
        val fx = applyRate(Expense("app-8", LocalDate.of(2026, 1, 31), "Ramen", "Dining", 1500.0, "JPY"), "CAD", 0.0092, FX_FETCHED)
        assertEquals(fx, BackupExpense.of(fx).toExpense())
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
    fun `a version 1 backup, without the home amounts, still restores`() {
        val text = """{"format":"$BACKUP_FORMAT","version":1,"createdAt":"2026-12-04T03:15:00Z",
            "expenses":[{"fileId":"app-1","date":"2026-11-30","merchant":"Ramen","category":"Dining","amount":1500.0,"currency":"JPY"}]}"""
        val b = decodeBackup(gz(text)).getOrThrow()
        val e = b.expenses.single().toExpense()
        assertTrue(e.homeAmount == null && e.homeCurrency == null && e.fxRate == null && e.fxSource == "")
    }

    @Test
    fun `a version 2 backup without styles restores with no styles`() {
        val text = """{"format":"$BACKUP_FORMAT","version":2,"createdAt":"2026-12-04T03:15:00Z","categories":["Groceries","Other"]}"""
        val b = decodeBackup(gz(text)).getOrThrow()
        assertEquals(emptyList(), b.categoryStyles)
        assertEquals(emptyMap(), b.restorableStyles())
    }

    @Test
    fun `styles for categories that aren't listed or no longer valid never block a restore`() {
        val b = sample.copy(categoryStyles = listOf(
            BackupCategoryStyle("pets", "🐶", "  vet  "),       // spelled differently: listed spelling wins, hint trimmed
            BackupCategoryStyle("Gone", "🎁", "x"),               // not listed: dropped
            BackupCategoryStyle("Shopping", "🦄", "a".repeat(MAX_CATEGORY_HINT_LENGTH + 1)), // both invalid: dropped entirely
            BackupCategoryStyle("Other", "🎁", "line\nbreak"),    // hint blanked, emoji kept
        ))
        assertEquals(emptyList(), checkBackup(b))
        assertEquals(
            mapOf("Pets" to CategoryStyle("🐶", "vet"), "Other" to CategoryStyle("🎁", "")),
            decodeBackup(encodeBackup(b)).getOrThrow().restorableStyles(),
        )
    }

    @Test
    fun `a style listed twice is refused`() {
        val b = sample.copy(categoryStyles = listOf(BackupCategoryStyle("Pets", "🐶"), BackupCategoryStyle("pets", "🐱")))
        assertTrue("category styles listed twice: pets" in checkBackup(b))
    }

    @Test
    fun `an impossible home amount or rate is refused`() {
        val ok = sample.expenses.last()
        assertTrue(checkBackup(sample.copy(expenses = listOf(ok.copy(fxRate = 0.0)))).isNotEmpty())
        assertTrue(checkBackup(sample.copy(expenses = listOf(ok.copy(fxRate = -1.0)))).isNotEmpty())
        assertTrue(checkBackup(sample.copy(expenses = listOf(ok.copy(homeAmount = Double.POSITIVE_INFINITY)))).isNotEmpty())
        assertEquals(emptyList(), checkBackup(sample.copy(expenses = listOf(ok))))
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
        assertTrue(!isBackedUpMeta("backup.needs_sign_in_at"))
    }

    @Test
    fun `the summary tells what a restore brings back`() {
        val s = sample.summary()
        assertEquals(BackupSummary(Instant.parse("2026-12-04T03:15:00Z"), 5, LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 2)), s)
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

    @Test
    fun `save to file names use the date and are not Drive backup names`() {
        val name = backupSaveName(LocalDate.of(2027, 1, 1))
        assertEquals("sumslip-backup-2027-01-01.json.gz", name)
        assertNull(backupTime(name))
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

    // --- version 4: budget groups, category groups and budget periods ---

    @Test
    fun `a v4 backup round trips groups, category groups and periods`() {
        val b = sample.copy(
            version = 4,
            categories = sample.categories + "Insurance",
            budgets = listOf(BackupBudget("Groceries", 400.0), BackupBudget("Insurance", 2400.0, "yearly")),
            budgetGroups = listOf("Essentials", "Fun"),
            categoryGroups = listOf(BackupCategoryGroup("Groceries", "Essentials"), BackupCategoryGroup("Insurance", "Essentials")),
        )
        val back = decodeBackup(encodeBackup(b)).getOrThrow()
        assertEquals(b, back)
        assertEquals(BudgetPlan(2400.0, BudgetPeriod.YEARLY), back.budgets[1].plan())
        assertEquals(200.0, back.budgets[1].plan().monthly)
        assertEquals(listOf("Essentials", "Fun"), back.restorableGroups())
        assertEquals(mapOf("Groceries" to "Essentials", "Insurance" to "Essentials"), back.restorableCategoryGroups())
    }

    @Test
    fun `a handwritten v3 backup without groups or periods restores monthly`() {
        val text = """{"format":"$BACKUP_FORMAT","version":3,"createdAt":"2026-12-04T03:15:00Z",
            "categories":["Groceries","Other"],"budgets":[{"category":"Groceries","amount":400.0}]}"""
        val b = decodeBackup(gz(text)).getOrThrow()
        assertEquals("monthly", b.budgets.single().period)
        assertEquals(BudgetPeriod.MONTHLY, b.budgets.single().plan().period)
        assertEquals(400.0, b.budgets.single().plan().monthly)
        assertEquals(emptyList(), b.budgetGroups)
        assertEquals(emptyList(), b.categoryGroups)
        assertEquals(emptyList(), b.restorableGroups())
        assertEquals(emptyMap(), b.restorableCategoryGroups())
    }

    @Test
    fun `a version 6 file is refused with the newer version message`() {
        val msg = error(encodeBackup(sample.copy(version = 6)))
        assertEquals("This backup was made by a newer version of the app. Update the app, then restore it.", msg)
    }

    @Test
    fun `an unknown budget period is refused and YEARLY case is accepted`() {
        val weekly = sample.copy(budgets = listOf(BackupBudget("Groceries", 100.0, "weekly")))
        assertTrue("a budget has an unknown period" in checkBackup(weekly))
        assertTrue(error(encodeBackup(weekly))!!.contains("a budget has an unknown period"))

        val yearly = sample.copy(budgets = listOf(BackupBudget("Groceries", 2400.0, "YEARLY")))
        assertEquals(emptyList(), checkBackup(yearly))
        val back = decodeBackup(encodeBackup(yearly)).getOrThrow()
        assertEquals(BudgetPeriod.YEARLY, back.budgets.single().plan().period)
    }

    @Test
    fun `duplicate blank and overlong budget group names are checked`() {
        val dup = sample.copy(budgetGroups = listOf("Needs", " needs "))
        assertTrue("budget groups listed twice: needs" in checkBackup(dup))
        assertTrue(error(encodeBackup(dup))!!.contains("budget groups listed twice: needs"))

        assertTrue("a budget group has no valid name" in checkBackup(sample.copy(budgetGroups = listOf("   "))))
        assertTrue("a budget group has no valid name" in checkBackup(sample.copy(budgetGroups = listOf("x".repeat(25)))))
        assertEquals(emptyList(), checkBackup(sample.copy(budgetGroups = listOf("x".repeat(24)))))
    }

    @Test
    fun `duplicate category groups ignoring case are refused`() {
        val b = sample.copy(categoryGroups = listOf(BackupCategoryGroup("Dining", "Wants"), BackupCategoryGroup("dining", "Needs")))
        assertTrue("category groups listed twice: dining" in checkBackup(b))
    }

    @Test
    fun `restorableCategoryGroups filters unknown pairs and uses listed spellings`() {
        val base = sample.copy(categories = listOf("Dining"), budgetGroups = listOf("Fun"))
        val b = base.copy(categoryGroups = listOf(
            BackupCategoryGroup("dining", "fun"),
            BackupCategoryGroup("NotListed", "Fun"),
            BackupCategoryGroup("Dining", "Needs"),
        ))
        assertEquals(mapOf("Dining" to "Fun"), b.restorableCategoryGroups())

        val defaults = base.copy(budgetGroups = emptyList(), categoryGroups = listOf(BackupCategoryGroup("dining", "needs")))
        assertEquals(mapOf("Dining" to "Needs"), defaults.restorableCategoryGroups())

        val noNeeds = base.copy(budgetGroups = listOf("Essentials"), categoryGroups = listOf(BackupCategoryGroup("Dining", "Needs")))
        assertEquals(emptyMap(), noNeeds.restorableCategoryGroups())
    }

    @Test
    fun `restorableGroups cleans deduplicates and skips invalid names without capping at eight`() {
        val many = (1..9).map { "Group $it" }
        val b = sample.copy(budgetGroups = many + listOf(" group 1 ", "", "x".repeat(25)))
        assertEquals(many, b.restorableGroups())
    }

    // --- version 5: budget lines ---

    @Test
    fun `a v5 backup round trips budget lines`() {
        assertEquals(5, BACKUP_VERSION)
        val b = sample.copy(
            budgetLines = listOf(
                BackupBudgetLine("l-1", "Groceries", "Weekly shop", 600.0, position = 0),
                BackupBudgetLine("l-2", "Groceries", "Adjustment", -50.0, kind = "adjustment", position = 1),
                BackupBudgetLine("l-3", "Travel", "Big trip", 3200.0, period = "yearly"),
                BackupBudgetLine("l-4", "", "Prescriptions", 80.0, removedFrom = "Health"),
            ),
        )
        assertEquals(b, decodeBackup(encodeBackup(b)).getOrThrow())

        val yearlyAdjustment = BudgetLine(
            "l-5", "Travel", "Adjustment", -100.0, BudgetPeriod.YEARLY, LineKind.ADJUSTMENT, 3,
        )
        assertEquals(yearlyAdjustment, BackupBudgetLine.of(yearlyAdjustment).toLine())
    }

    @Test
    fun `a handwritten v4 backup without budget lines restores without lines`() {
        val text = """{"format":"$BACKUP_FORMAT","version":4,"createdAt":"2026-12-04T03:15:00Z",
            "categories":["Groceries","Utilities"],"budgets":[{"category":"Groceries","amount":400.0}]}"""
        val b = decodeBackup(gz(text)).getOrThrow()
        assertEquals(emptyList(), b.budgetLines)
        assertEquals(emptyList(), b.restorableLines())
    }

    @Test
    fun `invalid budget lines are refused with their own messages`() {
        val line = BackupBudgetLine("l-1", "Groceries", "Weekly shop", 100.0)
        fun withLines(vararg ls: BackupBudgetLine) = sample.copy(budgetLines = ls.toList())

        val dup = withLines(line, line.copy(name = "Bulk store run"))
        assertTrue("budget lines listed twice: l-1" in checkBackup(dup))
        assertTrue(error(encodeBackup(dup))!!.contains("budget lines listed twice: l-1"))

        assertTrue("a budget line has no id" in checkBackup(withLines(line.copy(id = " "))))
        assertTrue("a budget line has an unknown kind" in checkBackup(withLines(line.copy(kind = "bonus"))))
        assertTrue("a budget line has an unknown period" in checkBackup(withLines(line.copy(period = "weekly"))))

        assertEquals(emptyList(), checkBackup(withLines(line.copy(name = "x".repeat(40)))))
        assertTrue("a budget line has no valid name" in checkBackup(withLines(line.copy(name = "x".repeat(41)))))
        assertTrue("a budget line has no valid name" in checkBackup(withLines(line.copy(name = "   "))))

        // NaN can't be written to JSON, so this one is checked on checkBackup alone.
        assertTrue("a budget line has no valid amount" in checkBackup(withLines(line.copy(amount = Double.NaN))))

        val twoAdj = withLines(
            line.copy(id = "a-1", category = "Utilities", name = "Adjustment", kind = "adjustment"),
            line.copy(id = "a-2", category = "utilities", name = "Adjustment", kind = "adjustment"),
        )
        assertTrue("a category has two adjustments" in checkBackup(twoAdj))
        assertTrue(error(encodeBackup(twoAdj))!!.contains("a category has two adjustments"))

        val unassignedAdj = line.copy(category = "", name = "Adjustment", kind = "adjustment")
        assertEquals(emptyList(), checkBackup(withLines(unassignedAdj.copy(id = "u-1"), unassignedAdj.copy(id = "u-2"))))
        assertEquals(emptyList(), checkBackup(withLines(
            line.copy(id = "g-1", category = "Groceries", name = "Adjustment", kind = "adjustment"),
            line.copy(id = "g-2", category = "Dining", name = "Adjustment", kind = "adjustment"),
        )))
    }

    @Test
    fun `restorableLines unassigns unlisted categories drops stray adjustments and renumbers`() {
        val b = sample.copy(
            categories = listOf("Groceries", "Utilities", "Other"),
            budgetLines = listOf(
                BackupBudgetLine("k-1", "Kids", "Childcare", 300.0, position = 4),
                BackupBudgetLine("k-2", "Kids", "Adjustment", 10.0, kind = "adjustment", position = 5),
                BackupBudgetLine("u-1", "", "Adjustment", 5.0, kind = "adjustment", position = 0, removedFrom = "Kids"),
                BackupBudgetLine("u-2", "utilities", "Hydro", 90.0, removedFrom = "Old"),
                BackupBudgetLine("g-5", "Groceries", "Weekly shop", 100.0, position = 5),
                BackupBudgetLine("g-2", "Groceries", "Bulk store run", 50.0, position = 2),
                BackupBudgetLine("g-0", "Groceries", "Adjustment", -10.0, kind = "adjustment", position = 0),
            ),
        )
        val restored = b.restorableLines()
        assertEquals(setOf("k-1", "u-2", "g-5", "g-2", "g-0"), restored.map { it.id }.toSet())

        val byId = restored.associateBy { it.id }
        assertEquals("" to "Kids", byId.getValue("k-1").let { it.category to it.removedFrom })
        assertEquals("Utilities" to "", byId.getValue("u-2").let { it.category to it.removedFrom })
        assertEquals(0, byId.getValue("g-2").position)
        assertEquals(1, byId.getValue("g-5").position)
        assertEquals(2, byId.getValue("g-0").position)

        val defaults = sample.copy(
            categories = emptyList(),
            budgetLines = listOf(BackupBudgetLine("u-9", "utilities", "Hydro", 90.0)),
        ).restorableLines()
        assertEquals(listOf("Utilities"), defaults.map { it.category })
    }
}
