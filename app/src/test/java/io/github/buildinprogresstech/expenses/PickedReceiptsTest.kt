package io.github.buildinprogresstech.expenses

import io.github.buildinprogresstech.expenses.core.Expense
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

/** "Find older receipts": photos the user picked are brought back when their name matches a receipt. Made-up data. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PickedReceiptsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val day = LocalDate.of(2026, 11, 20)
    private val expenses = listOf(
        Expense("app-1", day, "Corner Grocer", "Groceries", 40.0, hasReceipt = true),
        Expense("app-2", day, "Hardware Barn", "Home Improvement", 120.0, hasReceipt = true),
    )

    private fun picked(vararg names: String) = names.map { PickedFile(it, tmp.newFile("p-" + it.hashCode() + "-" + System.nanoTime()).also { f -> f.writeText(it) }) }

    @Test
    fun `picked receipt photos come back and others are left`() = runTest {
        val gallery = FakeGallery()
        val n = restorePicked(gallery, expenses, picked("receipt-app-1.jpg", "IMG_2041.jpg", "receipt-app-9.jpg", "receipt-app-1.pdf"))
        assertEquals(1, n)
        assertEquals(listOf("receipt-app-1.jpg"), gallery.list().map { it.name })
        assertTrue(gallery.find("app-2") == null)
    }

    @Test
    fun `a receipt that is already on the phone is not copied again`() = runTest {
        val gallery = FakeGallery().apply { add("receipt-app-2.jpg", Instant.parse("2026-11-21T10:00:00Z")) }
        restorePicked(gallery, expenses, picked("receipt-app-2.jpg"))
        assertEquals(Instant.parse("2026-11-21T10:00:00Z"), gallery.find("app-2")!!.savedAt)
        assertEquals(1, gallery.list().size)
    }

    @Test
    fun `nothing picked finds nothing`() = runTest {
        val gallery = FakeGallery()
        assertEquals(0, restorePicked(gallery, expenses, emptyList()))
        assertFalse(gallery.list().isNotEmpty())
    }
}
