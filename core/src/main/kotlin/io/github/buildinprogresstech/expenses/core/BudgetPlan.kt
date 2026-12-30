package io.github.buildinprogresstech.expenses.core

val DEFAULT_BUDGET_GROUPS = listOf("Needs", "Wants", "Savings")
const val MAX_BUDGET_GROUPS = 8
const val MAX_BUDGET_GROUP_LENGTH = 24
const val SAVE_TARGET = 0.05
const val META_INCOME = "budget.income"

enum class BudgetPeriod(val id: String) {
    MONTHLY("monthly"),
    YEARLY("yearly");

    companion object {
        fun of(id: String?): BudgetPeriod? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

data class BudgetPlan(val amount: Double, val period: BudgetPeriod = BudgetPeriod.MONTHLY) {
    val monthly: Double get() = if (period == BudgetPeriod.YEARLY) amount / 12 else amount
}

/** A change to the ordered budget group list. */
sealed interface GroupEdit {
    data class Add(val name: String) : GroupEdit
    data class Rename(val from: String, val to: String) : GroupEdit
    data class Remove(val name: String, val moveTo: String) : GroupEdit
    data class Move(val name: String, val by: Int) : GroupEdit
}

/** Applies one change to the budget group list; matching is by cleaned name, ignoring case. */
fun editGroups(current: List<String>, edit: GroupEdit): Result<List<String>> = runCatching {
    fun index(name: String) = current.indexOfFirst { it.equals(name.clean(), ignoreCase = true) }
    when (edit) {
        is GroupEdit.Add -> {
            val name = edit.name.clean()
            require(name.isNotEmpty()) { "Type a name for the group" }
            require(name.length <= MAX_BUDGET_GROUP_LENGTH) { "Group names can be at most $MAX_BUDGET_GROUP_LENGTH characters" }
            require(index(name) < 0) { "$name is already a group" }
            require(current.size < MAX_BUDGET_GROUPS) { "At most $MAX_BUDGET_GROUPS groups" }
            current + name
        }
        is GroupEdit.Rename -> {
            val i = index(edit.from)
            require(i >= 0) { "${edit.from} isn't a group" }
            val name = edit.to.clean()
            require(name.isNotEmpty()) { "Type a name for the group" }
            require(name.length <= MAX_BUDGET_GROUP_LENGTH) { "Group names can be at most $MAX_BUDGET_GROUP_LENGTH characters" }
            val dup = index(name)
            require(dup < 0 || dup == i) { "$name is already a group" }
            current.toMutableList().apply { set(i, name) }
        }
        is GroupEdit.Remove -> {
            val i = index(edit.name)
            require(i >= 0) { "${edit.name} isn't a group" }
            require(current.size > 1) { "Keep at least one group" }
            val target = index(edit.moveTo)
            require(target >= 0 && target != i) { "Pick another group for its categories" }
            current.filterIndexed { j, _ -> j != i }
        }
        is GroupEdit.Move -> {
            val i = index(edit.name)
            require(i >= 0) { "${edit.name} isn't a group" }
            val j = (i + edit.by).coerceIn(0, current.lastIndex)
            current.toMutableList().apply { add(j, removeAt(i)) }
        }
    }
}

/** Default group name by lower-case category name. */
val DEFAULT_GROUP_OF: Map<String, String> = mapOf(
    "groceries" to "Needs",
    "transport" to "Needs",
    "utilities" to "Needs",
    "home improvement" to "Needs",
    "health" to "Needs",
    "housing" to "Needs",
    "insurance" to "Needs",
    "kids" to "Needs",
    "pets" to "Needs",
    "debt" to "Needs",
    "dining" to "Wants",
    "shopping" to "Wants",
    "travel" to "Wants",
    "entertainment" to "Wants",
    "other" to "Wants",
    "savings" to "Savings",
)

/** Wants in its listed spelling, else the first group. */
fun fallbackGroup(groups: List<String>): String =
    groups.firstOrNull { it.equals("Wants", ignoreCase = true) } ?: groups.first()

/** The resolved group for a category: [assigned] if it exists in [groups], else its default, else [fallbackGroup]. */
fun groupFor(category: String, assigned: String?, groups: List<String>): String {
    assigned?.let { a -> groups.firstOrNull { it.equals(a.clean(), ignoreCase = true) }?.let { return it } }
    DEFAULT_GROUP_OF[category.lowercase()]?.let { d -> groups.firstOrNull { it.equals(d, ignoreCase = true) }?.let { return it } }
    return fallbackGroup(groups)
}

/** Every category in [categories] mapped to its resolved group, in category order. [assigned] is keyed by lower-case category. */
fun categoryGroups(categories: List<String>, assigned: Map<String, String>, groups: List<String>): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for (c in categories) out[c] = groupFor(c, assigned[c.lowercase()], groups)
    return out
}

/** Updated resolved assignments after a group edit; the caller writes them to every category row. */
fun assignmentsAfterGroupEdit(resolved: Map<String, String>, edit: GroupEdit, newGroups: List<String>): Map<String, String> =
    when (edit) {
        is GroupEdit.Rename -> {
            val to = newGroups.firstOrNull { it.equals(edit.to, ignoreCase = true) } ?: edit.to.clean()
            resolved.mapValues { (_, g) -> if (g.equals(edit.from, ignoreCase = true)) to else g }
        }
        is GroupEdit.Remove -> {
            val target = newGroups.firstOrNull { it.equals(edit.moveTo, ignoreCase = true) } ?: edit.moveTo.clean()
            resolved.mapValues { (_, g) -> if (g.equals(edit.name, ignoreCase = true)) target else g }
        }
        is GroupEdit.Add, is GroupEdit.Move -> resolved
    }

/**
 * Parses a monthly take-home income typed in the home [currency]: blank or zero clears it (null); negative,
 * non-numeric or too large amounts are refused.
 */
fun parseIncome(text: String, currency: String): Result<Double?> {
    if (text.isBlank()) return Result.success(null)
    // Unlike a single price, an income is often typed with a thousands comma ("5,200"); a decimal comma ("4,50") stays.
    val normalized = text.replace(Regex(",(?=\\d{3}(?:\\D|$))"), "")
    val amount = parsePrice(normalized, currency)
    return when {
        amount == null -> Result.failure(IllegalArgumentException("Income: not a number"))
        amount < 0 -> Result.failure(IllegalArgumentException("Income: can't be negative"))
        amountTooLarge(amount, currency, currency) -> Result.failure(IllegalArgumentException("Income: too large"))
        amount == 0.0 -> Result.success(null)
        else -> Result.success(amount)
    }
}

/** Saved income from meta: a finite number > 0, else null. */
fun incomeFromMeta(value: String?): Double? = value?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

data class BudgetSummary(
    val income: Double?,
    val byGroup: List<Pair<String, Double>>,
    val planned: Double,
    val left: Double?,
    val leftShare: Double?,
    val belowTarget: Boolean,
)

/** Monthly planned totals per group and what's left of [income], against the [SAVE_TARGET] saving share. */
fun budgetSummary(
    income: Double?,
    groups: List<String>,
    categoryGroups: Map<String, String>,
    monthly: Map<String, Double>,
): BudgetSummary {
    val byGroup = groups.map { g ->
        g to monthly.entries.filter { (c, _) -> categoryGroups[c] == g }.sumOf { it.value }
    }
    val planned = byGroup.sumOf { it.second }
    val left = income?.let { it - planned }
    val leftShare = if (income != null && left != null) left / income else null
    val belowTarget = income != null && left != null && left >= 0 && leftShare != null && leftShare < SAVE_TARGET
    return BudgetSummary(income, byGroup, planned, left, leftShare, belowTarget)
}

data class GroupTotal(val group: String, val spent: Double, val budget: Double, val categories: List<String>)

/**
 * Group totals for the dashboard's budget view: categories with a monthly budget > 0 or non-zero spend this month,
 * sorted by spent descending inside each group. Groups come in group order and empty ones are dropped.
 */
fun groupTotals(
    groups: List<String>,
    categoryGroups: Map<String, String>,
    spent: Map<String, Double>,
    monthly: Map<String, Double>,
): List<GroupTotal> {
    fun <T> valueFor(map: Map<String, T>, category: String): T? =
        map.entries.firstOrNull { it.key.equals(category, ignoreCase = true) }?.value

    val categories = (monthly.keys + spent.keys).filter { c ->
        (valueFor(monthly, c) ?: 0.0) > 0.0 || (valueFor(spent, c) ?: 0.0) != 0.0
    }
    return groups.mapNotNull { g ->
        val inGroup = categories.filter { c ->
            val resolved = valueFor(categoryGroups, c) ?: fallbackGroup(groups)
            resolved == g
        }.sortedByDescending { valueFor(spent, it) ?: 0.0 }
        if (inGroup.isEmpty()) null
        else GroupTotal(
            group = g,
            spent = inGroup.sumOf { valueFor(spent, it) ?: 0.0 },
            budget = inGroup.sumOf { valueFor(monthly, it) ?: 0.0 },
            categories = inGroup,
        )
    }
}
