package io.github.buildinprogresstech.expenses.core


/** [Expense.fxSource] values. */
const val FX_ECB = "ecb"
const val FX_MANUAL_RATE = "manual-rate"
const val FX_MANUAL = "manual"

/**
 * What the expense counts as in totals and budgets, in the [home] currency; null while it waits for an exchange rate.
 * Home-currency rows count as they are. A foreign row counts only once converted to the current home currency.
 */
fun spendAmount(e: Expense, home: String): Double? = when {
    e.currency.equals(home, ignoreCase = true) -> e.amount
    e.homeCurrency == home -> e.homeAmount
    else -> null
}

/**
 * True when the worker should look up a rate: a foreign row with no home amount in the current home currency.
 * A typed statement amount ("manual") in the current home currency counts as having one, so it is kept.
 * One in an old home currency needs a rate like any other.
 */
fun needsRate(e: Expense, home: String): Boolean =
    !e.currency.equals(home, ignoreCase = true) && (e.homeCurrency != home || e.homeAmount == null)

/** [e] converted at [rate] (home units per 1 unit of its currency). [source] is [FX_ECB] or [FX_MANUAL_RATE]. */
fun applyRate(e: Expense, home: String, rate: Double, source: String): Expense {
    require(rate > 0 && rate.isFinite()) { "rate must be positive" }
    return e.copy(homeAmount = r2(e.amount * rate), homeCurrency = home, fxRate = rate, fxSource = source)
}

/**
 * Converts the rows of one split receipt (the receipt's own row and its `~` rows) at [rate]. The parts are rounded
 * on their own; the receipt's own row takes the rounding remainder, so the rows add up to the converted total.
 */
fun convertSplit(rows: List<Expense>, home: String, rate: Double, source: String): List<Expense> {
    val base = rows.firstOrNull { !it.isSplitPart } ?: return rows.map { applyRate(it, home, rate, source) }
    val converted = rows.map { if (it === base) it else applyRate(it, home, rate, source) }
    val total = r2(rows.sumOf { it.amount } * rate)
    val partsHome = converted.filter { it !== base }.sumOf { it.homeAmount ?: 0.0 }
    return converted.map { if (it === base) applyRate(base, home, rate, source).copy(homeAmount = r2(total - partsHome)) else it }
}
