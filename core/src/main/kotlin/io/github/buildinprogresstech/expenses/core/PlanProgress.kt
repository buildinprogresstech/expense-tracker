package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate
import java.time.YearMonth

/**
 * What a Planner row compares: [spent] in [months] (oldest first, home currency, rounded) against [budget]
 * (the plan's amount in its own period). [full] is false for a yearly plan with 1–11 full months of history:
 * the row then shows the amount without a bar (ADR 0036).
 */
data class PlanProgress(val months: List<YearMonth>, val spent: Double, val budget: Double, val full: Boolean) {
    val isOver: Boolean get() = cents(spent) > cents(budget)
    val over: Double get() = if (isOver) r2(spent - budget) else 0.0
    val left: Double get() = if (isOver) 0.0 else r2(budget - spent)

    /** Bar fill, 0..1. */
    val fraction: Float get() = if (budget <= 0.0) 0f else (spent / budget).coerceIn(0.0, 1.0).toFloat()
}

/**
 * Progress per listed category (listed spelling, list order) whose plan amount is > 0 in cents; plans match
 * ignoring case. A month counts only when [hasHistory] holds for it: some expense, in any category, is dated on or
 * before its first day. Monthly plans compare the last full month. Yearly plans compare the counted months of the
 * last [YEARLY_REVIEW_MONTHS], and are [PlanProgress.full] when all of them count. With no counted month, every
 * category is omitted.
 */
fun planProgress(
    categories: List<String>,
    plans: Map<String, BudgetPlan>,
    expenses: List<Expense>,
    home: String,
    today: LocalDate,
): Map<String, PlanProgress> {
    val window = fullMonthsBefore(today, YEARLY_REVIEW_MONTHS)
    // One earliest date decides every month, so the counted months are always the newest ones in the window.
    val covered = window.filter { hasHistory(expenses, listOf(it)) }
    if (covered.isEmpty()) return emptyMap()
    val spend = monthlySpend(expenses, categories, home, window)
    val out = LinkedHashMap<String, PlanProgress>()
    for (c in categories) {
        val plan = planFor(plans, c)?.takeIf { cents(it.amount) > 0L } ?: continue
        val months = when (plan.period) {
            BudgetPeriod.MONTHLY -> covered.takeLast(1)
            BudgetPeriod.YEARLY -> covered
        }
        out[c] = PlanProgress(
            months = months,
            spent = r2(spend[c].orEmpty().takeLast(months.size).sum()),
            budget = plan.amount,
            full = plan.period == BudgetPeriod.MONTHLY || covered.size == window.size,
        )
    }
    return out
}

/**
 * [categories] reordered so those with a plan whose amount is > 0 in cents (matched ignoring case) come first,
 * then the rest; each part keeps its order in [categories] (a stable partition). Used per group on the Planner.
 */
fun budgetedFirst(categories: List<String>, plans: Map<String, BudgetPlan>): List<String> {
    val (budgeted, rest) = categories.partition { c -> planFor(plans, c)?.let { cents(it.amount) > 0L } == true }
    return budgeted + rest
}
