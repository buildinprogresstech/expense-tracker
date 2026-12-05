package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FxTest {
    private val d = LocalDate.of(2026, 12, 1)
    private val cad = Expense("a1", d, "Cafe", "Dining", 10.0)
    private val jpy = Expense("a2", d, "Ramen", "Dining", 1500.0, "JPY")

    @Test
    fun `home rows count as they are`() {
        assertEquals(10.0, spendAmount(cad, "CAD"))
        assertFalse(needsRate(cad, "CAD"))
    }

    @Test
    fun `a foreign row waits until it has a home amount`() {
        assertNull(spendAmount(jpy, "CAD"))
        assertTrue(needsRate(jpy, "CAD"))
        val done = applyRate(jpy, "CAD", 0.0092, FX_ECB)
        assertEquals(13.8, done.homeAmount)
        assertEquals(13.8, spendAmount(done, "CAD"))
        assertFalse(needsRate(done, "CAD"))
    }

    @Test
    fun `a returned foreign purchase converts with the same sign`() {
        assertEquals(-13.8, applyRate(jpy.copy(amount = -1500.0), "CAD", 0.0092, FX_ECB).homeAmount)
    }

    @Test
    fun `changing the home currency makes converted rows wait again`() {
        val done = applyRate(jpy, "CAD", 0.0092, FX_ECB)
        assertNull(spendAmount(done, "USD"))
        assertTrue(needsRate(done, "USD"))
        // a CAD expense is a foreign one once the home currency is USD
        assertTrue(needsRate(cad, "USD"))
        assertNull(spendAmount(cad, "USD"))
    }

    @Test
    fun `a split receipt's rows add up to the converted total`() {
        val rows = listOf(
            jpy.copy(amount = 1000.0),
            jpy.copy(fileId = "a2~shopping", category = "Shopping", amount = 333.0),
            jpy.copy(fileId = "a2~health", category = "Health", amount = 167.0),
        )
        val out = convertSplit(rows, "CAD", 0.0092, FX_ECB)
        assertEquals(13.8, r2(out.sumOf { it.homeAmount!! }))
        assertEquals(3.06, out[1].homeAmount)
        assertEquals(1.54, out[2].homeAmount)
        assertEquals(9.2, out[0].homeAmount)
    }

    @Test
    fun `the base row takes the rounding remainder`() {
        val rows = listOf(
            jpy.copy(amount = 1.0),
            jpy.copy(fileId = "a2~x", amount = 1.0),
            jpy.copy(fileId = "a2~y", amount = 1.0),
        )
        val out = convertSplit(rows, "CAD", 0.3333, FX_ECB) // each part 0.33, total 1.00
        assertEquals(1.0, r2(out.sumOf { it.homeAmount!! }))
        assertEquals(0.34, out[0].homeAmount)
    }

    // --- saving keeps, clears and accepts exchange-rate fields

    private val today = LocalDate.of(2026, 12, 3)
    private val converted = applyRate(jpy, "CAD", 0.0092, FX_ECB)

    private fun edit(amount: Double = 1500.0, currency: String? = null, home: Double? = null, merchant: String = "Ramen") =
        SaveRequest(fileId = "a2", date = "2026-12-01", merchant = merchant, category = "Dining", amount = amount, currency = currency, homeAmount = home)

    @Test
    fun `an edit that leaves amount and currency alone keeps the rate`() {
        val out = assertIs<SaveDecision.Edit>(decideSave(edit(merchant = "Ramen Bar"), listOf(converted), today)).row
        assertEquals(13.8, out.homeAmount)
        assertEquals(FX_ECB, out.fxSource)
    }

    @Test
    fun `changing the amount or currency clears the rate`() {
        val a = assertIs<SaveDecision.Edit>(decideSave(edit(amount = 1600.0), listOf(converted), today)).row
        assertNull(a.homeAmount)
        assertTrue(needsRate(a, "CAD"))
        val c = assertIs<SaveDecision.Edit>(decideSave(edit(currency = "THB"), listOf(converted), today)).row
        assertNull(c.homeAmount)
    }

    @Test
    fun `a home amount typed from a statement is kept as manual`() {
        val out = assertIs<SaveDecision.Edit>(decideSave(edit(home = 14.25), listOf(converted), today)).row
        assertEquals(14.25, out.homeAmount)
        assertEquals(FX_MANUAL, out.fxSource)
        assertEquals("CAD", out.homeCurrency)
        assertFalse(needsRate(out, "CAD"))
        // typing it again unchanged is no change
        assertIs<SaveDecision.Unchanged>(decideSave(edit(home = 14.25), listOf(out), today))
    }

    @Test
    fun `a typed home amount follows the sign of a return and is ignored for home rows`() {
        val ret = assertIs<SaveDecision.Edit>(decideSave(edit(amount = -1500.0, home = 14.25), listOf(converted), today)).row
        assertEquals(-14.25, ret.homeAmount)
        val homeEdit = SaveRequest(fileId = "a1", date = "2026-12-01", merchant = "Cafe", category = "Dining", amount = 10.0, homeAmount = 99.0)
        assertIs<SaveDecision.Unchanged>(decideSave(homeEdit, listOf(cad), today))
    }

    @Test
    fun `a new foreign expense can be added with a typed home amount`() {
        val req = SaveRequest(clientId = "client-0009", date = "2026-12-02", merchant = "Ramen", category = "Dining", amount = 1500.0, currency = "JPY", homeAmount = 14.0)
        val row = assertIs<SaveDecision.Add>(decideSave(req, emptyList(), today)).row
        assertEquals(14.0, spendAmount(row, "CAD"))
    }
}
