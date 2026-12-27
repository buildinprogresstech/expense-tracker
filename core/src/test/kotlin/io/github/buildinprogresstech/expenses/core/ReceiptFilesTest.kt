package io.github.buildinprogresstech.expenses.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReceiptFilesTest {
    private val now = Instant.parse("2026-12-04T12:00:00Z")
    private fun ago(days: Long, hours: Long = 0) = now.minus(Duration.ofDays(days)).minus(Duration.ofHours(hours))
    private fun file(name: String, daysAgo: Long, deletable: Boolean = true, hours: Long = 0) = ReceiptFileInfo(name, ago(daysAgo, hours), deletable)

    @Test
    fun `receipt files are named after their expense and read back`() {
        assertEquals("receipt-app-c0ffee00-1111.jpg", receiptFileName("app-c0ffee00-1111", pdf = false))
        assertEquals("receipt-app-c0ffee00-1111.pdf", receiptFileName("app-c0ffee00-1111~groceries", pdf = true))
        assertEquals("receipt-drive_1AbC_.jpg", receiptFileName("drive:1AbC?", pdf = false))
        assertEquals("app-c0ffee00-1111", receiptStemOf("receipt-app-c0ffee00-1111.jpg"))
        assertEquals(receiptStem("drive:1AbC?"), receiptStemOf(receiptFileName("drive:1AbC?", true)))
        assertNull(receiptStemOf("IMG_2041.jpg"))
        assertNull(receiptStemOf("receipt-app-1 (1).jpg"))
        assertNull(receiptStemOf("receipt-app-1.png"))
    }

    @Test
    fun `photos are deleted once they reach the age, not before`() {
        val files = listOf(
            file("receipt-old.jpg", 31),
            file("receipt-exactly.jpg", 30),
            file("receipt-almost.jpg", 29, hours = 23),
            file("receipt-new.pdf", 2),
        )
        assertEquals(PhotoCleanup(listOf("receipt-old.jpg", "receipt-exactly.jpg"), emptyList()), photosToClean(files, now, 30, emptySet()))
        assertEquals(listOf("receipt-old.jpg", "receipt-exactly.jpg", "receipt-almost.jpg"), photosToClean(files, now, 7, emptySet()).delete.take(3))
    }

    @Test
    fun `kept photos and the user's own files are never deleted`() {
        val files = listOf(file("receipt-a.jpg", 90), file("receipt-b.jpg", 90), file("IMG_2041.jpg", 400), file("receipt-c (1).jpg", 400))
        assertEquals(listOf("receipt-b.jpg"), photosToClean(files, now, 30, keptStems = setOf("a")).delete)
    }

    @Test
    fun `turning the clean-up off deletes nothing`() {
        val files = listOf(file("receipt-a.jpg", 900))
        assertTrue(photosToClean(files, now, 0, emptySet()).isEmpty)
        assertNull(daysUntilCleanup("receipt-a.jpg", ago(900), now, 0, emptySet()))
    }

    @Test
    fun `photos the app can't delete by itself wait for the user's confirmation`() {
        val files = listOf(file("receipt-mine.jpg", 40), file("receipt-from-before-reinstall.jpg", 40, deletable = false))
        assertEquals(PhotoCleanup(listOf("receipt-mine.jpg"), listOf("receipt-from-before-reinstall.jpg")), photosToClean(files, now, 30, emptySet()))
    }

    @Test
    fun `the gallery says how many days a photo has left`() {
        assertEquals(1, daysUntilCleanup("receipt-a.jpg", ago(29, hours = 1), now, 30, emptySet()))
        assertEquals(3, daysUntilCleanup("receipt-a.jpg", ago(27), now, 30, emptySet()))
        assertEquals(30, daysUntilCleanup("receipt-a.jpg", now, now, 30, emptySet()))
        assertEquals(0, daysUntilCleanup("receipt-a.jpg", ago(45), now, 30, emptySet()))
        assertNull(daysUntilCleanup("receipt-a.jpg", ago(29), now, 30, setOf("a")))
        assertNull(daysUntilCleanup("scan.jpg", ago(29), now, 30, emptySet()))
    }

    @Test
    fun `files are linked to their receipt's own expense`() {
        val day = LocalDate.of(2026, 11, 20)
        val whole = Expense("app-1", day, "Corner Grocer", "Groceries", 40.0, hasReceipt = true)
        val part = Expense("app-1~shopping", day, "Corner Grocer", "Shopping", 10.0, hasReceipt = true)
        val other = Expense("drive:9", day, "Hardware Barn", "Home Improvement", 120.0, hasReceipt = true)
        val links = linkReceipts(
            listOf("receipt-app-1.jpg", "receipt-drive_9.pdf", "receipt-app-2.jpg", "IMG_1.jpg"),
            listOf(whole, part, other, Expense("", day, "Old Row", "Dining", 9.5)),
        )
        assertEquals(mapOf("receipt-app-1.jpg" to whole, "receipt-drive_9.pdf" to other, "receipt-app-2.jpg" to null, "IMG_1.jpg" to null), links)
        // Whatever order the rows come in.
        assertEquals(whole, linkReceipts(listOf("receipt-app-1.jpg"), listOf(part, whole))["receipt-app-1.jpg"])
    }

    private val storage = EXTERNAL_STORAGE_AUTHORITY
    private val granted = Instant.parse("2026-12-01T00:00:00Z")
    private fun grant(id: String, authority: String = storage) = FolderGrant(authority, id, granted)

    @Test
    fun `a grant of the folder or a parent covers it, other folders and providers do not`() {
        val pics = "primary:Pictures/Expenses"
        assertTrue(folderCovers(grant("primary:Pictures/Expenses"), pics))
        assertTrue(folderCovers(grant("primary:Pictures"), pics))
        assertTrue(folderCovers(grant("primary:Pictures/"), pics))
        assertTrue(folderCovers(grant("primary:"), pics))
        assertTrue(folderCovers(grant("PRIMARY:pictures/expenses"), pics))   // names compare ignoring case
        assertTrue(!folderCovers(grant("primary:Pictures/Expenses/Restored"), pics))   // below it covers less
        assertTrue(!folderCovers(grant("primary:Pictures/Expenses2"), pics))
        assertTrue(!folderCovers(grant("primary:Documents"), pics))
        assertTrue(!folderCovers(grant("primary:DCIM"), pics))
        assertTrue(!folderCovers(grant("1234-ABCD:Pictures/Expenses"), pics))
        assertTrue(!folderCovers(grant("primary:Pictures", "com.example.documents"), pics))   // another provider
        assertTrue(!folderCovers(grant(""), pics))
    }

    @Test
    fun `a parent grant lists the receipt folder and an unrelated grant lists nothing`() {
        val parent = grant("primary:Pictures")
        val cover = coveredFolders(listOf(parent, grant("primary:DCIM")), RECEIPT_FOLDERS)
        assertEquals(listOf(FolderCover("primary:Pictures/Expenses", parent, "primary:Pictures/Expenses")), cover)   // lists the hint folder, not the tree root
        assertEquals(emptyList(), coveredFolders(listOf(grant("primary:DCIM"), grant("primary:Download")), RECEIPT_FOLDERS))
        // A grant of the folder itself is listed through its own id; the closest grant wins.
        val own = grant("primary:Documents/Expenses")
        val wide = grant("primary:")
        assertEquals(own.documentId, coveredFolders(listOf(wide, own), RECEIPT_FOLDERS).single { it.wanted == "primary:Documents/Expenses" }.listId)
        assertEquals(own, coveredFolders(listOf(wide, own), RECEIPT_FOLDERS).single { it.wanted == "primary:Documents/Expenses" }.grant)
    }

    @Test
    fun `only the folders no grant covers are asked for`() {
        assertEquals(RECEIPT_FOLDERS, missingFolders(emptyList(), RECEIPT_FOLDERS))
        assertEquals(RECEIPT_FOLDERS, missingFolders(listOf(grant("primary:DCIM")), RECEIPT_FOLDERS))
        assertEquals(listOf("primary:Documents/Expenses"), missingFolders(listOf(grant("primary:Pictures/Expenses")), RECEIPT_FOLDERS))
        assertEquals(listOf("primary:Documents/Expenses"), missingFolders(listOf(grant("primary:Pictures")), RECEIPT_FOLDERS))
        assertEquals(emptyList(), missingFolders(listOf(grant("primary:Pictures/Expenses"), grant("primary:Documents/Expenses")), RECEIPT_FOLDERS))
        assertEquals("Pictures/Expenses", folderLabel("primary:Pictures/Expenses"))
    }

    @Test
    fun `a file found through a grant is not cleaned before a full period after the grant`() {
        val old = now.minus(Duration.ofDays(400))
        assertEquals(old, folderFileSavedAt(old, Instant.EPOCH))
        assertEquals(ago(1), folderFileSavedAt(old, ago(1)))
        assertEquals(ago(1), folderFileSavedAt(ago(1), old))   // a newer file keeps its own date
        val found = ReceiptFileInfo("receipt-app-1.jpg", folderFileSavedAt(old, ago(1)), true)
        assertTrue(photosToClean(listOf(found), now, 30, emptySet()).isEmpty)
        assertEquals(listOf("receipt-app-1.jpg"), photosToClean(listOf(found), now.plus(Duration.ofDays(30)), 30, emptySet()).delete)
    }

    @Test
    fun `found receipts count the new receipt names only`() {
        val before = listOf("receipt-app-1.jpg", "IMG_1.jpg")
        val after = listOf("receipt-app-1.jpg", "IMG_1.jpg", "holiday.jpg", "receipt-app-2.jpg", "receipt-app-2.jpg", "receipt-app-3.pdf", "receipt-app-4 (1).jpg")
        assertEquals(2, newReceiptCount(before, after))
        assertEquals(0, newReceiptCount(after, after))
    }

    @Test
    fun `a name with two copies is cleaned only when its newest copy is due`() {
        val oldCopy = file("receipt-app-1.jpg", 40)
        val foundToday = file("receipt-app-1.jpg", 2)
        assertEquals(PhotoCleanup(emptyList(), emptyList()), photosToClean(listOf(oldCopy, foundToday), now, 30, emptySet()))
        assertEquals(PhotoCleanup(emptyList(), emptyList()), photosToClean(listOf(foundToday, oldCopy), now, 30, emptySet()))   // whichever order
        assertEquals(PhotoCleanup(listOf("receipt-app-1.jpg"), emptyList()), photosToClean(listOf(oldCopy, file("receipt-app-1.jpg", 35)), now, 30, emptySet()))   // both old: the name once
        // Other names are decided on their own; a copy that needs confirming makes the whole name need it.
        val mixed = listOf(oldCopy, foundToday, file("receipt-app-2.jpg", 50), file("receipt-app-3.jpg", 50), file("receipt-app-3.jpg", 60, deletable = false))
        assertEquals(PhotoCleanup(listOf("receipt-app-2.jpg"), listOf("receipt-app-3.jpg")), photosToClean(mixed, now, 30, emptySet()))
        assertEquals(mapOf("receipt-app-1.jpg" to ago(2)), newestSavedAt(listOf(oldCopy, foundToday)))
        // The days-left label uses the same newest date.
        assertEquals(28, daysUntilCleanup("receipt-app-1.jpg", newestSavedAt(listOf(oldCopy, foundToday)).getValue("receipt-app-1.jpg"), now, 30, emptySet()))
    }

    @Test
    fun `a pick is accepted when it covers a receipt folder that is still missing`() {
        val missing = listOf("primary:Pictures/Expenses", "primary:Documents/Expenses")
        assertEquals("primary:Pictures/Expenses", pickedFolderFor(grant("primary:Pictures/Expenses"), missing))
        assertEquals("primary:Documents/Expenses", pickedFolderFor(grant("primary:Documents/Expenses"), missing))   // not the one asked for, still wanted
        assertEquals("primary:Pictures/Expenses", pickedFolderFor(grant("primary:Pictures"), missing))
        assertEquals(null, pickedFolderFor(grant("primary:DCIM"), missing))
        assertEquals(null, pickedFolderFor(grant("primary:Documents/Expenses"), listOf("primary:Pictures/Expenses")))   // an already granted folder picked again
        assertEquals(null, pickedFolderFor(grant("primary:Pictures", "com.example.documents"), missing))
    }

    @Test
    fun `receipt names are one file wherever they are, other files are each their own`() {
        assertEquals(receiptGroupKey("receipt-app-1.jpg", "uri-a"), receiptGroupKey("receipt-app-1.jpg", "uri-b"))
        assertTrue(receiptGroupKey("IMG_1.jpg", "uri-a") != receiptGroupKey("IMG_1.jpg", "uri-b"))
        assertTrue(receiptGroupKey("receipt-app-1.jpg", "uri-a") != receiptGroupKey("receipt-app-2.jpg", "uri-a"))
        val files = listOf("receipt-app-1.jpg" to "a", "receipt-app-1.jpg" to "b", "IMG_1.jpg" to "c", "IMG_1.jpg" to "d")
        assertEquals(listOf("a", "c", "d"), files.distinctBy { receiptGroupKey(it.first, it.second) }.map { it.second })
    }
}
