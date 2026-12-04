package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LegacyImportTest {
    // Made-up data in the old backend's compact format; fields in a different order than the app reads them.
    private val sample = """
        {"fields":["fileId","date","merchant","category","amount","currency","payment","description","source","hasReceipt"],
         "expenses":[
           ["app-1","2026-11-02","Corner Grocer","Groceries",58.4,"CAD","Visa","","app","1"],
           ["app-1~shopping","2026-11-02","Corner Grocer","Shopping",12.0,"","Visa","Split from Corner Grocer receipt: Mug","app","1"],
           ["","2026-11-05","Old Sheet Row","",-7.25,"USD","","Return: socks","manual","0"],
           ["app-2","not a date","Bad Date","Dining",10,"CAD","","","app","1"],
           ["app-3","2026-11-06","Bad Amount","Dining","abc","CAD","","","app","1"],
           "not a row"
         ],
         "budgets":{"Groceries":400,"Dining":"n/a","Shopping":75.5},
         "categories":["Groceries","Dining","Shopping","Pets"],
         "extra":"ignored"}
    """.trimIndent()

    @Test
    fun `parses rows by field name`() {
        val d = parseLegacyData(sample).getOrThrow()
        assertEquals(3, d.expenses.size)
        val first = d.expenses[0]
        assertEquals(
            Expense(
                fileId = "app-1", date = LocalDate.of(2026, 11, 2), merchant = "Corner Grocer", category = "Groceries",
                amount = 58.4, currency = "CAD", paymentMethod = "Visa", description = "", source = "app", hasReceipt = true,
            ),
            first,
        )
    }

    @Test
    fun `blank category and currency get defaults, hasReceipt only for 1`() {
        val d = parseLegacyData(sample, defaultCurrency = "EUR").getOrThrow()
        assertEquals("EUR", d.expenses[1].currency)
        val sheetRow = d.expenses[2]
        assertEquals("Other", sheetRow.category)
        assertEquals("USD", sheetRow.currency)
        assertEquals(-7.25, sheetRow.amount)
        assertFalse(sheetRow.hasReceipt)
    }

    @Test
    fun `rows without a valid date or numeric amount are dropped`() {
        val merchants = parseLegacyData(sample).getOrThrow().expenses.map { it.merchant }
        assertFalse("Bad Date" in merchants)
        assertFalse("Bad Amount" in merchants)
    }

    @Test
    fun `numeric budgets and the category list are kept`() {
        val d = parseLegacyData(sample).getOrThrow()
        assertEquals(mapOf("Groceries" to 400.0, "Shopping" to 75.5), d.budgets)
        assertEquals(listOf("Groceries", "Dining", "Shopping", "Pets"), d.categories)
    }

    @Test
    fun `missing or empty categories fall back to the defaults`() {
        val d = parseLegacyData("""{"fields":["date"],"expenses":[],"categories":[]}""").getOrThrow()
        assertEquals(DEFAULT_CATEGORIES, d.categories)
        assertEquals(emptyMap(), d.budgets)
    }

    @Test
    fun `not the expense format is a failure`() {
        assertTrue(parseLegacyData("<html>").isFailure)
        assertTrue(parseLegacyData("""{"expenses":[]}""").isFailure)
    }

    private fun row(id: String, amount: Double = 1.0) = Expense(id, LocalDate.of(2026, 11, 1), "Shop", "Other", amount)

    @Test
    fun `rows with their own fileId keep it`() {
        val rows = listOf(row("app-1"), row("app-1~shopping"), row("manual-abcdefgh"))
        assertEquals(rows, prepareImport(rows))
    }

    @Test
    fun `blank and repeated fileIds get a legacy id and nothing is dropped`() {
        val rows = listOf(row("app-1", 5.0), row("", 2.0), row("app-1", 3.0), row(" ", 4.0))
        val out = prepareImport(rows)
        assertEquals(listOf("app-1", "legacy-1", "legacy-2", "legacy-3"), out.map { it.fileId })
        assertEquals(rows.sumOf { it.amount }, out.sumOf { it.amount })
    }

    @Test
    fun `a legacy id never clashes with an existing fileId`() {
        val out = prepareImport(listOf(row(""), row("legacy-0"), row("legacy-4")))
        assertEquals(3, out.map { it.fileId }.toSet().size)
        assertEquals("legacy-0", out[1].fileId)
        assertEquals("legacy-4", out[2].fileId)
    }
}
