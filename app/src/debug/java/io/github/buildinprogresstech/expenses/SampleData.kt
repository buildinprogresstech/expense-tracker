package io.github.buildinprogresstech.expenses

import io.github.buildinprogresstech.expenses.core.ExpenseForm
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.FX_FETCHED
import io.github.buildinprogresstech.expenses.core.FX_MANUAL
import io.github.buildinprogresstech.expenses.core.TaxRegions
import io.github.buildinprogresstech.expenses.core.ThemeMode
import io.github.buildinprogresstech.expenses.core.GeminiModelInfo
import io.github.buildinprogresstech.expenses.core.UsageRow
import io.github.buildinprogresstech.expenses.core.summarizeUsage
import io.github.buildinprogresstech.expenses.core.CategoryStyle
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.BudgetLine
import io.github.buildinprogresstech.expenses.core.LineKind
import io.github.buildinprogresstech.expenses.core.plansWithLines
import io.github.buildinprogresstech.expenses.core.DEFAULT_BUDGET_GROUPS
import io.github.buildinprogresstech.expenses.core.categoryGroups
import io.github.buildinprogresstech.expenses.core.budgetReview
import io.github.buildinprogresstech.expenses.core.lastMonthSpend
import io.github.buildinprogresstech.expenses.core.paceOverrun
import io.github.buildinprogresstech.expenses.core.missingStarters
import io.github.buildinprogresstech.expenses.core.planProgress
import io.github.buildinprogresstech.expenses.core.starterLines
import io.github.buildinprogresstech.expenses.core.groupTotals as coreGroupTotals
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** Made-up data for previews and screenshots (debug builds only; rule 5: synthetic only). */
object SampleData {
    // Made-up key for previews, not a real credential; split so secret scanners don't flag it.
    private val FAKE_KEY = "AIza" + "FAKE_TEST_KEY_NOT_REAL_000000000000"
    val keyEmpty = GeminiKeyUi()
    val keySaved = GeminiKeyUi(key = FAKE_KEY, saved = FAKE_KEY, status = "✓ Key works and is saved")
    val keyRefused = GeminiKeyUi(key = FAKE_KEY, status = "✗ The key was refused. Not saved.")

    val month: YearMonth = YearMonth.of(2026, 11)

    private fun e(
        id: String, day: Int, merchant: String, category: String, amount: Double, currency: String = "CAD", receipt: Boolean = false,
        home: Double? = null, source: String = FX_FETCHED,
    ) = Expense(
        LocalDate.of(2026, 11, day), merchant, category, amount, currency, "Card", "", id, "app", receipt,
        home, if (home != null) "CAD" else null, home?.let { it / amount }, if (home != null) source else "",
    )

    val expenses: List<Expense> = listOf(
        e("s1", 28, "Maple Market", "Groceries", 84.19, receipt = true),
        e("s2", 26, "Corner Cafe", "Dining", 14.75),
        e("s3", 24, "Metro Transit", "Transport", 3.35),
        e("s4", 20, "Northern Hardware", "Home Improvement", 126.40, receipt = true),
        e("s5", 17, "Harbour Hotel", "Travel", 212.00, "USD", home = 291.50),
        e("s6", 12, "Refund: Pet Store", "Shopping", -18.50),
        e("s7", 5, "Cinema 9", "Entertainment", 31.00),
        e("s8", 22, "Kumo Ramen Stand", "Dining", 1500.0, "JPY", home = 13.80),
        e("s9", 21, "Pho Hanoi", "Dining", 2_500_000.0, "VND"),
        e("s10", 19, "Night Market", "Shopping", 640.0, "THB", home = 25.00, source = FX_MANUAL),
    )

    val data = ExpenseData(
        expenses = expenses + Expense(LocalDate.of(2026, 10, 14), "Maple Market", "Groceries", 301.55, "CAD", "Card", "", "o1", "app", false) +
            Expense(LocalDate.of(2026, 9, 9), "Corner Cafe", "Dining", 120.00, "CAD", "Card", "", "o2", "app", false),
        budgets = mapOf("Groceries" to 400.0, "Dining" to 100.0, "Transport" to 80.0, "Home Improvement" to 150.0),
    )

    val spend: List<CategorySpend> = monthSpend(data, month, "CAD")

    val categories = listOf("Groceries", "Dining", "Transport", "Home Improvement", "Shopping", "Other")

    val planToday = LocalDate.of(2026, 12, 10)

    val planExpenses: List<io.github.buildinprogresstech.expenses.core.Expense> = buildList {
        // Before the Dec 2025–Nov 2026 yearly window, so it never counts in the window's sums.
        add(reviewRow("p-0", LocalDate.of(2025, 11, 20), "Corner Cafe", "Dining", 25.0))
        add(reviewRow("p-g1", LocalDate.of(2026, 11, 7), "Maple Market", "Groceries", 402.0))
        add(reviewRow("p-g2", LocalDate.of(2026, 11, 21), "Harvest Foods", "Groceries", 300.0))
        add(reviewRow("p-d1", LocalDate.of(2026, 11, 12), "Corner Cafe", "Dining", 72.0))
        add(reviewRow("p-t1", LocalDate.of(2026, 11, 9), "Metro Transit", "Transport", 64.0))
        add(reviewRow("p-u1", LocalDate.of(2026, 11, 15), "City Hydro", "Utilities", 395.0))
        add(reviewRow("p-s1", LocalDate.of(2026, 11, 18), "Northern Outfitters", "Shopping", 84.0))
        // Insurance: $192.50 a month for 12 months = $2,310.00 across Dec 2025–Nov 2026.
        val months = listOf(
            YearMonth.of(2025, 12), YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3),
            YearMonth.of(2026, 4), YearMonth.of(2026, 5), YearMonth.of(2026, 6), YearMonth.of(2026, 7),
            YearMonth.of(2026, 8), YearMonth.of(2026, 9), YearMonth.of(2026, 10), YearMonth.of(2026, 11),
        )
        months.forEachIndexed { i, ym ->
            add(reviewRow("p-i$i", ym.atDay(5), "Northern Insurance", "Insurance", 192.50))
        }
        add(reviewRow("p-tr1", LocalDate.of(2026, 3, 14), "Coastal Airlines", "Travel", 2310.0))
        add(reviewRow("p-tr2", LocalDate.of(2026, 8, 16), "Harbour Hotel", "Travel", 2110.0))
    }

    private val planCategories = categories + "Insurance"
    private val planBudgets = mapOf(
        "Groceries" to BudgetPlan(400.0),
        "Dining" to BudgetPlan(100.0),
        "Transport" to BudgetPlan(80.0),
        "Home Improvement" to BudgetPlan(150.0),
        "Insurance" to BudgetPlan(2400.0, BudgetPeriod.YEARLY),
    )
    val budgetPlan = BudgetPlanState(
        categories = planCategories,
        groups = DEFAULT_BUDGET_GROUPS,
        categoryGroups = categoryGroups(planCategories, emptyMap(), DEFAULT_BUDGET_GROUPS),
        plans = planBudgets,
        income = 5200.0,
        currency = "CAD",
        starters = missingStarters(planCategories),
        progress = planProgress(planCategories, planBudgets, planExpenses, "CAD", planToday),
        lastMonth = lastMonthSpend(planExpenses, planCategories, "CAD", planToday),
        lastMonthLabel = "Nov",
        itemExamples = planCategories.associateWith { c -> starterLines(c, TaxRegions.ONTARIO).map { it.first }.take(2) },
    )
    val budgetPlanBelowTarget = budgetPlan.copy(income = 950.0)
    val budgetPlanRefused = budgetPlan.copy(status = "⚠ Dining: not a number\nShopping: can't be negative")

    private val lineCategories = planCategories + listOf("Utilities", "Travel")
    private val splitLines = listOf(
        BudgetLine("u-0", "Utilities", "Hydro", 120.0, position = 0),
        BudgetLine("u-1", "Utilities", "Heating", 90.0, position = 1),
        BudgetLine("u-2", "Utilities", "Water", 40.0, position = 2),
        BudgetLine("u-3", "Utilities", "Phone & internet", 160.0, position = 3),
        BudgetLine("t-0", "Travel", "Big trip", 3200.0, BudgetPeriod.YEARLY, position = 0),
        BudgetLine("t-1", "Travel", "Weekend trips", 80.0, position = 1),
        BudgetLine("g-0", "Groceries", "Weekly shop", 600.0, position = 0),
        BudgetLine("g-1", "Groceries", "Costco run", 100.0, position = 1),
        BudgetLine("g-2", "Groceries", "Adjustment", -50.0, kind = LineKind.ADJUSTMENT, position = 2),
    )
    private val linePlans = plansWithLines(lineCategories, planBudgets, splitLines)
    val budgetPlanLines = budgetPlan.copy(
        categories = lineCategories,
        categoryGroups = categoryGroups(lineCategories, emptyMap(), DEFAULT_BUDGET_GROUPS),
        plans = linePlans,
        starters = missingStarters(lineCategories),
        lines = splitLines,
        progress = planProgress(lineCategories, linePlans, planExpenses, "CAD", planToday),
        lastMonth = lastMonthSpend(planExpenses, lineCategories, "CAD", planToday),
        lastMonthLabel = "Nov",
        itemExamples = lineCategories.associateWith { c -> starterLines(c, TaxRegions.ONTARIO).map { it.first }.take(2) },
    )
    val categorySheetPlain = CategorySheetState(
        category = "Transport",
        group = "Needs",
        groups = DEFAULT_BUDGET_GROUPS,
        plan = BudgetPlan(80.0),
        lines = emptyList(),
        spending = progressLine(budgetPlan.progress["Transport"], budgetPlan.lastMonth["Transport"], budgetPlan.lastMonthLabel),
        examples = listOf("Gas", "Transit"),
        currency = "CAD",
        status = null,
        busy = false,
        typed = null,
        period = null,
        lineTyped = emptyMap(),
        linePeriods = emptyMap(),
    )
    val categorySheetItems = CategorySheetState(
        category = "Groceries",
        group = "Needs",
        groups = DEFAULT_BUDGET_GROUPS,
        plan = budgetPlanLines.plans["Groceries"],
        lines = splitLines.filter { it.category == "Groceries" },
        spending = progressLine(
            budgetPlanLines.progress["Groceries"], budgetPlanLines.lastMonth["Groceries"], budgetPlanLines.lastMonthLabel,
        ),
        examples = budgetPlanLines.itemExamples["Groceries"].orEmpty(),
        currency = "CAD",
        status = null,
        busy = false,
        typed = null,
        period = null,
        lineTyped = emptyMap(),
        linePeriods = emptyMap(),
    )
    val categorySheetRefused = categorySheetPlain.copy(typed = "abc", status = "⚠ Transport: not a number")
    private val removedHealthLines = listOf(
        BudgetLine("h-0", "", "Prescriptions", 40.0, position = 0, removedFrom = "Health"),
        BudgetLine("h-1", "", "Dental", 30.0, position = 1, removedFrom = "Health"),
    )
    val budgetPlanUnassigned = budgetPlanLines.copy(
        plans = plansWithLines(lineCategories, budgetPlan.plans, budgetPlanLines.lines + removedHealthLines),
        lines = budgetPlanLines.lines + removedHealthLines,
    )

    val reviewToday = LocalDate.of(2026, 12, 10)
    val reviewCategories = listOf("Groceries", "Dining", "Transport", "Savings", "Other")
    val reviewPlans = mapOf(
        "Groceries" to BudgetPlan(650.0),
        "Dining" to BudgetPlan(500.0),
        "Transport" to BudgetPlan(200.0),
        "Savings" to BudgetPlan(700.0),
    )

    private fun reviewRow(id: String, date: LocalDate, merchant: String, category: String, amount: Double) =
        io.github.buildinprogresstech.expenses.core.Expense(
            fileId = id, date = date, merchant = merchant, category = category, amount = amount,
            currency = "CAD", paymentMethod = "Card", source = "app",
        )

    val reviewExpenses: List<io.github.buildinprogresstech.expenses.core.Expense> = listOf(
        // Groceries stay close to their 650 budget (spare 30), so Transport (spare 100) is the preselected source.
        reviewRow("r-g1", LocalDate.of(2026, 9, 15), "Maple Market", "Groceries", 610.0),
        reviewRow("r-g2", LocalDate.of(2026, 10, 15), "Maple Market", "Groceries", 625.0),
        reviewRow("r-g3", LocalDate.of(2026, 11, 15), "Maple Market", "Groceries", 618.0),
        reviewRow("r-d1", LocalDate.of(2026, 9, 18), "Corner Cafe", "Dining", 640.0),
        reviewRow("r-d2", LocalDate.of(2026, 10, 18), "Corner Cafe", "Dining", 655.0),
        reviewRow("r-d3", LocalDate.of(2026, 11, 18), "Corner Cafe", "Dining", 612.0),
        reviewRow("r-t1", LocalDate.of(2026, 9, 20), "Metro Transit", "Transport", 92.0),
        reviewRow("r-t2", LocalDate.of(2026, 10, 20), "Metro Transit", "Transport", 98.0),
        reviewRow("r-t3", LocalDate.of(2026, 11, 20), "Metro Transit", "Transport", 95.0),
        reviewRow("r-g0", LocalDate.of(2026, 8, 20), "Maple Market", "Groceries", 375.0),
    )

    val reviewItems = budgetReview(
        reviewCategories, reviewPlans, categoryGroups(reviewCategories, emptyMap(), DEFAULT_BUDGET_GROUPS),
        reviewExpenses, "CAD", reviewToday, 15, emptySet(),
    )

    val budgetPlanReview: BudgetPlanState = BudgetPlanState(
        categories = reviewCategories,
        groups = DEFAULT_BUDGET_GROUPS,
        categoryGroups = categoryGroups(reviewCategories, emptyMap(), DEFAULT_BUDGET_GROUPS),
        plans = reviewPlans,
        income = 6200.0,
        currency = "CAD",
        starters = missingStarters(reviewCategories),
        review = reviewItems,
        reviewMonthLabels = listOf("Sep", "Oct", "Nov"),
        lastMonth = lastMonthSpend(reviewExpenses, reviewCategories, "CAD", reviewToday),
        lastMonthLabel = "Nov",
        paceOverrun = paceOverrun(reviewCategories, reviewPlans, reviewExpenses, "CAD", reviewToday),
        paceLabel = "Sep–Nov",
    )
    val groupTotals = coreGroupTotals(
        data.groups,
        categoryGroups(planCategories, emptyMap(), DEFAULT_BUDGET_GROUPS),
        spend.associate { it.category to it.spent },
        data.budgets,
    )

    val categoryEditor = CategoryEditorState(
        categories = listOf("Groceries", "Dining", "Baby", "Home Improvement", "Other"),
        styles = mapOf("baby" to CategoryStyle("👶", "diapers, formula, baby clothes, daycare"), "groceries" to CategoryStyle("🍕")),
        used = mapOf("groceries" to 3, "dining" to 2),
    )
    val categoryEditorExpanded = categoryEditor.copy(expanded = "Baby")
    val categoryEditorRefused = categoryEditorExpanded.copy(status = "⚠ The hint can be at most 120 characters")

    val queue = QueueState(pending = 2)

    private val editToday = LocalDate.of(2026, 11, 28)
    val editExpense = EditExpenseUi(
        form = ExpenseForm("14.75", false, "Corner Cafe", "Dining", "2026-11-26", "Card", "Latte and a muffin with a friend after work"),
        adding = false, currency = "CAD", home = "CAD", foreign = false, counted = 14.75, fxSource = "",
        categories = categories, today = editToday,
    )
    val editExpenseForeign = EditExpenseUi(
        form = ExpenseForm("1500.00", false, "Kumo Ramen Stand", "Dining", "2026-11-22", "Card", ""),
        adding = false, currency = "JPY", home = "CAD", foreign = true, counted = 13.80, fxSource = FX_FETCHED,
        categories = categories, today = editToday,
    )
    val addExpenseError = EditExpenseUi(
        form = ExpenseForm(date = "2026-11-28"),
        adding = true, currency = "CAD", home = "CAD", foreign = false, counted = null, fxSource = "",
        categories = categories, today = editToday, error = "Enter the amount, e.g. 45.20",
    )

    val models = listOf(
        GeminiModelInfo("gemini-3.5-flash", "Gemini 3.5 Flash"),
        GeminiModelInfo("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite"),
    )
    /** 12:00 on 2026-12-13 in Pacific time. */
    private val usageNow = Instant.parse("2026-12-13T20:00:00Z")
    private val usageRows = listOf(
        UsageRow(LocalDate.of(2026, 12, 13), "gemini-3.5-flash", 6, 0, 9_200, 1_400),
        UsageRow(LocalDate.of(2026, 12, 13), "gemini-3.1-flash-lite", 2, 0, 3_100, 400),
        UsageRow(LocalDate.of(2026, 12, 2), "gemini-3.5-flash", 14, 0, 21_000, 3_300),
    )
    private val usageLimitRows = listOf(
        UsageRow(LocalDate.of(2026, 12, 13), "gemini-3.5-flash", 21, 1, 32_000, 4_800, dailyLimitHit = true, dailyLimit = 20),
        UsageRow(LocalDate.of(2026, 12, 2), "gemini-3.5-flash", 14, 0, 21_000, 3_300),
    )
    val usage = GeminiUsageUi(summarizeUsage(usageRows, usageNow), "00:00")
    val usageDailyLimit = GeminiUsageUi(summarizeUsage(usageLimitRows, usageNow), "00:00")
    val usageNone = GeminiUsageUi(summarizeUsage(emptyList(), usageNow), "00:00")
    val named = AppSettings(TaxRegions.CUSTOM, 0.1025, 0.0, "USD", customRegionName = "Washington, USA")

    /** The Settings list summaries for the default settings with a saved key and connected Drive. */
    val settingsSummary = settingsSummary(AppSettings(), keySaved = true, categoryCount = 9, driveConnected = true, theme = ThemeMode.SYSTEM, version = "1.2.3 (1203)", timeZone = "America/Toronto")
}
