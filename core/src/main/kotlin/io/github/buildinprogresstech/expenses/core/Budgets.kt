package io.github.buildinprogresstech.expenses.core

/**
 * The complete budgets after the user typed new amounts. A budget is one monthly amount per category in the home
 * [currency]. [typed] holds only the fields that were changed (category -> text); everything else keeps its [current]
 * amount. Categories are matched ignoring case and stored with the spelling of [categories]; budgets for categories
 * that aren't on the list are dropped. A blank or zero amount removes the budget. Amounts are read like any price
 * ([parsePrice]); a negative, too large or non-numeric text, or a typed category that isn't on the list, is refused.
 * The failure lists every reason, one per line ("Groceries: not a number"), and nothing is changed.
 */
fun editBudgets(
    categories: List<String>,
    current: Map<String, Double>,
    typed: Map<String, String>,
    currency: String,
): Result<Map<String, Double>> = runCatching {
    fun listed(name: String) = categories.firstOrNull { it.equals(name.clean(), ignoreCase = true) }

    val result = LinkedHashMap<String, Double>()
    for ((name, amount) in current) listed(name)?.let { result[it] = amount }

    val problems = mutableListOf<String>()
    for ((name, text) in typed) {
        val category = listed(name)
        if (category == null) {
            problems += "${name.clean()}: not a category"
            continue
        }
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
            else -> result[category] = amount
        }
    }
    require(problems.isEmpty()) { problems.joinToString("\n") }
    result
}

/** A saved budget as it's shown in its field: no trailing ".00" ("400", "150.50"); blank when there is none. */
fun budgetText(amount: Double?, currency: String): String = when {
    amount == null || amount <= 0.0 -> ""
    amount == Math.rint(amount) -> amount.toLong().toString()
    else -> String.format(java.util.Locale.US, "%.${fractionDigits(currency)}f", amount)
}

/** The budgets that remain when the category list becomes [categories]: only listed categories (ignoring case). */
fun budgetsAfterCategoryEdit(categories: List<String>, budgets: Map<String, Double>): Map<String, Double> =
    budgets.filterKeys { name -> categories.any { it.equals(name, ignoreCase = true) } }
