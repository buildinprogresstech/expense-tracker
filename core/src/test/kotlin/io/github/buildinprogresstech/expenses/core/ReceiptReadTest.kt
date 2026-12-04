package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ReceiptReadTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test
    fun `a plausible date is kept`() {
        assertEquals(CheckedDate(d("2026-10-26"), ""), checkReceiptDate("2026-10-26", d("2026-10-28")))
        // previous year, within 60 days across New Year
        assertEquals(CheckedDate(d("2025-12-30"), ""), checkReceiptDate("2025-12-30", d("2026-01-02")))
        // one day ahead is allowed (time zones)
        assertEquals(d("2026-10-29"), checkReceiptDate("2026-10-29", d("2026-10-28")).date)
    }

    @Test
    fun `a misread year is moved to the capture year`() {
        val c = checkReceiptDate("2017-10-26", d("2026-10-28"))
        assertEquals(d("2026-10-26"), c.date)
        assertEquals("date read as 2017-10-26, corrected", c.note)
    }

    @Test
    fun `an old same-year date is swapped when that fits`() {
        val c = checkReceiptDate("2026-01-11", d("2026-11-05"))
        assertEquals(d("2026-11-01"), c.date)
        assertTrue("swapped" in c.note)
    }

    @Test
    fun `a future date falls back to last year when that fits`() {
        assertEquals(d("2025-12-30"), checkReceiptDate("2026-12-30", d("2026-01-02")).date)
    }

    @Test
    fun `nothing fits, so the capture date is used`() {
        val c = checkReceiptDate("2026-12-25", d("2026-11-05"))
        assertEquals(d("2026-11-05"), c.date)
        assertEquals("date read as 2026-12-25, used capture date", c.note)
        assertEquals(d("2026-11-05"), checkReceiptDate("garbage", d("2026-11-05")).date)
        assertEquals(CheckedDate(d("2026-11-05"), ""), checkReceiptDate(null, d("2026-11-05")))
    }

    // --- finishReceipt ---

    private val captured = d("2026-11-02")

    @Test
    fun `a return is stored negative with a Return description`() {
        val out = finishReceipt("app-x", ReceiptFields("Store", "2026-11-01", 25.0, "Shopping", description = "Shoes", isReturn = true), captured, "x.jpg")
        val logged = assertIs<ReceiptOutcome.Logged>(out)
        assertEquals(-25.0, logged.expense.amount)
        assertEquals("Return: Shoes", logged.expense.description)
        assertTrue(logged.isReturn)
    }

    @Test
    fun `a negative total counts as a return, and an existing Refund prefix is kept`() {
        val out = finishReceipt("app-x", ReceiptFields("Store", "2026-11-01", -9.99, "shopping", description = "Refund for mug"), captured, "x.jpg")
        val logged = assertIs<ReceiptOutcome.Logged>(out)
        assertEquals(-9.99, logged.expense.amount)
        assertEquals("Refund for mug", logged.expense.description)
        assertEquals("Shopping", logged.expense.category)
    }

    @Test
    fun `no merchant or a zero amount is unreadable`() {
        assertEquals(ReceiptOutcome.Unreadable, finishReceipt("a", ReceiptFields(" ", "2026-11-01", 5.0, "Dining"), captured, ""))
        assertEquals(ReceiptOutcome.Unreadable, finishReceipt("a", ReceiptFields("Cafe", "2026-11-01", 0.0, "Dining"), captured, ""))
        assertEquals(ReceiptOutcome.Unreadable, finishReceipt("a", ReceiptFields("Cafe", "2026-11-01", null, "Dining"), captured, ""))
    }

    @Test
    fun `unknown categories become Other and the date is checked`() {
        val logged = assertIs<ReceiptOutcome.Logged>(finishReceipt("a", ReceiptFields("Cafe", "2017-11-01", 5.0, "Snacks"), captured, ""))
        assertEquals("Other", logged.expense.category)
        assertEquals(d("2026-11-01"), logged.expense.date)
        assertTrue(logged.dateNote.isNotEmpty())
    }

    @Test
    fun `a corrected date is noted in the description, as n8n did`() {
        val fields = ReceiptFields("Cafe", "2017-11-01", 5.0, "Dining", description = "Latte")
        val logged = assertIs<ReceiptOutcome.Logged>(finishReceipt("a", fields, captured, ""))
        assertEquals("Latte [⚠️ date read as 2017-11-01, corrected]", logged.expense.description)
        val kept = assertIs<ReceiptOutcome.Logged>(finishReceipt("a", fields.copy(date = "2026-11-01"), captured, ""))
        assertEquals("Latte", kept.expense.description)
    }

    @Test
    fun `a read receipt is an app row with its receipt file`() {
        val logged = assertIs<ReceiptOutcome.Logged>(
            finishReceipt("app-x", ReceiptFields("Cafe", "2026-11-01", 5.0, "Dining"), captured, "Expense app x.jpg"),
        )
        assertEquals("app", logged.expense.source)
        assertTrue(logged.expense.hasReceipt)
        assertEquals("Expense app x.jpg", logged.expense.sourceFile)
    }
}
