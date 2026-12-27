package io.github.buildinprogresstech.expenses

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which receipt folders still need the user's grant ("Find older receipts", ADR 0018). Made-up data. */
class FolderHintsTest {
    private val wanted = listOf("primary:Pictures/Expenses", "primary:Documents/Expenses")

    @Test
    fun `both are missing before anything is granted`() {
        assertEquals(wanted, missingFolderHints(emptyList(), wanted))
    }

    @Test
    fun `a granted folder is not asked again`() {
        assertEquals(listOf("primary:Documents/Expenses"), missingFolderHints(listOf("primary:Pictures/Expenses"), wanted))
        assertEquals(emptyList<String>(), missingFolderHints(listOf("primary:Documents/Expenses", "primary:Pictures/Expenses"), wanted))
    }

    @Test
    fun `a parent grant covers its folders`() {
        assertEquals(listOf("primary:Documents/Expenses"), missingFolderHints(listOf("primary:Pictures"), wanted))
    }

    @Test
    fun `a folder that only looks similar does not count`() {
        assertEquals(wanted, missingFolderHints(listOf("primary:Pictures/Expenses2", "primary:Documents/Expense", "secondary:Pictures/Expenses"), wanted))
    }
}
