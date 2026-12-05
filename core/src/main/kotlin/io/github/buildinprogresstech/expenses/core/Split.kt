package io.github.buildinprogresstech.expenses.core

import kotlin.math.abs

/** One line item of a receipt as the user left it in the split screen. tax == null means not answered yet. */
data class SplitItem(
    val name: String,
    val price: Double,
    val tax: Tax?,
    val category: String,
    val readName: String = name,
)

data class CategoryAmount(val category: String, val amount: Double)

data class SplitResult(
    /** Printed tax / the tax the answers expect (1 = they match). */
    val scale: Double,
    val scaledToReceipt: Boolean,
    /** Each item with its tax share, rounded to the cent. */
    val itemAmounts: List<Double>,
    /** Categories split off the receipt, biggest first, each rounded to the cent. */
    val others: List<CategoryAmount>,
    val splitSum: Double,
    /** What stays in the receipt's own category; the receipt total never changes. */
    val remainder: Double,
    /** All items with tax; should be close to the receipt total. */
    val itemsTotal: Double,
    val unknownTax: Int,
    val errors: List<String>,
) {
    val ok: Boolean get() = errors.isEmpty()

    /** The tax answers don't match the printed tax well (more than 15 % off): worth a warning, not an error. */
    val scaleWarning: Boolean get() = scaledToReceipt && unknownTax == 0 && abs(scale - 1) > 0.15
}

const val MAX_ITEMS = 150
const val MAX_AMOUNT = 100_000.0

/**
 * Splits one receipt across categories. Each item gets its own rate (full, reduced or none, from [region]), scaled
 * so the items' tax adds up to the tax printed on the receipt (plain rates when no tax was read). Each split-off category is
 * rounded to the cent and the receipt's own category keeps the rest.
 *
 * Ported from the app's splitMath and the n8n Check Split node; both had the same maths.
 *
 * @param categories known categories (lower-case key -> spelling); null skips the category check.
 */
fun computeSplit(
    items: List<SplitItem>,
    baseCategory: String,
    total: Double,
    receiptTax: Double?,
    region: TaxRegion,
    categories: Map<String, String>? = null,
): SplitResult {
    val errors = mutableListOf<String>()
    if (items.isEmpty()) errors += "No items"
    if (items.size > MAX_ITEMS) errors += "Too many items (at most $MAX_ITEMS)"
    if (items.any { it.name.isBlank() }) errors += "Every item needs a name"
    if (items.any { it.price == 0.0 }) errors += "An item has no price"
    if (items.any { abs(it.price) >= MAX_AMOUNT }) errors += "An item's price is too large"
    if (categories != null) {
        items.map { it.category }.distinct().filter { categories[it.clean().lowercase()] == null }
            .forEach { errors += "Unknown category: $it" }
    }
    val unknown = items.count { it.tax == null }
    if (unknown > 0) errors += "Pick ${region.choiceList()} for ${if (unknown == 1) "1 item" else "$unknown items"}"

    fun rate(it: SplitItem) = it.tax?.let(region::rate) ?: 0.0
    val expected = items.sumOf { it.price * rate(it) }
    val scaledToReceipt = (receiptTax ?: 0.0) > 0 && expected > 0
    val scale = if (scaledToReceipt) receiptTax!! / expected else 1.0
    val amounts = items.map { it.price * (1 + rate(it) * scale) }

    val byCat = LinkedHashMap<String, Double>()
    items.forEachIndexed { i, it ->
        val cat = categories?.get(it.category.clean().lowercase()) ?: it.category
        byCat[cat] = (byCat[cat] ?: 0.0) + amounts[i]
    }
    val others = byCat.filterKeys { it != baseCategory }
        .map { (c, a) -> CategoryAmount(c, r2(a)) }
        .sortedByDescending { it.amount }
    val splitSum = r2(others.sumOf { it.amount })

    others.filter { it.amount <= 0 }
        .forEach { errors += "${it.category} would be ${it.amount.money()}: move its discounts back with their items" }
    if (splitSum > total + 0.005) {
        errors += "The split (${splitSum.money()}) is more than the receipt total (${total.money()})"
    } else if (others.isNotEmpty() && splitSum >= total - 0.005) {
        errors += "Nothing would be left in $baseCategory. If the whole receipt is another category, change it with Edit instead"
    }

    return SplitResult(
        scale = scale,
        scaledToReceipt = scaledToReceipt,
        itemAmounts = amounts.map { r2(it) },
        others = others,
        splitSum = splitSum,
        remainder = r2(total - splitSum),
        itemsTotal = r2(amounts.sum()),
        unknownTax = unknown,
        errors = errors,
    )
}

sealed interface SplitPlan {
    data class Rejected(val errors: List<String>) : SplitPlan
    data class NotFound(val fileId: String) : SplitPlan

    /** Write [upserts] (the receipt's own row first) and delete [deleteIds] (categories no longer split off). */
    data class Ok(val upserts: List<Expense>, val deleteIds: List<String>, val result: SplitResult) : SplitPlan
}

/**
 * Turns a split into row changes: the receipt's own row keeps the remainder in its category, each other
 * category gets (or updates) a row "<fileId>~<slug>", and split rows of categories no longer used are deleted.
 * The sum of the receipt's rows (its total) stays the same. Moving every item back removes the split.
 */
fun planSplit(
    fileId: String,
    rows: List<Expense>,
    items: List<SplitItem>,
    receiptTax: Double?,
    region: TaxRegion,
    defaultCategories: List<String> = DEFAULT_CATEGORIES,
): SplitPlan {
    val baseId = fileId.clean().substringBefore(Expense.SPLIT_SEPARATOR)
    if (baseId.isEmpty()) return SplitPlan.Rejected(listOf("fileId is required"))
    val base = rows.firstOrNull { it.fileId == baseId } ?: return SplitPlan.NotFound(baseId)
    val group = receiptGroup(baseId, rows).filter { it.fileId != baseId }
    val total = r2(base.amount + group.sumOf { it.amount })
    if (total <= 0) return SplitPlan.Rejected(listOf("Refunds and \$0 receipts can't be split"))

    val categories = knownCategories(defaultCategories, rows)
    val baseCategory = base.category.clean().ifEmpty { "Other" }
    val result = computeSplit(items, baseCategory, total, receiptTax, region, categories)
    if (!result.ok) return SplitPlan.Rejected(result.errors)

    val namesByCat = items.groupBy { categories[it.category.clean().lowercase()] ?: it.category }
        .mapValues { (_, l) -> l.map { it.name.clean() } }
    val noFx = base.copy(homeAmount = null, homeCurrency = null, fxRate = null, fxSource = "")
    val splitRows = result.others.map { o ->
        noFx.copy(
            fileId = baseId + Expense.SPLIT_SEPARATOR + categorySlug(o.category),
            category = o.category,
            amount = o.amount,
            description = ("Split from ${base.merchant} receipt: " + namesByCat[o.category].orEmpty().joinToString(", ")).take(300),
        )
    }
    val keep = splitRows.map { it.fileId }.toSet()
    val stale = group.map { it.fileId }.filter { it !in keep }
    val rows = listOf(noFx.copy(amount = result.remainder)) + splitRows
    return SplitPlan.Ok(shareHomeAmount(base, group, total, rows), stale, result)
}

/**
 * A foreign receipt that already has its home amount keeps it when split: the home total (the receipt's rows
 * together) is shared between the new rows in proportion to their amounts, and they add up to it. Without a home
 * amount on every row (or in different currencies) the new rows start with none and wait for a rate.
 */
private fun shareHomeAmount(base: Expense, group: List<Expense>, total: Double, rows: List<Expense>): List<Expense> {
    val all = listOf(base) + group
    val home = base.homeCurrency ?: return rows
    if (all.any { it.homeCurrency != home || it.homeAmount == null || it.currency != base.currency }) return rows
    val homeTotal = r2(all.sumOf { it.homeAmount!! })
    if (homeTotal <= 0) return rows
    val shared = convertSplit(rows, home, homeTotal / total, base.fxSource)
    // A fetched or typed rate is the real one; only a typed statement amount has a rate worked out from it.
    val rate = base.fxRate
    return if (base.fxSource == FX_MANUAL || rate == null) shared else shared.map { it.copy(fxRate = rate) }
}
