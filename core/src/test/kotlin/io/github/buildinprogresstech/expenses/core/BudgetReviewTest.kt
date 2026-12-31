package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BudgetReviewTest {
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

    @Test
    fun `threshold from meta defaults to 15 and maps off to null`() {
        assertEquals(15, reviewThresholdFromMeta(null))
        assertEquals(null, reviewThresholdFromMeta("off"))
        assertEquals(null, reviewThresholdFromMeta("Off"))
        assertEquals(20, reviewThresholdFromMeta("20"))
        assertEquals(15, reviewThresholdFromMeta("7"))
        assertEquals(15, reviewThresholdFromMeta("abc"))
    }

    @Test
    fun `threshold to meta round-trips every allowed value and off`() {
        for (t in REVIEW_THRESHOLDS) {
            assertEquals(t, reviewThresholdFromMeta(reviewThresholdToMeta(t)))
        }
        assertEquals("off", reviewThresholdToMeta(null))
        assertEquals(null, reviewThresholdFromMeta(reviewThresholdToMeta(null)))
    }

    @Test
    fun `threshold problem is null only for allowed values`() {
        assertNotNull(reviewThresholdProblem(7))
        assertNull(reviewThresholdProblem(null))
        assertNull(reviewThresholdProblem(15))
    }

    @Test
    fun `full months before gives the previous calendar months oldest first`() {
        assertEquals(
            listOf(YearMonth.of(2026, 9), YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
            fullMonthsBefore(LocalDate.parse("2026-12-10"), 3),
        )
        assertEquals(
            listOf(YearMonth.of(2026, 12)),
            fullMonthsBefore(LocalDate.parse("2027-01-01"), 1),
        )
    }

    @Test
    fun `monthly spend sums by month and category with home amounts and refunds`() {
        val months = listOf(YearMonth.of(2026, 9), YearMonth.of(2026, 10))
        val categories = listOf("Dining", "Groceries", "Empty")
        val expenses = listOf(
            e("2026-09-05", "dining", 100.0),
            e("2026-09-15", "DINING", 50.25),
            e("2026-10-02", "Dining", 80.0),
            e("2026-09-20", "dining", -20.25), // refund subtracts
            e("2026-09-08", "Dining", 1000.0, currency = "JPY", home = 13.8), // converted JPY counts its home amount
            e("2026-09-09", "Dining", 2000.0, currency = "JPY"), // waiting for a rate counts 0
            e("2026-09-10", "Other", 999.0), // unlisted category ignored
            e("2026-08-31", "Dining", 500.0), // outside window ignored
            e("2026-09-12", "Groceries", 0.1),
            e("2026-09-13", "Groceries", 0.2),
        )
        val result = monthlySpend(expenses, categories, "CAD", months)
        assertEquals(listOf("Dining", "Groceries", "Empty"), result.keys.toList())
        assertEquals(listOf(143.8, 80.0), result["Dining"])
        assertEquals(listOf(0.3, 0.0), result["Groceries"])
        assertEquals(listOf(0.0, 0.0), result["Empty"])
    }

    @Test
    fun `median handles odd even and empty lists`() {
        assertEquals(640.0, median(listOf(640.0, 655.0, 612.0)))
        assertEquals(2.5, median(listOf(1.0, 2.0, 3.0, 4.0)))
        assertEquals(0.0, median(emptyList()))
    }

    @Test
    fun `round up suggestion rounds up to 10 below 1000 and 50 above`() {
        assertEquals(610.0, roundUpSuggestion(607.83))
        assertEquals(100.0, roundUpSuggestion(95.0))
        assertEquals(610.0, roundUpSuggestion(610.0))
        assertEquals(1250.0, roundUpSuggestion(1234.0))
        assertEquals(1250.0, roundUpSuggestion(1250.0))
        assertEquals(0.0, roundUpSuggestion(0.0))
    }

    @Test
    fun `has history needs an expense on or before the first day of the window`() {
        val months = fullMonthsBefore(LocalDate.parse("2026-12-10"), 3) // starts 2026-09-01
        assertTrue(hasHistory(listOf(e("2026-09-01", "Dining", 10.0)), months))
        assertFalse(hasHistory(listOf(e("2026-09-02", "Dining", 10.0)), months))
        assertFalse(hasHistory(emptyList(), months))
    }

    @Test
    fun `hidden categories are lower-case keys with dates after today`() {
        val today = LocalDate.parse("2026-12-10")
        val stored = mapOf(
            "Dining" to "2026-12-11",
            "Transport" to "2026-12-10",
            "Groceries" to "2026-12-01",
            "Travel" to "junk",
        )
        assertEquals(setOf("dining"), hiddenCategories(stored, today))
    }

    @Test
    fun `show plan nudge needs 30 days no budgets or income and not dismissed`() {
        val today = LocalDate.parse("2026-12-30")
        val thirtyDaysAgo = today.minusDays(30)
        val twentyNineDaysAgo = today.minusDays(29)
        assertTrue(showPlanNudge(thirtyDaysAgo, today, hasBudgets = false, hasIncome = false, dismissed = false))
        assertFalse(showPlanNudge(twentyNineDaysAgo, today, hasBudgets = false, hasIncome = false, dismissed = false))
        assertFalse(showPlanNudge(thirtyDaysAgo, today, hasBudgets = true, hasIncome = false, dismissed = false))
        assertFalse(showPlanNudge(thirtyDaysAgo, today, hasBudgets = false, hasIncome = true, dismissed = false))
        assertFalse(showPlanNudge(thirtyDaysAgo, today, hasBudgets = false, hasIncome = false, dismissed = true))
        assertFalse(showPlanNudge(null, today, hasBudgets = false, hasIncome = false, dismissed = false))
    }

    @Test
    fun `last month spend keeps only non-zero values for the last full month`() {
        val today = LocalDate.parse("2026-12-10")
        val expenses = listOf(
            e("2026-11-05", "Dining", 682.4),
            e("2026-10-20", "Dining", 100.0), // not last month
            e("2026-11-08", "Transport", 50.0),
            e("2026-11-09", "Transport", -50.0), // nets to 0, dropped
        )
        assertEquals(
            mapOf("Dining" to 682.4),
            lastMonthSpend(expenses, listOf("Dining", "Transport", "Empty"), "CAD", today),
        )
    }

    private val reviewToday = LocalDate.parse("2026-12-10")

    /** A row before the 3-month window start (2026-09-01) so the whole-phone history check passes. */
    private fun seedHistory() = e("2026-08-15", "Seed", 10.0)

    private fun m3Expenses(category: String, amounts: List<Double>): List<Expense> {
        val months = fullMonthsBefore(reviewToday, 3)
        return amounts.mapIndexed { i, a -> e(months[i].atDay(5).toString(), category, a) }
    }

    private fun y12Expenses(category: String, amounts: List<Double>): List<Expense> {
        val months = fullMonthsBefore(reviewToday, 12)
        return amounts.mapIndexed { i, a -> e(months[i].atDay(5).toString(), category, a) }
    }

    @Test
    fun `over budget flags dining over threshold every month`() {
        val expenses = m3Expenses("Dining", listOf(640.0, 655.0, 612.0)) + seedHistory()
        val result = overBudget(listOf("Dining"), mapOf("Dining" to BudgetPlan(500.0)), expenses, "CAD", reviewToday, 15)
        assertEquals(1, result.size)
        val over = result.single()
        assertEquals("Dining", over.category)
        assertEquals(640.0, over.typical)
        assertEquals(640.0, over.suggested)
        assertEquals(140.0, over.raiseMonthly)
        assertEquals(fullMonthsBefore(reviewToday, 3), over.months)
        assertEquals(listOf(640.0, 655.0, 612.0), over.spent)
    }

    @Test
    fun `over budget at 50 percent is not flagged`() {
        val expenses = m3Expenses("Dining", listOf(640.0, 655.0, 612.0)) + seedHistory()
        assertTrue(overBudget(listOf("Dining"), mapOf("Dining" to BudgetPlan(500.0)), expenses, "CAD", reviewToday, 50).isEmpty())
    }

    @Test
    fun `over budget in only 2 of 3 months is not flagged`() {
        val expenses = m3Expenses("Dining", listOf(640.0, 655.0, 500.0)) + seedHistory()
        assertTrue(overBudget(listOf("Dining"), mapOf("Dining" to BudgetPlan(500.0)), expenses, "CAD", reviewToday, 15).isEmpty())
    }

    @Test
    fun `exactly at the threshold is not flagged`() {
        val expenses = m3Expenses("Dining", listOf(575.0, 575.0, 575.0)) + seedHistory()
        val plans = mapOf("Dining" to BudgetPlan(500.0))
        assertTrue(overBudget(listOf("Dining"), plans, expenses, "CAD", reviewToday, 15).isEmpty())
        // 300 * 1.15 in doubles is 344.999..., so 345 must compare exactly and not flag.
        val exact = m3Expenses("Food", listOf(345.0, 345.0, 345.0)) + seedHistory()
        assertTrue(overBudget(listOf("Food"), mapOf("Food" to BudgetPlan(300.0)), exact, "CAD", reviewToday, 15).isEmpty())
    }

    @Test
    fun `current month spending is ignored`() {
        val plans = mapOf("Dining" to BudgetPlan(500.0))
        // Huge current-month spend cannot rescue a category that was under budget in November.
        val withCurrent = m3Expenses("Dining", listOf(640.0, 655.0, 500.0)) +
            listOf(e("2026-12-05", "Dining", 9999.0)) + seedHistory()
        assertTrue(overBudget(listOf("Dining"), plans, withCurrent, "CAD", reviewToday, 15).isEmpty())
        // Current-month rows don't replace any of the 3 full months either.
        val flagged = m3Expenses("Dining", listOf(640.0, 655.0, 612.0)) +
            listOf(e("2026-12-05", "Dining", 1.0)) + seedHistory()
        assertEquals(1, overBudget(listOf("Dining"), plans, flagged, "CAD", reviewToday, 15).size)
    }

    @Test
    fun `no history flags nothing when rows exist only inside the window`() {
        val expenses = m3Expenses("Dining", listOf(640.0, 655.0, 612.0)) // earliest Sep 5 > Sep 1 window start
        assertTrue(overBudget(listOf("Dining"), mapOf("Dining" to BudgetPlan(500.0)), expenses, "CAD", reviewToday, 15).isEmpty())
    }

    @Test
    fun `null threshold returns nothing`() {
        val expenses = m3Expenses("Dining", listOf(640.0, 655.0, 612.0)) + seedHistory()
        assertTrue(overBudget(listOf("Dining"), mapOf("Dining" to BudgetPlan(500.0)), expenses, "CAD", reviewToday, null).isEmpty())
    }

    @Test
    fun `a category with no plan or plan zero or unlisted is never flagged`() {
        val expenses = m3Expenses("NoPlan", listOf(640.0, 655.0, 612.0)) +
            m3Expenses("Zero", listOf(640.0, 655.0, 612.0)) +
            m3Expenses("Unlisted", listOf(640.0, 655.0, 612.0)) + seedHistory()
        val plans = mapOf("Zero" to BudgetPlan(0.0), "Unlisted" to BudgetPlan(500.0))
        assertTrue(overBudget(listOf("NoPlan", "Zero"), plans, expenses, "CAD", reviewToday, 15).isEmpty())
    }

    @Test
    fun `yearly plan compares 12 month total against yearly plan`() {
        val plans = mapOf("Travel" to BudgetPlan(3200.0, BudgetPeriod.YEARLY))
        // 11 * 343 + 347 = 4120
        val overExpenses = y12Expenses("Travel", List(11) { 343.0 } + 347.0) + listOf(e("2025-12-01", "Seed", 1.0))
        val result = overBudget(listOf("Travel"), plans, overExpenses, "CAD", reviewToday, 15)
        assertEquals(1, result.size)
        val over = result.single()
        assertEquals(4120.0, over.typical)
        assertEquals(4120.0, over.spent.sum(), 0.0001)
        assertEquals(4150.0, over.suggested)
        assertEquals(79.17, over.raiseMonthly)
        assertEquals(fullMonthsBefore(reviewToday, 12), over.months)

        val underExpenses = y12Expenses("Travel", List(12) { 300.0 }) + listOf(e("2025-12-01", "Seed", 1.0)) // 3600 < 3680
        assertTrue(overBudget(listOf("Travel"), plans, underExpenses, "CAD", reviewToday, 15).isEmpty())
    }

    @Test
    fun `over budget results come in category list order and match plans ignoring case`() {
        val plans = mapOf(
            "travel" to BudgetPlan(3200.0, BudgetPeriod.YEARLY),
            "DINING" to BudgetPlan(500.0),
            "Snacks" to BudgetPlan(100.0),
        )
        val expenses = m3Expenses("Dining", listOf(640.0, 655.0, 612.0)) +
            m3Expenses("Snacks", listOf(200.0, 210.0, 220.0)) +
            y12Expenses("Travel", List(11) { 343.0 } + 347.0) + seedHistory() + e("2025-12-01", "Seed", 1.0)
        val result = overBudget(listOf("Snacks", "Missing", "Travel", "Dining"), plans, expenses, "CAD", reviewToday, 15)
        assertEquals(listOf("Snacks", "Travel", "Dining"), result.map { it.category })
        assertEquals(listOf(100.0, 3200.0, 500.0), result.map { it.plan.amount })
    }

    @Test
    fun `slack source for transport 200 with 92 98 95 has floor 100 and spare 100`() {
        val expenses = m3Expenses("Transport", listOf(92.0, 98.0, 95.0)) + seedHistory()
        val slacks = slackSources(listOf("Transport"), mapOf("Transport" to BudgetPlan(200.0)), expenses, "CAD", reviewToday, emptySet())
        assertEquals(listOf(Slack("Transport", 200.0, 95.0, 100.0)), slacks)
        assertEquals(100.0, slacks.single().spare)
    }

    @Test
    fun `housing 2000 with no rows is not a source even with history`() {
        // History passes because of the seeded row; Housing itself has no rows at all.
        val slacks = slackSources(
            listOf("Housing"),
            mapOf("Housing" to BudgetPlan(2000.0)),
            listOf(seedHistory()),
            "CAD",
            reviewToday,
            emptySet(),
        )
        assertTrue(slacks.isEmpty())
    }

    @Test
    fun `under in 2 months and over or zero or refund in 1 month is not a source`() {
        val plans = mapOf("Transport" to BudgetPlan(200.0))
        for (amounts in listOf(listOf(92.0, 250.0, 95.0), listOf(92.0, 0.0, 95.0), listOf(92.0, -20.0, 95.0))) {
            val expenses = m3Expenses("Transport", amounts) + seedHistory()
            assertTrue(slackSources(listOf("Transport"), plans, expenses, "CAD", reviewToday, emptySet()).isEmpty(), "$amounts")
        }
    }

    @Test
    fun `a yearly plan is not a source even when monthly spending is low`() {
        // Seeded history passes; monthly spend (40/50/60) is well under yearly 1200 / 12 = 100.
        val expenses = m3Expenses("Groceries", listOf(40.0, 50.0, 60.0)) + seedHistory()
        val plans = mapOf("Groceries" to BudgetPlan(1200.0, BudgetPeriod.YEARLY))
        assertTrue(slackSources(listOf("Groceries"), plans, expenses, "CAD", reviewToday, emptySet()).isEmpty())
    }

    @Test
    fun `slack sources exclude flagged categories in exclude`() {
        val expenses = m3Expenses("Transport", listOf(92.0, 98.0, 95.0)) + seedHistory()
        val slacks = slackSources(
            listOf("Transport"),
            mapOf("Transport" to BudgetPlan(200.0)),
            expenses,
            "CAD",
            reviewToday,
            exclude = setOf("transport"),
        )
        assertTrue(slacks.isEmpty())
    }

    @Test
    fun `savings categories in savings group are excluded from slacks and listed in savings`() {
        val categories = listOf("Dining", "Nest Egg", "Savings", "Buffer", "ExtraSave")
        val plans = mapOf(
            "Dining" to BudgetPlan(500.0),
            "Nest Egg" to BudgetPlan(700.0),
            "Savings" to BudgetPlan(300.0),
            "Buffer" to BudgetPlan(400.0),
            "ExtraSave" to BudgetPlan(200.0),
        )
        val groups = mapOf("Nest Egg" to "savings", "Buffer" to "Savings", "ExtraSave" to "SAVINGS")
        assertEquals(setOf("Nest Egg", "Buffer", "ExtraSave"), savingsCategories(groups))

        val expenses = m3Expenses("Dining", listOf(640.0, 655.0, 612.0)) +
            m3Expenses("Nest Egg", listOf(50.0, 60.0, 55.0)) +
            m3Expenses("Savings", listOf(20.0, 30.0, 25.0)) +
            m3Expenses("Buffer", listOf(30.0, 40.0, 35.0)) +
            m3Expenses("ExtraSave", listOf(10.0, 10.0, 10.0)) + seedHistory()
        val items = budgetReview(categories, plans, groups, expenses, "CAD", reviewToday, 15, emptySet())
        assertEquals(1, items.size)
        val item = items.single()
        assertTrue(item.slacks.isEmpty(), "savings categories must not be slacks: ${item.slacks}")
        // At most 2 savings, in category-list order; plain category named "Savings" counts without a group entry.
        assertEquals(listOf("Nest Egg", "Savings"), item.savings.map { it.category })
        // Savings is never preselected; with no ordinary slack OnlyRaise wins.
        assertEquals(ReviewChoice.OnlyRaise, item.preselected)
    }

    @Test
    fun `slack order is larger spare first and ties go to list order`() {
        val categories = listOf("C", "A", "B", "ZeroSpare", "Tight")
        val plans = mapOf("A" to BudgetPlan(200.0), "B" to BudgetPlan(200.0), "C" to BudgetPlan(200.0), "ZeroSpare" to BudgetPlan(200.0), "Tight" to BudgetPlan(100.0))
        val all = m3Expenses("A", listOf(50.0, 50.0, 50.0)) + // floor 50 → spare 150
            m3Expenses("B", listOf(100.0, 100.0, 100.0)) + // floor 100 → spare 100
            m3Expenses("C", listOf(100.0, 100.0, 100.0)) + // floor 100 → spare 100
            m3Expenses("ZeroSpare", listOf(100.0, 100.0, 100.0)) + // floor 100 → spare 100
            m3Expenses("Tight", listOf(95.0, 95.0, 95.0)) + // floor 100 → spare 0, dropped
            seedHistory()
        val slacks = slackSources(categories, plans, all, "CAD", reviewToday, emptySet())
        assertEquals(listOf("A", "C", "B", "ZeroSpare"), slacks.map { it.category })
    }

    @Test
    fun `budget review keeps top 3 slacks and never preselects savings or hidden categories`() {
        val categories = listOf("Dining", "Snacks", "A", "B", "C", "D", "Savings")
        val plans = mapOf(
            "Dining" to BudgetPlan(500.0),
            "Snacks" to BudgetPlan(200.0),
            "A" to BudgetPlan(200.0),
            "B" to BudgetPlan(200.0),
            "C" to BudgetPlan(200.0),
            "D" to BudgetPlan(200.0),
            "Savings" to BudgetPlan(700.0),
        )
        val expenses = m3Expenses("Dining", listOf(640.0, 655.0, 612.0)) +
            m3Expenses("Snacks", listOf(260.0, 270.0, 250.0)) +
            m3Expenses("A", listOf(40.0, 40.0, 40.0)) + // spare 160
            m3Expenses("B", listOf(60.0, 60.0, 60.0)) + // spare 140
            m3Expenses("C", listOf(80.0, 80.0, 80.0)) + // spare 120
            m3Expenses("D", listOf(90.0, 90.0, 90.0)) + // floor 90 → spare 110
            m3Expenses("Savings", listOf(10.0, 10.0, 10.0)) + seedHistory()
        val items = budgetReview(categories, plans, emptyMap(), expenses, "CAD", reviewToday, 15, hidden = setOf("dining"))
        // Hidden Dining is left out, and flagged categories (Dining included though hidden) never appear as slacks.
        assertEquals(listOf("Snacks"), items.map { it.over.category })
        val item = items.single()
        assertEquals(listOf("A", "B", "C"), item.slacks.map { it.category })
        assertEquals(ReviewChoice.FromCategory(item.slacks.first()), item.preselected)
        assertTrue(item.preselected !is ReviewChoice.FromSavings)
        assertEquals(listOf("Savings"), item.savings.map { it.category })

        // With no ordinary slack available, preselected falls back to OnlyRaise even when savings exist.
        val onlySavingsPlans = plans - setOf("A", "B", "C", "D")
        val noSlackExpenses = m3Expenses("Dining", listOf(640.0, 655.0, 612.0)) +
            m3Expenses("Savings", listOf(10.0, 10.0, 10.0)) + seedHistory()
        val noSlack = budgetReview(listOf("Dining", "Savings"), onlySavingsPlans, emptyMap(), noSlackExpenses, "CAD", reviewToday, 15, emptySet())
        assertEquals(1, noSlack.size)
        assertTrue(noSlack.single().slacks.isEmpty())
        assertEquals(listOf("Savings"), noSlack.single().savings.map { it.category })
        assertEquals(ReviewChoice.OnlyRaise, noSlack.single().preselected)
    }

    private fun diningOver(): OverBudget = OverBudget(
        category = "Dining",
        plan = BudgetPlan(500.0),
        months = fullMonthsBefore(reviewToday, 3),
        spent = listOf(640.0, 655.0, 612.0),
        typical = 640.0,
        suggested = 640.0,
    )

    private val transportSlack = Slack("Transport", budget = 200.0, typical = 95.0, floor = 100.0)

    @Test
    fun `plan raise from category with partial cover nets the uncovered part`() {
        val p = planRaise(diningOver(), ReviewChoice.FromCategory(transportSlack), left = 197.0, totalPlanned = 2353.0)
        assertEquals(linkedMapOf("Dining" to 640.0, "Transport" to 100.0), p.changes)
        assertEquals(100.0, p.taken)
        assertEquals(40.0, p.net)
        assertEquals(197.0, p.leftBefore)
        assertEquals(157.0, p.leftAfter)
        assertEquals(2353.0, p.totalBefore)
        assertEquals(2393.0, p.totalAfter)
    }

    @Test
    fun `plan raise from monthly savings takes the need and changes only the two budgets`() {
        val p = planRaise(
            diningOver(),
            ReviewChoice.FromSavings("Savings", BudgetPlan(700.0)),
            left = 197.0,
            totalPlanned = 2353.0,
        )
        assertEquals(linkedMapOf("Dining" to 640.0, "Savings" to 560.0), p.changes)
        assertEquals(140.0, p.taken)
        assertEquals(0.0, p.net)
        assertEquals(197.0, p.leftBefore)
        assertEquals(197.0, p.leftAfter)
        assertEquals(2353.0, p.totalBefore)
        assertEquals(2353.0, p.totalAfter)
    }

    @Test
    fun `plan raise from yearly savings writes a yearly amount and caps at monthly budget`() {
        val p = planRaise(
            diningOver(),
            ReviewChoice.FromSavings("Savings", BudgetPlan(8400.0, BudgetPeriod.YEARLY)),
            left = 197.0,
            totalPlanned = 2353.0,
        )
        assertEquals(linkedMapOf("Dining" to 640.0, "Savings" to 6720.0), p.changes)
        assertEquals(140.0, p.taken)
        assertEquals(0.0, p.net)

        // Monthly equivalent of yearly 1000 is 83.33 < 140 need → taken 83.33, yearly amount becomes 0.
        val capped = planRaise(
            diningOver(),
            ReviewChoice.FromSavings("Savings", BudgetPlan(1000.0, BudgetPeriod.YEARLY)),
            left = 197.0,
            totalPlanned = 2353.0,
        )
        assertEquals(linkedMapOf("Dining" to 640.0, "Savings" to 0.0), capped.changes)
        assertEquals(83.33, capped.taken)
        assertEquals(56.67, capped.net)
    }

    @Test
    fun `plan raise only raise raises total and lowers left`() {
        val p = planRaise(diningOver(), ReviewChoice.OnlyRaise, left = 100.0, totalPlanned = 2353.0)
        assertEquals(mapOf("Dining" to 640.0), p.changes)
        assertEquals(0.0, p.taken)
        assertEquals(140.0, p.net)
        assertEquals(100.0, p.leftBefore)
        assertEquals(-40.0, p.leftAfter)
        assertEquals(2353.0, p.totalBefore)
        assertEquals(2493.0, p.totalAfter)
    }

    @Test
    fun `plan raise without income leaves left null and still changes totals`() {
        for (choice in listOf(ReviewChoice.FromCategory(transportSlack), ReviewChoice.OnlyRaise)) {
            val p = planRaise(diningOver(), choice, left = null, totalPlanned = 2353.0)
            assertNull(p.leftBefore)
            assertNull(p.leftAfter)
            assertEquals(2353.0, p.totalBefore)
            assertEquals(2353.0 + p.net, p.totalAfter, 0.0001)
        }
    }

    @Test
    fun `pace overrun sums monthly overruns over median only with history`() {
        val categories = listOf("Dining", "Transport", "Travel", "Shopping", "NoPlan")
        val plans = mapOf(
            "Dining" to BudgetPlan(500.0), // median 640 → 140 over
            "Transport" to BudgetPlan(200.0), // median 95 → 0 over
            "Travel" to BudgetPlan(1200.0, BudgetPeriod.YEARLY), // yearly ignored
            "Shopping" to BudgetPlan(100.0), // median 120 → 20 over
        )
        val windowRows = m3Expenses("Dining", listOf(640.0, 655.0, 612.0)) +
            m3Expenses("Transport", listOf(92.0, 98.0, 95.0)) +
            m3Expenses("Shopping", listOf(110.0, 120.0, 130.0)) +
            m3Expenses("Travel", listOf(500.0, 500.0, 500.0))
        // Rows only inside the window → no history → 0.
        assertEquals(0.0, paceOverrun(categories, plans, windowRows, "CAD", reviewToday))
        assertEquals(160.0, paceOverrun(categories, plans, windowRows + seedHistory(), "CAD", reviewToday))
    }

    @Test
    fun `show review card respects later month and empty items`() {
        val items = listOf(
            ReviewItem(diningOver(), listOf(transportSlack), emptyList(), ReviewChoice.FromCategory(transportSlack)),
        )
        assertFalse(showReviewCard(items, YearMonth.of(2026, 12), reviewToday))
        assertTrue(showReviewCard(items, YearMonth.of(2026, 11), reviewToday))
        assertTrue(showReviewCard(items, null, reviewToday))
        assertFalse(showReviewCard(emptyList(), YearMonth.of(2026, 11), reviewToday))
        assertFalse(showReviewCard(emptyList(), null, reviewToday))
    }
}
