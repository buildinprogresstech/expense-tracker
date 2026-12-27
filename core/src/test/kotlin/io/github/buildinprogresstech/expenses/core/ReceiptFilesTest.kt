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

    @Test
    fun `picked photos are matched to receipts by name`() {
        val day = LocalDate.of(2026, 11, 20)
        val whole = Expense("app-1", day, "Corner Grocer", "Groceries", 40.0, hasReceipt = true)
        val part = Expense("app-1~shopping", day, "Corner Grocer", "Shopping", 10.0, hasReceipt = true)
        val other = Expense("drive:9", day, "Hardware Barn", "Home Improvement", 120.0, hasReceipt = true)
        val expenses = listOf(part, whole, other, Expense("", day, "Old Row", "Dining", 9.5))
        val picked = listOf(
            "receipt-app-1.jpg",      // matches the whole receipt, not its split part
            "receipt-drive_9.jpg",    // a fileId with unsafe characters is matched by its safe stem
            "receipt-app-1.jpg",      // picked twice: once
            "receipt-app-1.pdf",      // a PDF is not a photo
            "receipt-app-2.jpg",      // no such expense
            "receipt-app-1 (1).jpg",  // a renamed copy
            "Receipt-app-1.JPG",      // wrong case
            "IMG_2041.jpg",           // not ours
            "receipt-.jpg",
        )
        assertEquals(listOf(PickedReceipt("receipt-app-1.jpg", "app-1"), PickedReceipt("receipt-drive_9.jpg", "drive:9")), matchPickedReceipts(picked, expenses))
        assertEquals(emptyList(), matchPickedReceipts(emptyList(), expenses))
        assertEquals(emptyList(), matchPickedReceipts(listOf("receipt-app-1.jpg"), emptyList()))
    }
}
