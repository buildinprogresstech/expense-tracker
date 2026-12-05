package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ExpenseRulesTest {
    private val today = LocalDate.of(2026, 12, 3)
    private val coffee = Expense("app-1", LocalDate.of(2026, 12, 1), "Cafe", "Dining", 4.50, paymentMethod = "Visa", description = "Latte")
    private val rows = listOf(
        coffee,
        Expense("app-10", LocalDate.of(2026, 12, 2), "Grocer", "Groceries", 60.00),
        Expense("app-10~shopping", LocalDate.of(2026, 12, 2), "Grocer", "Shopping", 15.00),
        Expense("manual-client-0001", LocalDate.of(2026, 11, 2), "Bike shop", "Transport", 30.00),
    )

    private fun add(vararg changes: Pair<String, Any?>): SaveRequest {
        val m = mapOf(*changes)
        return SaveRequest(
            clientId = m.getOrDefault("clientId", "client-0002") as String?,
            date = m.getOrDefault("date", "2026-12-02") as String,
            merchant = m.getOrDefault("merchant", "Hardware store") as String,
            category = m.getOrDefault("category", "home improvement") as String,
            amount = m.getOrDefault("amount", 12.346) as Double?,
        )
    }

    @Test
    fun `adds a manual expense with a canonical category and rounded amount`() {
        val d = assertIs<SaveDecision.Add>(decideSave(add(), rows, today))
        assertEquals("manual-client-0002", d.row.fileId)
        assertEquals("Home Improvement", d.row.category)
        assertEquals(12.35, d.row.amount)
        assertEquals("CAD", d.row.currency)
        assertEquals("Unknown", d.row.paymentMethod)
        assertEquals(MANUAL_SOURCE, d.row.sourceFile)
    }

    @Test
    fun `negative amounts are refunds`() {
        val d = assertIs<SaveDecision.Add>(decideSave(add("amount" to -20.0), rows, today))
        assertEquals(-20.0, d.row.amount)
    }

    @Test
    fun `a retried add with the same clientId is a duplicate`() {
        assertEquals(SaveDecision.Duplicate("manual-client-0001"), decideSave(add("clientId" to "CLIENT-0001"), rows, today))
    }

    @Test
    fun `invalid input lists every problem`() {
        val d = assertIs<SaveDecision.Invalid>(
            decideSave(add("clientId" to "x", "date" to "2026-12-04", "merchant" to "  ", "category" to "Gizmos", "amount" to 0.0), rows, today),
        )
        assertTrue(d.errors.any { it.startsWith("clientId") })
        assertTrue("date can't be in the future" in d.errors)
        assertTrue("merchant is required" in d.errors)
        assertTrue(d.errors.any { it.startsWith("category must be one of") })
        assertTrue(d.errors.any { it.startsWith("amount must be a non-zero") })
    }

    @Test
    fun `dates must be real and not too old`() {
        assertIs<SaveDecision.Invalid>(decideSave(add("date" to "2026-02-30"), rows, today))
        assertIs<SaveDecision.Invalid>(decideSave(add("date" to "12/02/2026"), rows, today))
        assertIs<SaveDecision.Invalid>(decideSave(add("date" to "1999-12-31"), rows, today))
        assertIs<SaveDecision.Add>(decideSave(add("date" to "2026-12-03"), rows, today))
    }

    @Test
    fun `amounts of 100k or more are refused`() {
        assertIs<SaveDecision.Invalid>(decideSave(add("amount" to 100_000.0), rows, today))
    }

    @Test
    fun `large amounts in a foreign currency are allowed, the home limit stays`() {
        fun req(amount: Double, currency: String) = add("amount" to amount).copy(currency = currency)
        val vnd = assertIs<SaveDecision.Add>(decideSave(req(2_500_000.0, "VND"), rows, today))
        assertEquals("VND", vnd.row.currency)
        assertIs<SaveDecision.Add>(decideSave(req(150_000.0, "KRW"), rows, today))
        assertIs<SaveDecision.Invalid>(decideSave(req(150_000.0, "CAD"), rows, today))
        assertIs<SaveDecision.Invalid>(decideSave(req(150_000.0, "USD"), rows, today, defaultCurrency = "USD"))
        assertIs<SaveDecision.Invalid>(decideSave(req(1e10, "VND"), rows, today))
    }

    @Test
    fun `editing an unknown fileId is not found`() {
        val req = add().copy(fileId = "app-404")
        assertEquals(SaveDecision.NotFound("app-404"), decideSave(req, rows, today))
    }

    @Test
    fun `an edit with the same values is unchanged and keeps unsent fields`() {
        val req = SaveRequest(fileId = "app-1", date = "2026-12-01", merchant = " Cafe ", category = "dining", amount = 4.5)
        assertEquals(SaveDecision.Unchanged("app-1"), decideSave(req, rows, today))
    }

    @Test
    fun `an edit lists what changed`() {
        val req = SaveRequest(fileId = "app-1", date = "2026-12-01", merchant = "Cafe", category = "Dining", amount = 5.25, description = "")
        val d = assertIs<SaveDecision.Edit>(decideSave(req, rows, today))
        assertEquals(listOf("Amount: $4.50 → $5.25", "Description: Latte → —"), d.changes)
        assertEquals("Visa", d.row.paymentMethod)
    }

    @Test
    fun `a new expense is manual without a receipt, an edit keeps where the row came from`() {
        val added = assertIs<SaveDecision.Add>(decideSave(add(), rows, today)).row
        assertEquals("manual", added.source)
        assertEquals(false, added.hasReceipt)

        val scanned = coffee.copy(source = "app", hasReceipt = true, sourceFile = "receipt.jpg")
        val req = SaveRequest(fileId = "app-1", date = "2026-12-01", merchant = "Cafe", category = "Dining", amount = 6.0)
        val edited = assertIs<SaveDecision.Edit>(decideSave(req, listOf(scanned), today)).row
        assertEquals("app", edited.source)
        assertEquals(true, edited.hasReceipt)
        assertEquals("receipt.jpg", edited.sourceFile)
    }

    // --- delete ---

    @Test
    fun `deleting a receipt also deletes its split rows but not similar ids`() {
        val p = assertIs<DeletePlan.Ok>(planDelete("app-10", rows))
        assertEquals(listOf("app-10", "app-10~shopping"), p.ids)
        assertEquals(75.0, p.total)
        val one = assertIs<DeletePlan.Ok>(planDelete("app-1", rows))
        assertEquals(listOf("app-1"), one.ids) // not app-10
    }

    @Test
    fun `split rows, unknown and missing ids can't be deleted`() {
        assertIs<DeletePlan.SplitPart>(planDelete("app-10~shopping", rows))
        assertIs<DeletePlan.NotFound>(planDelete("app-404", rows))
        assertIs<DeletePlan.Invalid>(planDelete(" ", rows))
        assertIs<DeletePlan.Invalid>(planDelete(null, rows))
    }

    @Test
    fun `an edit of a foreign amount shows it in its own currency`() {
        val yen = Expense("app-9", LocalDate.of(2026, 12, 1), "Ramen", "Dining", 1500.0, "JPY")
        val req = SaveRequest(fileId = "app-9", date = "2026-12-01", merchant = "Ramen", category = "Dining", amount = 1800.0)
        val d = assertIs<SaveDecision.Edit>(decideSave(req, listOf(yen), today))
        assertEquals(listOf("Amount: ¥1,500 → ¥1,800"), d.changes)
    }

    @Test
    fun `the currency of a split receipt can't be changed, a plain one can`() {
        val day = LocalDate.of(2026, 12, 1)
        val base = Expense("app-s", day, "Shop", "Dining", 10.0, "CAD")
        val part = Expense("app-s~shopping", day, "Shop", "Shopping", 5.0, "CAD")
        fun req(id: String) = SaveRequest(fileId = id, date = "2026-12-01", merchant = "Shop", category = "Dining", amount = 10.0, currency = "JPY")
        val invalid = assertIs<SaveDecision.Invalid>(decideSave(req("app-s"), listOf(base, part), today))
        assertTrue(invalid.errors.single().contains("split receipt"))
        assertIs<SaveDecision.Edit>(decideSave(req("app-s"), listOf(base), today))
    }
}
