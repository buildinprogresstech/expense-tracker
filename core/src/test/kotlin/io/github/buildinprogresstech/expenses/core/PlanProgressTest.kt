package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlanProgressTest {
    private var nextFileId = 0

    private fun e(
        date: String,
        category: String,
        amount: Double,
        currency: String = "CAD",
        home: Double? = null,
    ) = Expense(
        fileId = "made-up-${nextFileId++}",
        date = LocalDate.parse(date),
        merchant = "Made-up store",
        category = category,
        amount = amount,
        currency = currency,
        homeAmount = home,
        homeCurrency = if (home != null) "CAD" else null,
    )

    private val today = LocalDate.parse("2027-01-02")
    private val dec = listOf(YearMonth.of(2026, 12))
    private val janToDec = (1..12).map { YearMonth.of(2026, it) }

    private fun monthsFrom(first: YearMonth): List<YearMonth> = (first.monthValue..12).map { YearMonth.of(2026, it) }

    @Test
    fun `monthly groceries 650 with 702 spent in dec is over by 52 with full bar`() {
        val expenses = listOf(
            e("2026-11-01", "Groceries", 500.0),
            e("2026-12-03", "Groceries", 400.0),
            e("2026-12-20", "groceries", 302.0),
        )
        val p = planProgress(listOf("Groceries"), mapOf("Groceries" to BudgetPlan(650.0)), expenses, "CAD", today).getValue("Groceries")
        assertEquals(dec, p.months)
        assertEquals(702.0, p.spent)
        assertEquals(650.0, p.budget)
        assertTrue(p.full)
        assertTrue(p.isOver)
        assertEquals(52.0, p.over)
        assertEquals(0.0, p.left)
        assertEquals(1f, p.fraction)
    }

    @Test
    fun `monthly 80 with 64 spent has left 16 and fraction 0_8 and exact spend is not over`() {
        val under = planProgress(
            listOf("Transport"),
            mapOf("Transport" to BudgetPlan(80.0)),
            listOf(e("2026-11-01", "Transport", 10.0), e("2026-12-05", "Transport", 64.0)),
            "CAD",
            today,
        ).getValue("Transport")
        assertEquals(64.0, under.spent)
        assertEquals(16.0, under.left)
        assertEquals(0.0, under.over)
        assertEquals(0.8f, under.fraction)
        assertFalse(under.isOver)

        val exact = planProgress(
            listOf("Transport"),
            mapOf("Transport" to BudgetPlan(80.0)),
            listOf(e("2026-11-01", "Transport", 10.0), e("2026-12-05", "Transport", 80.0)),
            "CAD",
            today,
        ).getValue("Transport")
        assertFalse(exact.isOver)
        assertEquals(0.0, exact.left)
        assertEquals(0.0, exact.over)
        assertEquals(1f, exact.fraction)
    }

    @Test
    fun `monthly with first expense on 2026-12-15 is omitted`() {
        val result = planProgress(
            listOf("Groceries"),
            mapOf("Groceries" to BudgetPlan(650.0)),
            listOf(e("2026-12-15", "Groceries", 100.0)),
            "CAD",
            today,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `yearly insurance 2400 with history before 2026 has 12 full months and sums them`() {
        val expenses = listOf(e("2025-12-20", "Seed", 5.0)) +
            (1..12).map { e("2026-%02d-05".format(it), "Insurance", 150.0 + it) }
        val p = planProgress(
            listOf("Insurance"),
            mapOf("Insurance" to BudgetPlan(2400.0, BudgetPeriod.YEARLY)),
            expenses,
            "CAD",
            today,
        ).getValue("Insurance")
        assertEquals(janToDec, p.months)
        assertTrue(p.full)
        assertEquals((1..12).sumOf { 150.0 + it }, p.spent)
        assertEquals(2400.0, p.budget)
    }

    @Test
    fun `yearly with first expense on 2026-06-15 counts only jul to dec and is partial`() {
        val expenses = listOf(
            e("2026-06-15", "Insurance", 1000.0), // June is not counted
            e("2026-07-05", "Insurance", 300.0),
            e("2026-10-12", "Insurance", 450.0),
        )
        val p = planProgress(
            listOf("Insurance"),
            mapOf("Insurance" to BudgetPlan(2400.0, BudgetPeriod.YEARLY)),
            expenses,
            "CAD",
            today,
        ).getValue("Insurance")
        assertEquals(monthsFrom(YearMonth.of(2026, 7)), p.months)
        assertEquals(6, p.months.size)
        assertFalse(p.full)
        assertEquals(750.0, p.spent)
    }

    @Test
    fun `yearly with first expense on 2026-12-10 is omitted`() {
        val result = planProgress(
            listOf("Insurance"),
            mapOf("Insurance" to BudgetPlan(2400.0, BudgetPeriod.YEARLY)),
            listOf(e("2026-12-10", "Insurance", 1200.0)),
            "CAD",
            today,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `no plan or zero plan is omitted and plan keys match ignoring case with listed spelling`() {
        val expenses = listOf(e("2026-11-01", "Groceries", 10.0), e("2026-12-05", "Groceries", 40.0))
        val result = planProgress(
            listOf("NoPlan", "Zero", "Tiny", "Groceries"),
            mapOf("zero" to BudgetPlan(0.0), "tiny" to BudgetPlan(0.004), "groceries" to BudgetPlan(100.0)),
            expenses,
            "CAD",
            today,
        )
        assertEquals(listOf("Groceries"), result.keys.toList())
        assertEquals(100.0, result.getValue("Groceries").budget)
        assertEquals(40.0, result.getValue("Groceries").spent)
    }

    @Test
    fun `foreign rows count at home amount and unlisted categories are ignored`() {
        val expenses = listOf(
            e("2026-11-01", "Travel", 1.0), // gives Dec history
            e("2026-12-04", "Groceries", 2000.0, currency = "JPY", home = 19.25), // converted counts
            e("2026-12-06", "Groceries", 3000.0, currency = "JPY"), // waiting for a rate counts 0
            e("2026-12-07", "Unlisted", 999.0), // unlisted ignored
            e("2026-11-15", "Groceries", 500.0), // outside Dec ignored
        )
        val p = planProgress(listOf("Groceries"), mapOf("Groceries" to BudgetPlan(80.0)), expenses, "CAD", today).getValue("Groceries")
        assertEquals(19.25, p.spent)
        assertEquals(60.75, p.left)
    }

    @Test
    fun `rounding sums 0_1 and 0_2 to 0_3 and treats 650_004 as not over 650`() {
        val cents = planProgress(
            listOf("Groceries"),
            mapOf("Groceries" to BudgetPlan(650.0)),
            listOf(e("2026-11-01", "Groceries", 1.0), e("2026-12-03", "Groceries", 0.1), e("2026-12-04", "Groceries", 0.2)),
            "CAD",
            today,
        ).getValue("Groceries")
        assertEquals(0.3, cents.spent)

        val justUnderCent = planProgress(
            listOf("Groceries"),
            mapOf("Groceries" to BudgetPlan(650.0)),
            listOf(e("2026-11-01", "Groceries", 1.0), e("2026-12-03", "Groceries", 650.004)),
            "CAD",
            today,
        ).getValue("Groceries")
        assertFalse(justUnderCent.isOver)
        assertEquals(0.0, justUnderCent.over)
        assertEquals(0.0, justUnderCent.left)
    }

    @Test
    fun `budgetedFirst puts budgeted categories first stably and returns input unchanged for empty plans`() {
        val categories = listOf("Groceries", "Dining", "Shopping", "Insurance")
        val plans = mapOf(
            "dining" to BudgetPlan(100.0),
            "insurance" to BudgetPlan(2400.0, BudgetPeriod.YEARLY),
            "shopping" to BudgetPlan(0.0),
        )
        assertEquals(listOf("Dining", "Insurance", "Groceries", "Shopping"), budgetedFirst(categories, plans))
        assertEquals(categories, budgetedFirst(categories, emptyMap()))
    }

    @Test
    fun `yearly first-expense boundaries pick covered months and monthly still shows for 1 covered month`() {
        val yearlyPlan = mapOf("Insurance" to BudgetPlan(1200.0, BudgetPeriod.YEARLY))

        val jun1 = planProgress(listOf("Insurance"), yearlyPlan, listOf(e("2026-06-01", "Insurance", 50.0)), "CAD", today).getValue("Insurance")
        assertEquals(monthsFrom(YearMonth.of(2026, 6)), jun1.months)
        assertEquals(7, jun1.months.size)
        assertFalse(jun1.full)
        assertEquals(50.0, jun1.spent)

        val jan1 = planProgress(listOf("Insurance"), yearlyPlan, listOf(e("2026-01-01", "Insurance", 50.0)), "CAD", today).getValue("Insurance")
        assertEquals(janToDec, jan1.months)
        assertTrue(jan1.full)
        assertEquals(50.0, jan1.spent)

        val jan2 = planProgress(
            listOf("Insurance"),
            yearlyPlan,
            listOf(e("2026-01-02", "Insurance", 1000.0), e("2026-03-05", "Insurance", 40.0)),
            "CAD",
            today,
        ).getValue("Insurance")
        assertEquals(monthsFrom(YearMonth.of(2026, 2)), jan2.months)
        assertEquals(11, jan2.months.size)
        assertFalse(jan2.full)
        assertEquals(40.0, jan2.spent)

        val dec1 = planProgress(
            listOf("Insurance"),
            mapOf("Insurance" to BudgetPlan(1200.0, BudgetPeriod.YEARLY), "MonthlyInsurance" to BudgetPlan(100.0)),
            listOf(e("2026-12-01", "Insurance", 30.0)),
            "CAD",
            today,
        )
        val yearlyDec = dec1.getValue("Insurance")
        assertEquals(dec, yearlyDec.months)
        assertEquals(1, yearlyDec.months.size)
        assertFalse(yearlyDec.full)
        assertEquals(30.0, yearlyDec.spent)
    }

    @Test
    fun `a single covered month shows a monthly plan too`() {
        val result = planProgress(
            listOf("Groceries", "Insurance"),
            mapOf("Groceries" to BudgetPlan(100.0), "Insurance" to BudgetPlan(1200.0, BudgetPeriod.YEARLY)),
            listOf(e("2026-12-01", "Insurance", 30.0), e("2026-12-05", "Groceries", 45.0)),
            "CAD",
            today,
        )
        assertEquals(dec, result.getValue("Groceries").months)
        assertTrue(result.getValue("Groceries").full)
        assertEquals(45.0, result.getValue("Groceries").spent)
        assertEquals(30.0, result.getValue("Insurance").spent)
        assertFalse(result.getValue("Insurance").full)
    }

    @Test
    fun `no history for rows only in 2027 or no expenses gives an empty map`() {
        val categories = listOf("Groceries", "Insurance")
        val plans = mapOf("Groceries" to BudgetPlan(100.0), "Insurance" to BudgetPlan(1200.0, BudgetPeriod.YEARLY))
        assertTrue(planProgress(categories, plans, listOf(e("2027-01-01", "Groceries", 50.0)), "CAD", today).isEmpty())
        assertTrue(planProgress(categories, plans, listOf(e("2027-02-01", "Groceries", 50.0)), "CAD", today).isEmpty())
        assertTrue(planProgress(categories, plans, emptyList(), "CAD", today).isEmpty())
    }

    @Test
    fun `history from another category gives zero spent and whole budget left`() {
        val p = planProgress(
            listOf("Groceries"),
            mapOf("Groceries" to BudgetPlan(80.0)),
            listOf(e("2026-11-01", "Dining", 50.0)),
            "CAD",
            today,
        ).getValue("Groceries")
        assertEquals(dec, p.months)
        assertEquals(0.0, p.spent)
        assertEquals(80.0, p.left)
        assertFalse(p.isOver)
        assertEquals(0f, p.fraction)
    }

    @Test
    fun `net refund gives negative spent full budget plus refund left and zero fraction`() {
        val p = planProgress(
            listOf("Groceries"),
            mapOf("Groceries" to BudgetPlan(80.0)),
            listOf(e("2026-11-01", "Groceries", 30.0), e("2026-12-03", "Groceries", 25.0), e("2026-12-10", "Groceries", -45.0)),
            "CAD",
            today,
        ).getValue("Groceries")
        assertEquals(-20.0, p.spent)
        assertEquals(100.0, p.left)
        assertEquals(0f, p.fraction)
        assertFalse(p.isOver)
        assertEquals(0.0, p.over)
    }
}
