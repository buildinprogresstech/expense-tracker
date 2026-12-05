package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SplitTest {
    private val categories = knownCategories(DEFAULT_CATEGORIES, emptyList())
    private val ON = TaxRegions.ONTARIO

    @Test
    fun `the full rate is the region's own`() {
        val items = listOf(SplitItem("Lamp", 100.0, Tax.HST, "Shopping"), SplitItem("Bread", 50.0, Tax.NONE, "Groceries"))
        val bc = computeSplit(items, "Groceries", total = 162.0, receiptTax = null, region = TaxRegions.byId("BC")!!)
        assertEquals(listOf(CategoryAmount("Shopping", 112.0)), bc.others)
        val qc = computeSplit(items, "Groceries", total = 164.98, receiptTax = null, region = TaxRegions.byId("QC")!!)
        assertEquals(114.98, qc.others.single().amount)
    }

    @Test
    fun `in a GST-only region a stored GST answer is the one rate, and the user is asked for GST or no tax`() {
        val ab = TaxRegions.byId("AB")!!
        val items = listOf(SplitItem("Book", 20.0, Tax.GST, "Shopping"), SplitItem("Pen", 10.0, null, "Groceries"))
        val r = computeSplit(items, "Groceries", total = 31.0, receiptTax = null, region = ab)
        assertEquals(21.0, r.itemAmounts[0])
        assertEquals(listOf("Pick GST or no tax for 1 item"), r.errors)
    }

    @Test
    fun `GST and HST items share the printed tax exactly`() {
        // Verified by hand on a real receipt: 17.99 x 5 % + 12.99 x 13 % = 2.59, the printed tax.
        val items = listOf(
            SplitItem("Crewneck", 17.99, Tax.GST, "Shopping"),
            SplitItem("Tape", 12.99, Tax.HST, "Shopping"),
            SplitItem("Groceries", 40.00, Tax.NONE, "Groceries"),
        )
        val r = computeSplit(items, "Groceries", total = 73.57, receiptTax = 2.59, region = ON, categories = categories)
        assertTrue(r.ok, r.errors.toString())
        assertEquals(listOf(CategoryAmount("Shopping", 33.57)), r.others)
        assertEquals(40.00, r.remainder)
        assertEquals(73.57, r.itemsTotal)
        assertTrue(r.scaledToReceipt)
        assertFalse(r.scaleWarning)
    }

    @Test
    fun `plain rates when the receipt has no tax`() {
        val items = listOf(
            SplitItem("Diapers", 25.00, Tax.GST, "Shopping"),
            SplitItem("Shampoo", 20.00, Tax.HST, "Health"),
            SplitItem("Milk", 10.00, Tax.NONE, "Groceries"),
        )
        val r = computeSplit(items, "Groceries", total = 58.85, receiptTax = null, region = ON, categories = categories)
        assertTrue(r.ok, r.errors.toString())
        assertEquals(1.0, r.scale)
        assertFalse(r.scaledToReceipt)
        assertEquals(listOf(CategoryAmount("Shopping", 26.25), CategoryAmount("Health", 22.60)), r.others)
        assertEquals(10.00, r.remainder)
    }

    @Test
    fun `printed tax is scaled over the taxed items`() {
        // Expected tax 100 x 13 % = 13.00, printed 13.65 -> scale 1.05.
        val items = listOf(SplitItem("Drill", 100.0, Tax.HST, "Home Improvement"), SplitItem("Bread", 5.0, Tax.NONE, "Groceries"))
        val r = computeSplit(items, "Groceries", total = 118.65, receiptTax = 13.65, region = ON, categories = categories)
        assertEquals(1.05, r2(r.scale))
        assertEquals(113.65, r.others.single().amount)
        assertEquals(5.00, r.remainder)
    }

    @Test
    fun `warns when the tax answers are more than 15 percent off`() {
        val items = listOf(SplitItem("A", 100.0, Tax.HST, "Shopping"), SplitItem("B", 50.0, Tax.NONE, "Groceries"))
        val r = computeSplit(items, "Groceries", total = 155.0, receiptTax = 5.0, region = ON, categories = categories)
        assertTrue(r.scaleWarning)
    }

    @Test
    fun `refuses a split larger than the receipt`() {
        val items = listOf(SplitItem("TV", 500.0, Tax.NONE, "Shopping"), SplitItem("Milk", 5.0, Tax.NONE, "Groceries"))
        val r = computeSplit(items, "Groceries", total = 100.0, receiptTax = null, region = ON, categories = categories)
        assertFalse(r.ok)
        assertTrue(r.errors.any { "more than the receipt total" in it })
    }

    @Test
    fun `refuses moving everything out of the receipt's category`() {
        val items = listOf(SplitItem("Shirt", 20.0, Tax.NONE, "Shopping"))
        val r = computeSplit(items, "Groceries", total = 20.0, receiptTax = null, region = ON, categories = categories)
        assertTrue(r.errors.any { "Nothing would be left in Groceries" in it })
    }

    @Test
    fun `refuses a split category that only holds a discount`() {
        val items = listOf(SplitItem("Coupon", -3.0, Tax.NONE, "Shopping"), SplitItem("Milk", 10.0, Tax.NONE, "Groceries"))
        val r = computeSplit(items, "Groceries", total = 7.0, receiptTax = null, region = ON, categories = categories)
        assertTrue(r.errors.any { it.startsWith("Shopping would be -$3.00") })
    }

    @Test
    fun `unanswered tax, empty names, zero prices and unknown categories are errors`() {
        val items = listOf(
            SplitItem("", 5.0, Tax.NONE, "Groceries"),
            SplitItem("Thing", 0.0, Tax.NONE, "Groceries"),
            SplitItem("Gadget", 10.0, null, "Gizmos"),
            SplitItem("Other gadget", 10.0, null, "Groceries"),
        )
        val r = computeSplit(items, "Groceries", total = 50.0, receiptTax = null, region = ON, categories = categories)
        assertEquals(2, r.unknownTax)
        assertTrue("Every item needs a name" in r.errors)
        assertTrue("An item has no price" in r.errors)
        assertTrue("Unknown category: Gizmos" in r.errors)
        assertTrue("Pick HST, GST or no tax for 2 items" in r.errors)
    }

    @Test
    fun `legacy taxed flags map to HST and none`() {
        assertEquals(Tax.HST, Tax.fromLegacy(true))
        assertEquals(Tax.NONE, Tax.fromLegacy(false))
        assertEquals(null, Tax.fromLegacy(null))
        assertEquals(Tax.GST, Tax.of(" GST "))
        assertEquals(null, Tax.of("pst"))
    }

    // --- planSplit: turning a split into row changes ---

    private val day = LocalDate.of(2026, 12, 3)
    private val receipt = Expense("app-abc", day, "Costco", "Groceries", 73.57, sourceFile = "receipt.jpg")

    @Test
    fun `plan writes the remainder and one row per split category`() {
        val items = listOf(
            SplitItem("Crewneck", 17.99, Tax.GST, "shopping"),
            SplitItem("Tape", 12.99, Tax.HST, "Shopping"),
            SplitItem("Groceries", 40.00, Tax.NONE, "Groceries"),
        )
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-abc", listOf(receipt), items, receiptTax = 2.59, region = ON))
        assertEquals(listOf("app-abc", "app-abc~shopping"), plan.upserts.map { it.fileId })
        assertEquals(40.00, plan.upserts[0].amount)
        val part = plan.upserts[1]
        assertEquals("Shopping", part.category)
        assertEquals(33.57, part.amount)
        assertEquals("Split from Costco receipt: Crewneck, Tape", part.description)
        assertEquals("receipt.jpg", part.sourceFile)
        assertEquals(day, part.date)
        assertEquals(73.57, r2(plan.upserts.sumOf { it.amount }))
        assertTrue(plan.deleteIds.isEmpty())
    }

    @Test
    fun `moving everything back removes the split rows and restores the total`() {
        val rows = listOf(
            receipt.copy(amount = 40.00),
            receipt.copy(fileId = "app-abc~shopping", category = "Shopping", amount = 23.57),
            receipt.copy(fileId = "app-abc~health", category = "Health", amount = 10.00),
            receipt.copy(fileId = "app-abcd", amount = 5.00), // a different receipt that shares the prefix
        )
        val items = listOf(SplitItem("Everything", 73.57, Tax.NONE, "Groceries"))
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-abc~shopping", rows, items, receiptTax = null, region = ON))
        assertEquals(listOf("app-abc"), plan.upserts.map { it.fileId })
        assertEquals(73.57, plan.upserts.single().amount)
        assertEquals(listOf("app-abc~shopping", "app-abc~health"), plan.deleteIds)
    }

    @Test
    fun `refunds and unknown receipts can't be split`() {
        val refund = receipt.copy(amount = -10.0)
        val items = listOf(SplitItem("x", 1.0, Tax.NONE, "Shopping"))
        assertIs<SplitPlan.Rejected>(planSplit("app-abc", listOf(refund), items, null, ON))
        assertIs<SplitPlan.NotFound>(planSplit("app-zzz", listOf(receipt), items, null, ON))
        assertIs<SplitPlan.Rejected>(planSplit("  ", listOf(receipt), items, null, ON))
    }

    @Test
    fun `category slugs`() {
        assertEquals("home-improvement", categorySlug("Home Improvement"))
        assertEquals("kids-stuff", categorySlug(" Kids' Stuff! "))
    }

    // --- a foreign receipt that already has its home amount ---

    private val yen = Expense("app-yen", day, "Don Quijote", "Groceries", 1500.0, "JPY")
    private val yenItems = listOf(SplitItem("Shirt", 500.0, Tax.NONE, "Shopping"), SplitItem("Snack", 1000.0, Tax.NONE, "Groceries"))

    @Test
    fun `splitting a converted receipt shares its home amount between the rows`() {
        val done = applyRate(yen, "CAD", 0.0092, FX_FETCHED)
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-yen", listOf(done), yenItems, null, ON))
        assertEquals(listOf(1000.0, 500.0), plan.upserts.map { it.amount })
        assertEquals(13.8, r2(plan.upserts.sumOf { it.homeAmount!! }))
        assertEquals(listOf(9.2, 4.6), plan.upserts.map { it.homeAmount })
        assertTrue(plan.upserts.all { it.homeCurrency == "CAD" && it.fxSource == FX_FETCHED && it.fxRate == 0.0092 })
    }

    @Test
    fun `a typed statement amount is shared too and still adds up`() {
        val typed = yen.copy(homeAmount = 14.57, homeCurrency = "CAD", fxRate = 14.57 / 1500, fxSource = FX_MANUAL)
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-yen", listOf(typed), yenItems, null, ON))
        assertEquals(14.57, r2(plan.upserts.sumOf { it.homeAmount!! }))
        assertTrue(plan.upserts.all { it.fxSource == FX_MANUAL })
    }

    @Test
    fun `a receipt without a home amount splits without one`() {
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-yen", listOf(yen), yenItems, null, ON))
        assertTrue(plan.upserts.all { it.homeAmount == null && it.homeCurrency == null && it.fxRate == null && it.fxSource == "" })
    }

    @Test
    fun `a split that is split again keeps the total`() {
        val done = applyRate(yen, "CAD", 0.0092, FX_FETCHED)
        val first = assertIs<SplitPlan.Ok>(planSplit("app-yen", listOf(done), yenItems, null, ON)).upserts
        val again = listOf(SplitItem("Shirt", 700.0, Tax.NONE, "Shopping"), SplitItem("Snack", 800.0, Tax.NONE, "Groceries"))
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-yen", first, again, null, ON))
        assertEquals(listOf(800.0, 700.0), plan.upserts.map { it.amount })
        assertEquals(13.8, r2(plan.upserts.sumOf { it.homeAmount!! }))
    }

    @Test
    fun `if a row of the receipt has no home amount none is kept`() {
        val rows = listOf(applyRate(yen.copy(amount = 1000.0), "CAD", 0.0092, FX_FETCHED), yen.copy(fileId = "app-yen~shopping", amount = 500.0))
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-yen", rows, yenItems, null, ON))
        assertTrue(plan.upserts.all { it.homeAmount == null && it.fxSource == "" })
    }

    @Test
    fun `split rows keep the real rate, so a later settings save does not clear them`() {
        val vnd = Expense("app-vnd", day, "Pho", "Groceries", 98_765.0, "VND")
        val done = applyRate(vnd, "CAD", 0.000054, FX_MANUAL_RATE)
        val items = listOf(SplitItem("Beer", 20_000.0, Tax.NONE, "Dining"), SplitItem("Rice", 78_765.0, Tax.NONE, "Groceries"))
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-vnd", listOf(done), items, null, ON))
        assertTrue(plan.upserts.all { it.fxRate == 0.000054 })
        assertEquals(emptyList(), staleTypedRateRows(plan.upserts, AppSettings(fxManual = mapOf("VND" to 0.000054))))
    }

    @Test
    fun `a typed statement amount keeps a derived rate`() {
        val typed = yen.copy(homeAmount = 14.57, homeCurrency = "CAD", fxRate = 14.57 / 1500, fxSource = FX_MANUAL)
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-yen", listOf(typed), yenItems, null, ON))
        assertTrue(plan.upserts.all { it.fxRate != null && it.fxSource == FX_MANUAL })
    }

    @Test
    fun `rows in different currencies get no home amount`() {
        val done = applyRate(yen, "CAD", 0.0092, FX_FETCHED)
        val odd = done.copy(fileId = "app-yen~dining", currency = "USD", amount = 5.0)
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-yen", listOf(done, odd), yenItems, null, ON))
        assertTrue(plan.upserts.all { it.homeAmount == null })
    }

    // --- a receipt in another currency is split by share ---

    private val share = listOf(
        SplitItem("Ramen", 800.0, null, "Dining"),
        SplitItem("Gyoza", 300.0, null, "Dining"),
        SplitItem("Umbrella", 900.0, null, "Shopping"),
    )

    @Test
    fun `a foreign receipt shares the paid total by price, in its own decimals`() {
        val r = computeShareSplit(share, "Dining", 2200.0, "JPY", "CAD")
        assertTrue(r.ok)
        assertEquals(2200.0 / 2000.0, r.scale)
        assertEquals(listOf(CategoryAmount("Shopping", 990.0)), r.others)
        assertEquals(1210.0, r.remainder)
        assertEquals(listOf(880.0, 330.0, 990.0), r.itemAmounts)
    }

    @Test
    fun `a share split rounds yen to whole numbers`() {
        val items = listOf(SplitItem("A", 333.0, null, "Dining"), SplitItem("B", 333.0, null, "Shopping"), SplitItem("C", 334.0, null, "Dining"))
        val r = computeShareSplit(items, "Dining", 1001.0, "JPY", "CAD")
        assertEquals(333.0, r.others.single().amount)
        assertEquals(668.0, r.remainder)
    }

    @Test
    fun `rounding dust is never a reason to keep a row with no items in the receipt's own category`() {
        // 1000 over three equal items, none in Dining: 333 + 333 + 333 = 999 leaves 1 of dust ...
        val under = listOf("Shopping", "Travel", "Gifts").map { SplitItem(it, 100.0, null, it) }
        assertEquals(
            "Nothing would be left in Dining. If the whole receipt is another category, change it with Edit instead",
            computeShareSplit(under, "Dining", 1000.0, "JPY", "CAD").errors.single(),
        )
        // ... and shares of 333.6 / 333.6 / 332.8 round to 1001, which is not "more than the total" either.
        val over = listOf(SplitItem("A", 417.0, null, "Shopping"), SplitItem("B", 417.0, null, "Travel"), SplitItem("C", 416.0, null, "Gifts"))
        assertEquals(
            "Nothing would be left in Dining. If the whole receipt is another category, change it with Edit instead",
            computeShareSplit(over, "Dining", 1000.5, "JPY", "CAD").errors.single(),
        )
        // With an item in Dining the dust stays there and the rows add up.
        val ok = computeShareSplit(under + SplitItem("Tea", 100.0, null, "Dining"), "Dining", 1001.0, "JPY", "CAD")
        assertTrue(ok.ok)
        assertEquals(1001.0, ok.others.sumOf { it.amount } + ok.remainder)
    }

    @Test
    fun `a share split limits and messages use the receipt's currency`() {
        val big = listOf(SplitItem("Tour", 150_000.0, null, "Shopping"), SplitItem("Tea", 500.0, null, "Dining"))
        assertTrue(computeShareSplit(big, "Dining", 150_500.0, "KRW", "CAD").ok)
        val tooBig = listOf(SplitItem("Tour", 2e10, null, "Shopping"))
        assertTrue(computeShareSplit(tooBig, "Dining", 2e10, "KRW", "CAD").errors.contains("An item's price is too large"))
        val all = listOf(SplitItem("Tea", 500.0, null, "Shopping"))
        assertEquals(
            "Nothing would be left in Dining. If the whole receipt is another category, change it with Edit instead",
            computeShareSplit(all, "Dining", 500.0, "KRW", "CAD").errors.single(),
        )
        val over = computeShareSplit(listOf(SplitItem("Tea", 500.0, null, "Shopping"), SplitItem("Refund", -600.0, null, "Dining")), "Dining", 500.0, "THB", "CAD")
        assertTrue(over.errors.any { it.contains("฿") })
        assertTrue(over.errors.none { it.contains("$") })
    }

    @Test
    fun `a share split warns when the items are far from what was paid`() {
        assertFalse(computeShareSplit(share, "Dining", 2200.0, "JPY", "CAD").scaleWarning)
        assertTrue(computeShareSplit(share, "Dining", 3500.0, "JPY", "CAD").scaleWarning)
    }

    @Test
    fun `planSplit uses the share split for a foreign receipt, and tax rates for the home currency`() {
        val usd = Expense("app-usd", day, "Shop", "Dining", 22.0, "USD")
        val items = listOf(SplitItem("Meal", 10.0, null, "Dining"), SplitItem("Hat", 10.0, null, "Shopping"))
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-usd", listOf(usd), items, null, ON, home = "CAD"))
        assertEquals(listOf(11.0, 11.0), plan.upserts.map { it.amount })
        assertTrue(plan.upserts.all { it.currency == "USD" })
        // the same items for a home-currency receipt still need the tax answers
        val cad = usd.copy(currency = "CAD")
        assertIs<SplitPlan.Rejected>(planSplit("app-usd", listOf(cad), items, null, ON, home = "CAD"))
    }

    @Test
    fun `a blank currency on the receipt counts as the home currency`() {
        val cad = Expense("app-b", day, "Shop", "Dining", 22.0, "")
        val items = listOf(SplitItem("Meal", 10.0, Tax.NONE, "Dining"), SplitItem("Hat", 10.0, Tax.NONE, "Shopping"))
        val plan = assertIs<SplitPlan.Ok>(planSplit("app-b", listOf(cad), items, null, ON, home = "CAD"))
        assertFalse(plan.result.shared)
    }
}
