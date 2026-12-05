package io.github.buildinprogresstech.expenses.core


/** [Expense.fxSource] values: a rate fetched from the exchange-rate service, a rate the user typed, a home amount the user typed. */
const val FX_FETCHED = "fetched"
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

/** [e] converted at [rate] (home units per 1 unit of its currency). [source] is [FX_FETCHED] or [FX_MANUAL_RATE]. */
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

/** An exchange rate found for a date and currency: home units per 1 unit of the currency, and where it came from. */
data class FxQuote(val rate: Double, val source: String)

/**
 * The rows that can be given a home amount now, converted. [quote] answers for a receipt's date and currency
 * (null = no rate yet). Only rows that [needsRate] are touched, so a typed statement amount is never replaced.
 * A split receipt's rows are converted together so they add up ([convertSplit]). Returns just the changed rows.
 */
fun fillRates(rows: List<Expense>, home: String, quote: (java.time.LocalDate, String) -> FxQuote?): List<Expense> =
    rows.groupBy { it.baseFileId }.values.flatMap { group ->
        val waiting = group.filter { needsRate(it, home) }
        if (waiting.isEmpty()) return@flatMap emptyList()
        val first = waiting.first()
        val same = waiting.size == group.size && group.size > 1 && group.all { it.currency == first.currency && it.date == first.date }
        if (same) {
            val q = quote(first.date, first.currency) ?: return@flatMap emptyList()
            convertSplit(group, home, q.rate, q.source)
        } else {
            waiting.mapNotNull { e -> quote(e.date, e.currency)?.let { applyRate(e, home, it.rate, it.source) } }
        }
    }

/** A typed exchange rate ("0.000054", "0,043"); null when it isn't a number above 0. */
fun parseFxRate(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 && it <= 1e9 }

/** A rate written out in full, never as 5.4E-5: "0.000054". */
fun fxRateText(rate: Double): String = java.math.BigDecimal(rate.toString()).stripTrailingZeros().toPlainString()

/** "1 VND = 0.000054 CAD". */
fun fxRateLine(currency: String, rate: Double, home: String): String = "1 $currency = ${fxRateText(rate)} $home"

/**
 * Settings as they should be saved after changing from [old]. Typed rates are "1 unit = n home currency", so when the
 * home currency changes, the rates the screen sent back unchanged were typed for the old one and are dropped; a rate
 * typed in the same save is kept. A rate for the home currency itself means nothing and is dropped too.
 */
fun reconcileFx(old: AppSettings, new: AppSettings): AppSettings {
    val kept = if (new.currency == old.currency) new.fxManual else new.fxManual.filter { (code, rate) -> old.fxManual[code] != rate }
    return new.copy(fxManual = kept - new.currency)
}

/**
 * The converted rows whose typed rate was removed or changed in [s]: the same rows with the conversion cleared, so
 * they wait for a rate again (a corrected rate then applies to them). Fetched rows and typed statement amounts stay.
 */
fun staleTypedRateRows(rows: List<Expense>, s: AppSettings): List<Expense> =
    rows.filter { it.fxSource == FX_MANUAL_RATE && s.fxManual[it.currency] != it.fxRate }
        .map { it.copy(homeAmount = null, homeCurrency = null, fxRate = null, fxSource = "") }

/** What [rows] add up to in the [home] currency. Rows still waiting for a rate are left out (see [waitingCount]). */
fun spendTotal(rows: List<Expense>, home: String): Double = r2(rows.sumOf { spendAmount(it, home) ?: 0.0 })

/** How many of [rows] are foreign and still wait for an exchange rate, so aren't in any total. */
fun waitingCount(rows: List<Expense>, home: String): Int = rows.count { needsRate(it, home) }
