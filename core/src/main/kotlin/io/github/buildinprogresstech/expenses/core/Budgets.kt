package io.github.buildinprogresstech.expenses.core

/**
 * The complete budgets after the user typed new amounts or picked new periods. A budget is one amount per category
 * in the home [currency], stored as typed ([BudgetPlan.amount]) with its [BudgetPlan.period]. [typed] and [periods]
 * hold only the categories that were changed; everything else keeps its [current] amount and period. Categories are
 * matched ignoring case and stored with the spelling of [categories]; budgets for categories that aren't on the list
 * are dropped. A blank or zero amount removes the budget. A period-only change on a category with no current budget is
 * ignored. Amounts are read like any price ([parsePrice]); a negative, too large or non-numeric text, or a changed
 * category that isn't on the list, is refused. The failure lists every reason, one per line, and nothing is changed.
 */
fun editBudgetPlans(
    categories: List<String>,
    current: Map<String, BudgetPlan>,
    typed: Map<String, String>,
    periods: Map<String, BudgetPeriod>,
    currency: String,
): Result<Map<String, BudgetPlan>> = runCatching {
    fun listed(name: String) = categories.firstOrNull { it.equals(name.clean(), ignoreCase = true) }

    val result = LinkedHashMap<String, BudgetPlan>()
    for ((name, plan) in current) listed(name)?.let { result[it] = plan }

    val problems = mutableListOf<String>()
    for (name in typed.keys + periods.keys) {
        val category = listed(name)
        if (category == null) {
            problems += "${name.clean()}: not a category"
            continue
        }
        val currentPlan = result[category]
        val period = periods[name] ?: currentPlan?.period ?: BudgetPeriod.MONTHLY
        if (!typed.containsKey(name)) {
            if (currentPlan != null) result[category] = currentPlan.copy(period = period)
            continue
        }
        val text = typed[name].orEmpty()
        if (text.isBlank()) {
            result.remove(category)
            continue
        }
        val amount = parsePrice(text, currency)
        when {
            amount == null -> problems += "$category: not a number"
            amount < 0 -> problems += "$category: can't be negative"
            amountTooLarge(amount, currency, currency) -> problems += "$category: too large"
            amount == 0.0 -> result.remove(category)
            else -> result[category] = BudgetPlan(amount, period)
        }
    }
    require(problems.isEmpty()) { problems.joinToString("\n") }
    result
}

/**
 * The complete monthly budgets after the user typed new amounts. [typed] holds only the fields that were changed
 * (category -> text); everything else keeps its [current] amount. A blank or zero amount removes the budget, and a
 * negative, too large or non-numeric text, or a typed category that isn't on the list, is refused with every reason
 * listed and nothing changed.
 */
fun editBudgets(
    categories: List<String>,
    current: Map<String, Double>,
    typed: Map<String, String>,
    currency: String,
): Result<Map<String, Double>> =
    editBudgetPlans(categories, current.mapValues { BudgetPlan(it.value) }, typed, emptyMap(), currency)
        .map { m -> m.mapValues { it.value.amount } }

/** A saved budget as it's shown in its field: no trailing ".00" ("400", "150.50"); blank when there is none. */
fun budgetText(amount: Double?, currency: String): String = when {
    amount == null || amount <= 0.0 -> ""
    amount == Math.rint(amount) -> amount.toLong().toString()
    else -> String.format(java.util.Locale.US, "%.${fractionDigits(currency)}f", amount)
}

/** The budgets that remain when the category list becomes [categories]: only listed categories (ignoring case). */
fun budgetsAfterCategoryEdit(categories: List<String>, budgets: Map<String, Double>): Map<String, Double> =
    budgets.filterKeys { name -> categories.any { it.equals(name, ignoreCase = true) } }
