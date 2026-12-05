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
        val done = applyRate(jpy, "CAD", 0.0092, FX_FETCHED)
        assertEquals(13.8, done.homeAmount)
        assertEquals(13.8, spendAmount(done, "CAD"))
        assertFalse(needsRate(done, "CAD"))
    }

    @Test
    fun `a returned foreign purchase converts with the same sign`() {
        assertEquals(-13.8, applyRate(jpy.copy(amount = -1500.0), "CAD", 0.0092, FX_FETCHED).homeAmount)
    }

    @Test
    fun `changing the home currency makes converted rows wait again`() {
        val done = applyRate(jpy, "CAD", 0.0092, FX_FETCHED)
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
        val out = convertSplit(rows, "CAD", 0.0092, FX_FETCHED)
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
        val out = convertSplit(rows, "CAD", 0.3333, FX_FETCHED) // each part 0.33, total 1.00
        assertEquals(1.0, r2(out.sumOf { it.homeAmount!! }))
        assertEquals(0.34, out[0].homeAmount)
    }

    // --- saving keeps, clears and accepts exchange-rate fields

    private val today = LocalDate.of(2026, 12, 3)
    private val converted = applyRate(jpy, "CAD", 0.0092, FX_FETCHED)

    private fun edit(amount: Double = 1500.0, currency: String? = null, home: Double? = null, merchant: String = "Ramen") =
        SaveRequest(fileId = "a2", date = "2026-12-01", merchant = merchant, category = "Dining", amount = amount, currency = currency, homeAmount = home)

    @Test
    fun `an edit that leaves amount and currency alone keeps the rate`() {
        val out = assertIs<SaveDecision.Edit>(decideSave(edit(merchant = "Ramen Bar"), listOf(converted), today)).row
        assertEquals(13.8, out.homeAmount)
        assertEquals(FX_FETCHED, out.fxSource)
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

class FillRatesTest {
    private val d = LocalDate.of(2026, 11, 21)
    private val rate = FxQuote(0.0092, FX_FETCHED)
    private fun jpy(id: String, amount: Double, date: LocalDate = d) = Expense(id, date, "Ramen", "Dining", amount, "JPY")

    @Test
    fun `fills only rows that wait, and only when a rate is found`() {
        val cad = Expense("c1", d, "Cafe", "Dining", 5.0)
        val done = applyRate(jpy("j0", 100.0), "CAD", 0.01, FX_FETCHED)
        val rows = listOf(cad, done, jpy("j1", 1500.0), jpy("j2", 900.0, d.plusDays(1)))
        val out = fillRates(rows, "CAD") { date, cur -> if (date == d && cur == "JPY") rate else null }
        assertEquals(listOf("j1"), out.map { it.fileId })
        assertEquals(13.8, out.single().homeAmount)
        assertEquals(emptyList(), fillRates(rows, "CAD") { _, _ -> null })
    }

    @Test
    fun `a typed statement amount is never replaced`() {
        val typed = jpy("j1", 1500.0).copy(homeAmount = 14.5, homeCurrency = "CAD", fxSource = FX_MANUAL)
        assertEquals(emptyList(), fillRates(listOf(typed), "CAD") { _, _ -> rate })
        // in an old home currency it waits like any other row
        assertEquals(1, fillRates(listOf(typed), "USD") { _, _ -> rate }.size)
    }

    @Test
    fun `a split receipt is converted together and adds up`() {
        val rows = listOf(jpy("j1", 1000.0), jpy("j1~shopping", 333.0), jpy("j1~health", 167.0))
        val out = fillRates(rows, "CAD") { _, _ -> rate }
        assertEquals(3, out.size)
        assertEquals(13.8, r2(out.sumOf { it.homeAmount!! }))
    }

    @Test
    fun `a home currency change refills rows from the old one`() {
        val old = applyRate(jpy("j1", 1500.0), "CAD", 0.0092, FX_FETCHED)
        val out = fillRates(listOf(old), "USD") { _, _ -> FxQuote(0.0067, FX_FETCHED) }.single()
        assertEquals("USD", out.homeCurrency)
        assertEquals(10.05, out.homeAmount)
    }
}

class FxRateTextTest {
    @Test
    fun `typed rates accept a comma and refuse zero, negatives and words`() {
        assertEquals(0.043, parseFxRate(" 0,043 "))
        assertEquals(0.000054, parseFxRate("0.000054"))
        assertNull(parseFxRate("0"))
        assertNull(parseFxRate("-1"))
        assertNull(parseFxRate("abc"))
        assertNull(parseFxRate("NaN"))
    }

    @Test
    fun `rates are written in full`() {
        assertEquals("0.000054", fxRateText(0.000054))
        assertEquals("1", fxRateText(1.0))
        assertEquals("1 VND = 0.000054 CAD", fxRateLine("VND", 0.000054, "CAD"))
    }
}

class TypedRateChangeTest {
    private val d = LocalDate.of(2026, 11, 21)
    private val vnd = Expense("v1", d, "Pho", "Dining", 2_500_000.0, "VND")
    private val typed = applyRate(vnd, "CAD", 0.000054, FX_MANUAL_RATE)
    private val fetched = applyRate(vnd.copy(fileId = "v2"), "CAD", 0.000055, FX_FETCHED)
    private val cad = Expense("c1", d, "Cafe", "Dining", 5.0)

    @Test
    fun `rows converted with a typed rate are redone when it is corrected or removed`() {
        val rows = listOf(typed, fetched, cad)
        assertEquals(emptyList(), staleTypedRateRows(rows, AppSettings(fxManual = mapOf("VND" to 0.000054))))
        val fixed = staleTypedRateRows(rows, AppSettings(fxManual = mapOf("VND" to 0.0000541)))
        assertEquals(listOf("v1"), fixed.map { it.fileId })
        assertTrue(needsRate(fixed.single(), "CAD"))
        assertEquals("", fixed.single().fxSource)
        assertEquals(listOf("v1"), staleTypedRateRows(rows, AppSettings()).map { it.fileId })
    }

    @Test
    fun `fetched rows and typed statement amounts are never touched`() {
        val statement = vnd.copy(fileId = "v3", homeAmount = 140.0, homeCurrency = "CAD", fxRate = 140.0 / 2_500_000, fxSource = FX_MANUAL)
        assertEquals(emptyList(), staleTypedRateRows(listOf(fetched, statement), AppSettings()))
    }

    @Test
    fun `typed rates typed for the old home currency are dropped when it changes`() {
        val old = AppSettings(currency = "CAD", fxManual = mapOf("VND" to 0.000054, "USD" to 1.37))
        // the screen sends back the same rates with the new home currency
        val same = reconcileFx(old, old.copy(currency = "USD"))
        assertEquals(emptyMap(), same.fxManual)
        // a rate typed in the same save is kept
        val typedNow = reconcileFx(old, old.copy(currency = "EUR", fxManual = old.fxManual + ("THB" to 0.025)))
        assertEquals(mapOf("THB" to 0.025), typedNow.fxManual)
        // no change of currency, no change of rates
        assertEquals(old, reconcileFx(old, old))
    }

    @Test
    fun `a typed rate for the new home currency is dropped, not refused`() {
        val s = AppSettings(currency = "USD", fxManual = mapOf("USD" to 1.37, "VND" to 0.00004)).normalized()
        assertEquals(mapOf("VND" to 0.00004), s.fxManual)
        assertEquals(emptyList(), validateSettings(s))
    }
}

class SpendTotalTest {
    private val d = LocalDate.of(2026, 11, 21)
    private val cad = Expense("c1", d, "Cafe", "Dining", 5.5)
    private val refund = Expense("c2", d, "Shop", "Shopping", -2.25)
    private val yen = Expense("j1", d, "Ramen", "Dining", 1500.0, "JPY")

    @Test
    fun `a waiting foreign row is not counted and is reported`() {
        val rows = listOf(cad, refund, yen)
        assertEquals(3.25, spendTotal(rows, "CAD"))
        assertEquals(1, waitingCount(rows, "CAD"))
    }

    @Test
    fun `a converted row counts at its home amount, not its own`() {
        val rows = listOf(cad, applyRate(yen, "CAD", 0.0092, FX_FETCHED))
        assertEquals(19.3, spendTotal(rows, "CAD"))
        assertEquals(0, waitingCount(rows, "CAD"))
    }

    @Test
    fun `amounts in an old home currency wait again`() {
        val rows = listOf(applyRate(yen, "CAD", 0.0092, FX_FETCHED))
        assertEquals(0.0, spendTotal(rows, "USD"))
        assertEquals(1, waitingCount(rows, "USD"))
    }
}
