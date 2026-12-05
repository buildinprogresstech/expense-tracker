package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate

/**
 * One stored expense. amount is signed: a refund/return is negative and lowers its category's spend.
 * A receipt split by category keeps its own row (fileId) plus one row per other category,
 * with fileId "<receipt's fileId>~<category-slug>".
 */
data class Expense(
    val fileId: String,
    val date: LocalDate,
    val merchant: String,
    val category: String,
    val amount: Double,
    val currency: String = "CAD",
    val paymentMethod: String = "Unknown",
    val description: String = "",
    val sourceFile: String = "",
    /** Where the row came from: app, drive, slack, manual, none. */
    val source: String = "",
    /** A receipt file is attached (it can be opened and split item by item). */
    val hasReceipt: Boolean = false,
    /** [amount] in [homeCurrency]; null while waiting for an exchange rate. Always null for home-currency rows. */
    val homeAmount: Double? = null,
    /** The home currency [homeAmount] is in (the user can change the home currency later). */
    val homeCurrency: String? = null,
    /** Home units per 1 unit of [currency]. */
    val fxRate: Double? = null,
    /** "ecb" (fetched), "manual-rate" (a rate the user typed) or "manual" (a home amount typed from a statement). */
    val fxSource: String = "",
) {
    val baseFileId: String get() = fileId.substringBefore(SPLIT_SEPARATOR)
    val isSplitPart: Boolean get() = SPLIT_SEPARATOR in fileId

    companion object {
        const val SPLIT_SEPARATOR = '~'
    }
}

val DEFAULT_CATEGORIES = listOf(
    "Groceries", "Dining", "Transport", "Utilities", "Shopping",
    "Home Improvement", "Travel", "Health", "Entertainment", "Other",
)

/** "Home Improvement" -> "home-improvement", used in split rows' fileIds. */
fun categorySlug(category: String): String =
    category.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

/** The rows that make up one receipt: its own row and its split rows (but not "app-10" for "app-1"). */
fun receiptGroup(baseFileId: String, rows: List<Expense>): List<Expense> =
    rows.filter { it.fileId == baseFileId || it.fileId.startsWith(baseFileId + Expense.SPLIT_SEPARATOR) }

/** Known categories: the defaults plus any already used, matched case-insensitively, first spelling wins. */
fun knownCategories(defaults: List<String>, rows: List<Expense>): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    for (c in defaults + rows.map { it.category.clean() }) if (c.isNotEmpty()) map.putIfAbsent(c.lowercase(), c)
    return map
}
