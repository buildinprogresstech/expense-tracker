package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ceil

const val META_REVIEW_THRESHOLD = "budget.reviewThreshold"
val REVIEW_THRESHOLDS = listOf(5, 10, 15, 20, 25, 50)
const val DEFAULT_REVIEW_THRESHOLD = 15
const val REVIEW_MONTHS = 3
const val YEARLY_REVIEW_MONTHS = 12
const val KEEP_MONTHS = 3L
const val NUDGE_DAYS = 30L

/** Review threshold percent stored in meta; null means Off, invalid or missing values fall back to [DEFAULT_REVIEW_THRESHOLD]. */
fun reviewThresholdFromMeta(value: String?): Int? {
    val v = value?.trim() ?: return DEFAULT_REVIEW_THRESHOLD
    if (v.equals("off", ignoreCase = true)) return null
    val n = v.toIntOrNull() ?: return DEFAULT_REVIEW_THRESHOLD
    return if (n in REVIEW_THRESHOLDS) n else DEFAULT_REVIEW_THRESHOLD
}

/** Meta value for a review threshold (null = Off). */
fun reviewThresholdToMeta(t: Int?): String = t?.toString() ?: "off"

/** Validation message when [t] isn't an allowed threshold percent or null (Off). */
fun reviewThresholdProblem(t: Int?): String? =
    if (t == null || t in REVIEW_THRESHOLDS) null else "Pick 5, 10, 15, 20, 25 or 50%, or Off"

/** The [n] full calendar months before today's month, oldest first. */
fun fullMonthsBefore(today: LocalDate, n: Int): List<YearMonth> {
    val current = YearMonth.from(today)
    return (n downTo 1).map { current.minusMonths(it.toLong()) }
}

/**
 * Spend per listed category (keyed by its listed spelling, in order) for each month in [months].
 * Categories match ignoring case; unlisted categories are ignored; foreign rows count at [spendAmount] or 0.
 */
fun monthlySpend(
    expenses: List<Expense>,
    categories: List<String>,
    home: String,
    months: List<YearMonth>,
): Map<String, List<Double>> {
    val monthIndex = HashMap<YearMonth, Int>(months.size)
    months.forEachIndexed { i, m -> monthIndex[m] = i }
    val catIndex = HashMap<String, Int>(categories.size)
    categories.forEachIndexed { i, c -> catIndex.putIfAbsent(c.lowercase(), i) }
    val sums = Array(categories.size) { DoubleArray(months.size) }
    for (e in expenses) {
        val mi = monthIndex[YearMonth.from(e.date)] ?: continue
        val ci = catIndex[e.category.lowercase()] ?: continue
        sums[ci][mi] += spendAmount(e, home) ?: 0.0
    }
    val out = LinkedHashMap<String, List<Double>>(categories.size)
    categories.forEachIndexed { ci, c -> out[c] = sums[ci].map { r2(it) } }
    return out
}

/** Median of [values]; 0.0 for an empty list, mean of the two middle values for an even count. */
fun median(values: List<Double>): Double {
    if (values.isEmpty()) return 0.0
    val s = values.sorted()
    val mid = s.size / 2
    return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
}

/** Rounds a budget suggestion up to the next 10 (under 1000) or 50. */
fun roundUpSuggestion(x: Double): Double {
    if (x <= 0) return 0.0
    val step = if (x < 1000) 10 else 50
    return ceil(x / step - 1e-9) * step
}

/** True when there is an expense dated on or before the first day of the window's first month. */
fun hasHistory(expenses: List<Expense>, months: List<YearMonth>): Boolean {
    val start = months.firstOrNull()?.atDay(1) ?: return false
    val earliest = expenses.minOfOrNull { it.date } ?: return false
    return !earliest.isAfter(start)
}

/** Keep hides a category from the review until three months from [today]. */
fun keepUntil(today: LocalDate): LocalDate = today.plusMonths(KEEP_MONTHS)

/** Lower-case category names in [stored] whose Keep-until date is still after [today]. */
fun hiddenCategories(stored: Map<String, String>, today: LocalDate): Set<String> =
    stored.entries.mapNotNullTo(mutableSetOf()) { (k, v) ->
        val until = runCatching { LocalDate.parse(v) }.getOrNull()
        if (until != null && until.isAfter(today)) k.lowercase() else null
    }

/** Whether the dashboard planner nudge shows (30 days of tracking, no budgets or income, not dismissed). */
fun showPlanNudge(
    firstExpense: LocalDate?,
    today: LocalDate,
    hasBudgets: Boolean,
    hasIncome: Boolean,
    dismissed: Boolean,
): Boolean =
    !dismissed && !hasBudgets && !hasIncome && firstExpense != null && !firstExpense.isAfter(today.minusDays(NUDGE_DAYS))

/** Last full month's non-zero spend per listed category, keyed by listed spelling. */
fun lastMonthSpend(
    expenses: List<Expense>,
    categories: List<String>,
    home: String,
    today: LocalDate,
): Map<String, Double> {
    val byCat = monthlySpend(expenses, categories, home, fullMonthsBefore(today, 1))
    return LinkedHashMap<String, Double>().apply {
        for ((c, values) in byCat) {
            val v = values.single()
            if (v != 0.0) put(c, v)
        }
    }
}

internal fun cents(x: Double): Long = Math.round(x * 100)

internal fun planFor(plans: Map<String, BudgetPlan>, c: String): BudgetPlan? =
    plans.entries.firstOrNull { it.key.equals(c, ignoreCase = true) }?.value

private fun overLimit(spent: Double, budget: Double, t: Int): Boolean =
    cents(spent) * 100 > cents(budget) * (100L + t)

data class OverBudget(
    val category: String,
    val plan: BudgetPlan,
    val months: List<YearMonth>,
    val spent: List<Double>,
    val typical: Double,
    val suggested: Double,
) {
    val raiseMonthly: Double get() = r2((suggested - plan.amount) / (if (plan.period == BudgetPeriod.YEARLY) 12 else 1))
}

/**
 * Categories over their plan by more than [threshold] percent in each of the 3 full months before [today]'s month
 * (for yearly plans, over 12 months in total), in category-list order. Null [threshold] returns nothing.
 */
fun overBudget(
    categories: List<String>,
    plans: Map<String, BudgetPlan>,
    expenses: List<Expense>,
    home: String,
    today: LocalDate,
    threshold: Int?,
): List<OverBudget> {
    if (threshold == null) return emptyList()
    val m3 = fullMonthsBefore(today, REVIEW_MONTHS)
    val m12 = fullMonthsBefore(today, YEARLY_REVIEW_MONTHS)
    val h3 = hasHistory(expenses, m3)
    val h12 = hasHistory(expenses, m12)
    val s3 = monthlySpend(expenses, categories, home, m3)
    val hasYearly = categories.any { planFor(plans, it)?.period == BudgetPeriod.YEARLY }
    val s12 = if (hasYearly) monthlySpend(expenses, categories, home, m12) else emptyMap()
    val out = ArrayList<OverBudget>()
    for (c in categories) {
        val plan = planFor(plans, c) ?: continue
        if (cents(plan.amount) <= 0L) continue
        when (plan.period) {
            BudgetPeriod.MONTHLY -> {
                if (!h3) continue
                val spent = s3[c].orEmpty()
                if (spent.isEmpty() || !spent.all { overLimit(it, plan.amount, threshold) }) continue
                val typical = median(spent)
                out.add(OverBudget(c, plan, m3, spent, typical, roundUpSuggestion(typical)))
            }
            BudgetPeriod.YEARLY -> {
                if (!h12) continue
                val spent = s12[c].orEmpty()
                if (spent.isEmpty()) continue
                val total = r2(spent.sum())
                if (!overLimit(total, plan.amount, threshold)) continue
                out.add(OverBudget(c, plan, m12, spent, total, roundUpSuggestion(total)))
            }
        }
    }
    return out
}

data class Slack(val category: String, val budget: Double, val typical: Double, val floor: Double) {
    val spare: Double get() = r2(budget - floor)
}

/**
 * Monthly-plan categories (not in [exclude], which holds lower-case names) that spent > 0 and < budget in each
 * of the 3 full months and have spare > 0, sorted by spare descending then list order.
 */
fun slackSources(
    categories: List<String>,
    plans: Map<String, BudgetPlan>,
    expenses: List<Expense>,
    home: String,
    today: LocalDate,
    exclude: Set<String>,
): List<Slack> {
    val m3 = fullMonthsBefore(today, REVIEW_MONTHS)
    if (!hasHistory(expenses, m3)) return emptyList()
    val s3 = monthlySpend(expenses, categories, home, m3)
    val excludeLc = exclude.map { it.lowercase() }.toSet()
    return categories.withIndex().mapNotNull { (index, c) ->
        if (c.lowercase() in excludeLc) return@mapNotNull null
        val plan = planFor(plans, c) ?: return@mapNotNull null
        if (plan.period != BudgetPeriod.MONTHLY || cents(plan.amount) <= 0L) return@mapNotNull null
        val spent = s3[c].orEmpty()
        if (!spent.all { cents(it) > 0L && cents(it) < cents(plan.amount) }) return@mapNotNull null
        val typical = median(spent)
        val slack = Slack(c, plan.amount, typical, roundUpSuggestion(typical))
        if (cents(slack.spare) <= 0L) return@mapNotNull null
        Triple(slack, index, cents(slack.spare))
    }.sortedWith(compareByDescending<Triple<Slack, Int, Long>> { it.third }.thenBy { it.second })
        .map { it.first }
}

/** Listed names whose group is "Savings" (ignoring case), plus names equal to "Savings" (ignoring case). */
fun savingsCategories(categoryGroups: Map<String, String>): Set<String> =
    categoryGroups.filter { (c, g) -> g.equals("Savings", ignoreCase = true) || c.equals("Savings", ignoreCase = true) }.keys

sealed interface ReviewChoice {
    data class FromCategory(val slack: Slack) : ReviewChoice
    data class FromSavings(val category: String, val plan: BudgetPlan) : ReviewChoice
    data object OnlyRaise : ReviewChoice
}

data class RaisePlan(
    val changes: Map<String, Double>,
    val taken: Double,
    val net: Double,
    val leftBefore: Double?,
    val leftAfter: Double?,
    val totalBefore: Double,
    val totalAfter: Double,
)

/** New budget amounts for raising [over] to its suggestion, paid for from [choice]. Amounts are in each plan's period. */
fun planRaise(over: OverBudget, choice: ReviewChoice, left: Double?, totalPlanned: Double): RaisePlan {
    val need = over.raiseMonthly
    var sourceNew = 0.0
    var sourceName: String? = null
    val taken: Double = when (choice) {
        is ReviewChoice.FromCategory -> {
            val t = minOf(need, choice.slack.spare)
            sourceNew = r2(choice.slack.budget - t)
            sourceName = choice.slack.category
            t
        }
        is ReviewChoice.FromSavings -> {
            val factor = if (choice.plan.period == BudgetPeriod.YEARLY) 12.0 else 1.0
            sourceName = choice.category
            if (cents(need) >= cents(choice.plan.monthly)) {
                sourceNew = 0.0
                r2(choice.plan.monthly)
            } else {
                sourceNew = r2(choice.plan.amount - need * factor)
                need
            }
        }
        ReviewChoice.OnlyRaise -> 0.0
    }
    val changes = linkedMapOf(over.category to over.suggested)
    if (sourceName != null) changes[sourceName] = sourceNew
    val net = r2(need - taken)
    return RaisePlan(
        changes = changes,
        taken = taken,
        net = net,
        leftBefore = left,
        leftAfter = left?.let { r2(it - net) },
        totalBefore = totalPlanned,
        totalAfter = r2(totalPlanned + net),
    )
}

data class ReviewItem(
    val over: OverBudget,
    val slacks: List<Slack>,
    val savings: List<ReviewChoice.FromSavings>,
    val preselected: ReviewChoice,
)

/** Review items for flagged, non-hidden categories, with shared top-3 slacks and up to 2 savings sources. */
fun budgetReview(
    categories: List<String>,
    plans: Map<String, BudgetPlan>,
    categoryGroups: Map<String, String>,
    expenses: List<Expense>,
    home: String,
    today: LocalDate,
    threshold: Int?,
    hidden: Set<String>,
): List<ReviewItem> {
    val flagged = overBudget(categories, plans, expenses, home, today, threshold)
    if (flagged.isEmpty()) return emptyList()
    val flaggedLc = flagged.mapTo(mutableSetOf()) { it.category.lowercase() }
    val savingsLc = savingsCategories(categoryGroups).mapTo(mutableSetOf()) { it.lowercase() }
    categories.filter { it.equals("Savings", ignoreCase = true) }.forEach { savingsLc.add(it.lowercase()) }
    val slacks = slackSources(categories, plans, expenses, home, today, exclude = flaggedLc + savingsLc).take(3)
    val savings = categories.asSequence()
        .filter { it.lowercase() in savingsLc && it.lowercase() !in flaggedLc }
        .mapNotNull { c -> planFor(plans, c)?.takeIf { cents(it.amount) > 0L }?.let { ReviewChoice.FromSavings(c, it) } }
        .take(2)
        .toList()
    val hiddenLc = hidden.mapTo(mutableSetOf()) { it.lowercase() }
    return flagged.filter { it.category.lowercase() !in hiddenLc }.map { over ->
        ReviewItem(
            over = over,
            slacks = slacks,
            savings = savings,
            preselected = slacks.firstOrNull()?.let { ReviewChoice.FromCategory(it) } ?: ReviewChoice.OnlyRaise,
        )
    }
}

/** Sum of max(0, 3-month median − budget) over monthly plans with amount > 0, when there is history; else 0. */
fun paceOverrun(
    categories: List<String>,
    plans: Map<String, BudgetPlan>,
    expenses: List<Expense>,
    home: String,
    today: LocalDate,
): Double {
    val m3 = fullMonthsBefore(today, REVIEW_MONTHS)
    if (!hasHistory(expenses, m3)) return 0.0
    val s3 = monthlySpend(expenses, categories, home, m3)
    val sum = categories.sumOf { c ->
        val plan = planFor(plans, c)
        if (plan == null || plan.period != BudgetPeriod.MONTHLY || cents(plan.amount) <= 0L) {
            0.0
        } else {
            maxOf(0.0, median(s3[c].orEmpty()) - plan.amount)
        }
    }
    return r2(sum)
}

fun showReviewCard(items: List<ReviewItem>, laterMonth: YearMonth?, today: LocalDate): Boolean =
    items.isNotEmpty() && laterMonth != YearMonth.from(today)
