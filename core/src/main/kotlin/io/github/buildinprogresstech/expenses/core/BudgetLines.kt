package io.github.buildinprogresstech.expenses.core

import kotlin.math.abs

const val MAX_LINES_PER_CATEGORY = 20
const val MAX_LINE_NAME = 40
const val ADJUSTMENT_NAME = "Adjustment"
const val BUDGET_SO_FAR = "Budget so far"

/** A line inside a budget: an ordinary [LINE] typed by the user or the review's [ADJUSTMENT]. */
enum class LineKind(val id: String) {
    LINE("line"),
    ADJUSTMENT("adjustment");

    companion object {
        fun of(id: String?): LineKind? = entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}

/**
 * One named line of a category's budget. [category] is "" for an unassigned line waiting for a new category after
 * its own was removed; [removedFrom] remembers the removed category's name. [position] orders lines within their
 * bucket, with the Adjustment always last.
 */
data class BudgetLine(
    val id: String,
    val category: String,
    val name: String,
    val amount: Double,
    val period: BudgetPeriod = BudgetPeriod.MONTHLY,
    val kind: LineKind = LineKind.LINE,
    val position: Int = 0,
    val removedFrom: String = "",
)

/** The lines after a line edit and the category budgets they produce. */
data class LinesResult(val lines: List<BudgetLine>, val plans: Map<String, BudgetPlan>)

/** A structural change to budget lines. New line ids are made by the caller so the rules stay pure. */
sealed interface LineEdit {
    data class Split(val category: String, val ids: List<String>) : LineEdit
    data class UseOneAmount(val category: String) : LineEdit
    data class Add(val category: String, val id: String, val name: String, val amountText: String, val period: BudgetPeriod) : LineEdit
    data class Rename(val id: String, val name: String) : LineEdit
    data class Remove(val id: String) : LineEdit
    data class MoveTo(val id: String, val category: String, val splitId: String) : LineEdit
    data class Reorder(val id: String, val by: Int) : LineEdit
    data class AssignRemoved(val removedFrom: String, val category: String, val splitId: String) : LineEdit
    data class DeleteRemoved(val removedFrom: String) : LineEdit
    data class RemoveAdjustment(val category: String) : LineEdit
}

private fun listed(name: String, categories: List<String>): String? =
    categories.firstOrNull { it.equals(name.clean(), ignoreCase = true) }

private fun planOf(category: String, plans: Map<String, BudgetPlan>): BudgetPlan? =
    plans.entries.firstOrNull { it.key.equals(category, ignoreCase = true) }?.value

private fun bucketOf(line: BudgetLine, lines: List<BudgetLine>): List<BudgetLine> =
    if (line.category.isNotEmpty()) {
        lines.filter { it.category.equals(line.category, ignoreCase = true) }
    } else {
        lines.filter { it.category.isEmpty() && it.removedFrom.equals(line.removedFrom, ignoreCase = true) }
    }

private fun ordinary(lines: List<BudgetLine>): List<BudgetLine> = lines.filter { it.kind == LineKind.LINE }

private fun periodOf(lines: List<BudgetLine>): BudgetPeriod =
    if (lines.any { it.period == BudgetPeriod.YEARLY && it.amount != 0.0 }) BudgetPeriod.YEARLY else BudgetPeriod.MONTHLY

private fun inPeriod(line: BudgetLine, p: BudgetPeriod): Double = when {
    p == BudgetPeriod.YEARLY && line.period == BudgetPeriod.MONTHLY -> line.amount * 12
    p == BudgetPeriod.MONTHLY && line.period == BudgetPeriod.YEARLY -> line.amount / 12
    else -> line.amount
}

private fun bucketKey(line: BudgetLine): String =
    if (line.category.isNotEmpty()) line.category.lowercase() else "\u0000" + line.removedFrom.lowercase()

/** Numbers each category (or unassigned group) 0..n−1 in order, always putting Adjustment lines last. */
internal fun renumbered(lines: List<BudgetLine>): List<BudgetLine> =
    lines.groupBy(::bucketKey).values.flatMap { bucket ->
        bucket
            .sortedWith(compareBy<BudgetLine> { it.kind == LineKind.ADJUSTMENT }.thenBy { it.position })
            .mapIndexed { i, l -> l.copy(position = i) }
    }

/** Lines whose category is in [categories], spelled as listed, plus unassigned lines. */
private fun normalized(categories: List<String>, lines: List<BudgetLine>): List<BudgetLine> =
    linesAfterCategoryEdit(categories, lines).map { l ->
        if (l.category.isEmpty()) l else l.copy(category = listed(l.category, categories)!!)
    }

/** The first name problem (or null) and the cleaned name. [owner] is the category, or the removed name. */
private fun nameProblem(
    raw: String,
    siblings: List<BudgetLine>,
    exceptId: String?,
    owner: String,
): Pair<String?, String> {
    val name = raw.clean()
    val problem = when {
        name.isEmpty() -> "Type a name for the item"
        name.length > MAX_LINE_NAME -> "Item names can be at most $MAX_LINE_NAME characters"
        name.equals(ADJUSTMENT_NAME, ignoreCase = true) -> "Adjustment is used by the budget review"
        siblings.any { it.id != exceptId && it.name.equals(name, ignoreCase = true) } -> "$name is already an item in $owner"
        else -> null
    }
    return problem to name
}

/** The first amount problem for [text] (blank means 0) or null, and the parsed amount. */
private fun amountProblem(text: String, currency: String, label: String): Pair<String?, Double> {
    if (text.isBlank()) return null to 0.0
    val a = parsePrice(text, currency)
    val problem = when {
        a == null -> "$label: not a number"
        a < 0 -> "$label: can't be negative"
        amountTooLarge(a, currency, currency) -> "$label: too large"
        else -> null
    }
    return problem to (a ?: 0.0)
}

private fun requireNewId(id: String, lines: List<BudgetLine>) {
    require(id.isNotBlank() && lines.none { it.id == id }) { "That item already exists" }
}

private fun maxOrdinaryPosition(lines: List<BudgetLine>): Int = ordinary(lines).maxOfOrNull { it.position } ?: -1

/**
 * Builds the final [LinesResult]: renumbers lines, drops the plan of a category that lost all its lines (unless
 * [override] says otherwise), and recomputes every lined category's budget with [plansWithLines].
 */
private fun finish(
    categories: List<String>,
    plans: Map<String, BudgetPlan>,
    before: List<BudgetLine>,
    after: List<BudgetLine>,
    override: Map<String, BudgetPlan?> = emptyMap(),
): LinesResult {
    val out = renumbered(after)
    val base = LinkedHashMap<String, BudgetPlan>()
    for (c in categories) {
        val p = when {
            override.containsKey(c) -> override[c]
            linesOf(c, before).isNotEmpty() && linesOf(c, out).isEmpty() -> null
            else -> planOf(c, plans)
        }
        if (p != null) base[c] = p
    }
    return LinesResult(out, plansWithLines(categories, base, out))
}

/**
 * The budget a set of lines adds up to: YEARLY when any ordinary line has a non-zero yearly amount, otherwise
 * MONTHLY; the Adjustment counts in that period (× 12 or ÷ 12), summed exactly and rounded once (ADR 0031).
 * Null when there are no lines or the total is 0 or less.
 */
fun derivedPlan(lines: List<BudgetLine>): BudgetPlan? {
    if (lines.isEmpty()) return null
    val p = periodOf(ordinary(lines))
    val amt = r2(lines.sumOf { inPeriod(it, p) })
    return if (amt <= 0.0) null else BudgetPlan(amt, p)
}

/** The lines of [category] (matched ignoring case), in position order with the Adjustment last. */
fun linesOf(category: String, lines: List<BudgetLine>): List<BudgetLine> =
    lines
        .filter { it.category.isNotEmpty() && it.category.equals(category.clean(), ignoreCase = true) }
        .sortedWith(compareBy<BudgetLine> { it.kind == LineKind.ADJUSTMENT }.thenBy { it.position })

/**
 * The budgets for listed categories in [categories] order (listed spelling): a category with lines gets its
 * [derivedPlan] (omitted when that is null), a category without lines keeps its plan from [plans]. Plans for
 * unlisted categories are dropped.
 */
fun plansWithLines(
    categories: List<String>,
    plans: Map<String, BudgetPlan>,
    lines: List<BudgetLine>,
): Map<String, BudgetPlan> {
    val out = LinkedHashMap<String, BudgetPlan>()
    for (c in categories) {
        val own = linesOf(c, lines)
        val p = if (own.isNotEmpty()) derivedPlan(own) else planOf(c, plans)
        if (p != null) out[c] = p
    }
    return out
}

/**
 * Moves lines whose non-empty category is no longer in [categories] to unassigned ([BudgetLine.category] = "",
 * [BudgetLine.removedFrom] = the old category), dropping their Adjustment lines. Already-unassigned lines and
 * listed categories' lines are left unchanged in input order; only unassigned groups that received lines are
 * renumbered.
 */
fun linesAfterCategoryEdit(categories: List<String>, lines: List<BudgetLine>): List<BudgetLine> {
    val receivedKeys = mutableSetOf<String>()
    val moved = lines.mapNotNull { l ->
        if (l.category.isNotEmpty() && listed(l.category, categories) == null) {
            if (l.kind == LineKind.ADJUSTMENT) {
                null
            } else {
                receivedKeys += l.category.lowercase()
                l.copy(category = "", removedFrom = l.category)
            }
        } else {
            l
        }
    }
    if (receivedKeys.isEmpty()) return moved

    val newPositions = moved
        .filter { it.category.isEmpty() && it.removedFrom.lowercase() in receivedKeys }
        .groupBy { it.removedFrom.lowercase() }
        .values
        .flatMap { group -> renumbered(group) }
        .associate { it.id to it.position }
    return moved.map { l -> newPositions[l.id]?.let { p -> l.copy(position = p) } ?: l }
}

/** Starter (name, period) pairs for [category] matched ignoring case; region values come from [region]. */
fun starterLines(category: String, region: TaxRegion): List<Pair<String, BudgetPeriod>> {
    val m = BudgetPeriod.MONTHLY
    val y = BudgetPeriod.YEARLY
    return when (category.clean().lowercase()) {
        "groceries" -> listOf("Weekly shop" to m, "Bulk store run" to m)
        "dining" -> listOf("Restaurants" to m, "Takeout" to m, "Coffee" to m)
        "transport" -> listOf("Gas" to m, "Transit" to m, "Parking" to m, "Car maintenance" to y)
        "utilities" -> listOf((if (region.canadian) "Hydro" else "Electricity") to m, "Heating" to m, "Water" to m, "Phone & internet" to m)
        "shopping" -> listOf("Clothes" to m, "Household items" to m)
        "travel" -> listOf("Big trip" to y, "Weekend trips" to m)
        "entertainment" -> listOf("Streaming" to m, "Events" to m, "Hobbies" to m)
        "home improvement" -> listOf("Repairs" to y, "Furniture" to y)
        "health" -> listOf("Prescriptions" to m, "Dental" to y, "Fitness" to m)
        "housing" -> listOf("Rent or mortgage" to m, "Property tax" to y, "Condo fees" to m)
        "insurance" -> listOf("Car insurance" to m, "Home or tenant insurance" to m, "Life insurance" to m)
        "kids" -> listOf("Childcare" to m, "Activities" to m, "Clothes" to m)
        "pets" -> listOf("Food" to m, "Vet" to y)
        "debt" -> listOf("Credit card" to m, "Loan payment" to m)
        "savings" -> if (region.canadian) {
            listOf("RRSP" to m, "TFSA" to m, "FHSA" to m, "Emergency fund" to m)
        } else {
            listOf("Retirement" to m, "Investments" to m, "Emergency fund" to m)
        }
        else -> emptyList()
    }
}

/** The first problem with adding a line named [name] of amount [amountText] to [category], matching [editLines]' refusals. */
fun addLineProblem(
    categories: List<String>,
    lines: List<BudgetLine>,
    category: String,
    name: String,
    amountText: String,
    currency: String,
): String? {
    val cur = normalized(categories, lines)
    val cat = listed(category, categories) ?: return "${category.clean()} isn't a category"
    val sibs = linesOf(cat, cur)
    if (sibs.isEmpty()) return "$cat isn't broken down into items"
    val (nameErr, cleanedName) = nameProblem(name, sibs, null, cat)
    if (nameErr != null) return nameErr
    if (ordinary(sibs).size >= MAX_LINES_PER_CATEGORY) return "At most $MAX_LINES_PER_CATEGORY items in $cat"
    return amountProblem(amountText, currency, "$cat · $cleanedName").first
}

/** The first problem with renaming line [id] to [name], matching [editLines]' refusals. */
fun renameLineProblem(categories: List<String>, lines: List<BudgetLine>, id: String, name: String): String? {
    val cur = normalized(categories, lines)
    val line = cur.firstOrNull { it.id == id } ?: return "That item no longer exists"
    if (line.kind == LineKind.ADJUSTMENT) return "The adjustment can't be renamed; remove it instead"
    val owner = line.category.ifEmpty { line.removedFrom }
    return nameProblem(name, bucketOf(line, cur), line.id, owner).first
}

/**
 * Applies one structural line [edit] ([LineEdit]) to [lines] and returns the new lines and category budgets
 * (positions renumbered 0..n−1 per category, Adjustment last). [region] picks starter lines for Split and
 * [currency] validates new line amounts. Refusals throw [IllegalArgumentException] inside the failed [Result].
 */
fun editLines(
    categories: List<String>,
    plans: Map<String, BudgetPlan>,
    lines: List<BudgetLine>,
    edit: LineEdit,
    region: TaxRegion,
    currency: String,
): Result<LinesResult> = runCatching {
    val cur = normalized(categories, lines)

    fun requireCategory(name: String): String =
        listed(name, categories) ?: throw IllegalArgumentException("${name.clean()} isn't a category")

    fun find(id: String): BudgetLine =
        cur.firstOrNull { it.id == id } ?: throw IllegalArgumentException("That item no longer exists")

    fun addBudgetSoFar(target: String, splitId: String, working: List<BudgetLine>): Pair<List<BudgetLine>, List<BudgetLine>> {
        val existing = linesOf(target, working)
        val p = planOf(target, plans)
        if (existing.isNotEmpty() || p == null || p.amount <= 0.0) return working to existing
        requireNewId(splitId, working)
        val line = BudgetLine(splitId, target, BUDGET_SO_FAR, p.amount, p.period, LineKind.LINE, 0)
        val nextWorking = working + line
        return nextWorking to (existing + line)
    }

    when (edit) {
        is LineEdit.Split -> {
            val cat = requireCategory(edit.category)
            require(linesOf(cat, cur).isEmpty()) { "$cat is already broken down" }
            val plan = planOf(cat, plans)?.takeIf { it.amount > 0.0 }
            val starters = starterLines(cat, region)
            var specs = (if (plan != null) listOf(Triple(BUDGET_SO_FAR, plan.period, plan.amount)) else emptyList()) +
                starters.map { (n, p) -> Triple(n, p, 0.0) }
            if (specs.isEmpty()) {
                val fallbackName = if (cat.equals(ADJUSTMENT_NAME, ignoreCase = true)) "Budget" else cat
                specs = listOf(Triple(fallbackName, BudgetPeriod.MONTHLY, 0.0))
            }
            require(edit.ids.size >= specs.size) { "Not enough line ids" }
            var next = cur
            val created = specs.mapIndexed { i, (name, period, amount) ->
                val id = edit.ids[i]
                requireNewId(id, next)
                val line = BudgetLine(id, cat, name, amount, period, LineKind.LINE, i)
                next += line
                line
            }
            finish(categories, plans, cur, cur + created)
        }
        is LineEdit.UseOneAmount -> {
            val cat = requireCategory(edit.category)
            val own = linesOf(cat, cur)
            require(own.isNotEmpty()) { "$cat isn't broken down into items" }
            val derived = derivedPlan(own)
            val next = cur.filterNot { it.category.isNotEmpty() && it.category.equals(cat, ignoreCase = true) }
            finish(categories, plans, cur, next, mapOf(cat to derived))
        }
        is LineEdit.Add -> {
            addLineProblem(categories, lines, edit.category, edit.name, edit.amountText, currency)
                ?.let { throw IllegalArgumentException(it) }
            val cat = requireCategory(edit.category)
            val sibs = linesOf(cat, cur)
            val cleanedName = edit.name.clean()
            val amount = amountProblem(edit.amountText, currency, "$cat · $cleanedName").second
            requireNewId(edit.id, cur)
            val line = BudgetLine(edit.id, cat, cleanedName, amount, edit.period, LineKind.LINE, maxOrdinaryPosition(sibs) + 1)
            finish(categories, plans, cur, cur + line)
        }
        is LineEdit.Rename -> {
            renameLineProblem(categories, lines, edit.id, edit.name)?.let { throw IllegalArgumentException(it) }
            val line = find(edit.id)
            val cleanedName = edit.name.clean()
            val next = cur.map { if (it.id == line.id) it.copy(name = cleanedName) else it }
            finish(categories, plans, cur, next)
        }
        is LineEdit.Remove -> {
            val line = find(edit.id)
            finish(categories, plans, cur, cur.filterNot { it.id == line.id })
        }
        is LineEdit.MoveTo -> {
            val line = find(edit.id)
            require(line.kind != LineKind.ADJUSTMENT) { "The adjustment can't be moved; remove it instead" }
            val target = requireCategory(edit.category)
            require(!line.category.equals(target, ignoreCase = true)) { "Pick another category" }
            val (working, tgtLines) = addBudgetSoFar(target, edit.splitId, cur)
            val (nameErr, _) = nameProblem(line.name, tgtLines, line.id, target)
            require(nameErr == null) { nameErr.orEmpty() }
            require(ordinary(tgtLines).size + 1 <= MAX_LINES_PER_CATEGORY) { "At most $MAX_LINES_PER_CATEGORY items in $target" }
            val moved = line.copy(category = target, removedFrom = "", position = maxOrdinaryPosition(tgtLines) + 1)
            val next = working.map { if (it.id == line.id) moved else it }
            finish(categories, plans, cur, next)
        }
        is LineEdit.Reorder -> {
            val line = find(edit.id)
            require(line.kind != LineKind.ADJUSTMENT) { "The adjustment can't be moved; remove it instead" }
            val sib = ordinary(bucketOf(line, cur)).sortedBy { it.position }
            val i = sib.indexOfFirst { it.id == line.id }
            val j = (i + edit.by).coerceIn(0, sib.lastIndex)
            val reordered = sib.toMutableList().apply { add(j, removeAt(i)) }
            val positions = reordered.mapIndexed { idx, l -> l.id to idx }.toMap()
            val next = cur.map { l -> positions[l.id]?.let { p -> l.copy(position = p) } ?: l }
            finish(categories, plans, cur, next)
        }
        is LineEdit.AssignRemoved -> {
            val group = cur.filter {
                it.category.isEmpty() && it.removedFrom.equals(edit.removedFrom.clean(), ignoreCase = true)
            }
            require(group.isNotEmpty()) { "That item no longer exists" }
            val target = requireCategory(edit.category)
            val moved = group.filter { it.kind != LineKind.ADJUSTMENT }
                .sortedWith(compareBy<BudgetLine> { it.position })
            val groupIds = group.mapTo(mutableSetOf()) { it.id }
            val (working, tgtLines) = addBudgetSoFar(target, edit.splitId, cur.filterNot { it.id in groupIds })

            val checkSibs = tgtLines.toMutableList()
            for (m in moved) {
                val (nameErr, _) = nameProblem(m.name, checkSibs, m.id, target)
                require(nameErr == null) { nameErr.orEmpty() }
                checkSibs += m.copy(category = target)
            }
            require(ordinary(tgtLines).size + moved.size <= MAX_LINES_PER_CATEGORY) {
                "At most $MAX_LINES_PER_CATEGORY items in $target"
            }
            var pos = maxOrdinaryPosition(tgtLines)
            val appended = moved.map { m ->
                pos += 1
                m.copy(category = target, removedFrom = "", position = pos)
            }
            finish(categories, plans, cur, working + appended)
        }
        is LineEdit.DeleteRemoved -> {
            val group = cur.filter {
                it.category.isEmpty() && it.removedFrom.equals(edit.removedFrom.clean(), ignoreCase = true)
            }
            require(group.isNotEmpty()) { "That item no longer exists" }
            val groupIds = group.mapTo(mutableSetOf()) { it.id }
            finish(categories, plans, cur, cur.filterNot { it.id in groupIds })
        }
        is LineEdit.RemoveAdjustment -> {
            val cat = requireCategory(edit.category)
            val sibs = linesOf(cat, cur)
            require(sibs.isNotEmpty()) { "$cat isn't broken down into items" }
            require(sibs.any { it.kind == LineKind.ADJUSTMENT }) { "That item no longer exists" }
            val next = cur.filterNot {
                it.category.isNotEmpty() && it.category.equals(cat, ignoreCase = true) && it.kind == LineKind.ADJUSTMENT
            }
            finish(categories, plans, cur, next)
        }
    }
}

/**
 * The lines and budgets after typing amounts ([typed]) and periods ([periods]) into line fields (keyed by line id),
 * read like prices in [currency]. A blank amount is 0 and keeps the line; categories keep their derived budgets.
 * Every problem is reported together ("<category> · <line>: …", unknown ids as "That item no longer exists", and
 * Adjustment lines refused) and on failure nothing is changed.
 */
fun editLineAmounts(
    categories: List<String>,
    plans: Map<String, BudgetPlan>,
    lines: List<BudgetLine>,
    typed: Map<String, String>,
    periods: Map<String, BudgetPeriod>,
    currency: String,
): Result<LinesResult> = runCatching {
    val cur = normalized(categories, lines)
    val keys = typed.keys + periods.keys
    val matchedIds = mutableSetOf<String>()
    val problems = mutableListOf<String>()
    val next = mutableListOf<BudgetLine>()

    for (line in cur) {
        if (line.id !in keys) {
            next += line
            continue
        }
        matchedIds += line.id
        if (line.kind == LineKind.ADJUSTMENT) {
            problems += "Adjustment is used by the budget review"
            next += line
            continue
        }
        val period = periods[line.id] ?: line.period
        if (!typed.containsKey(line.id)) {
            next += line.copy(period = period)
        } else {
            val label = "${line.category.ifEmpty { line.removedFrom }} · ${line.name}"
            val (err, amount) = amountProblem(typed[line.id].orEmpty(), currency, label)
            if (err != null) {
                problems += err
                next += line
            } else {
                next += line.copy(amount = amount, period = period)
            }
        }
    }
    if (keys.any { it !in matchedIds }) problems += "That item no longer exists"
    require(problems.isEmpty()) { problems.joinToString("\n") }
    finish(categories, plans, cur, next)
}

/**
 * Applies the budget review's Set: for each listed category in [changes] (finite target amounts matched ignoring
 * case), a plain category gets the target as its budget (removed at ≤ 0, keeping its current period or MONTHLY), and
 * a lined category gets its Adjustment set so the total in its derived period equals the target (negative allowed;
 * 0 or less than half a cent removes it). Unassigned lines and other categories are untouched.
 */
fun adjustTo(
    categories: List<String>,
    plans: Map<String, BudgetPlan>,
    lines: List<BudgetLine>,
    changes: Map<String, Double>,
    newAdjustmentId: (String) -> String,
): LinesResult {
    val cur = normalized(categories, lines)
    val ps = LinkedHashMap<String, BudgetPlan>()
    for (c in categories) planOf(c, plans)?.let { ps[c] = it }
    var next = cur

    for ((key, raw) in changes) {
        val cat = listed(key, categories) ?: continue
        if (!raw.isFinite()) continue
        val t = r2(raw)
        val lined = linesOf(cat, next)
        if (lined.isEmpty()) {
            if (t <= 0.0) ps.remove(cat) else ps[cat] = BudgetPlan(t, ps[cat]?.period ?: BudgetPeriod.MONTHLY)
            continue
        }

        val others = ordinary(lined)
        val period = periodOf(others)
        val adj = r2(t - others.sumOf { inPeriod(it, period) })
        val oldAdjustment = lined.firstOrNull { it.kind == LineKind.ADJUSTMENT }
        next = next.filterNot {
            it.category.isNotEmpty() && it.category.equals(cat, ignoreCase = true) && it.kind == LineKind.ADJUSTMENT
        }
        if (abs(adj) >= 0.005) {
            next = next + BudgetLine(
                id = oldAdjustment?.id ?: newAdjustmentId(cat),
                category = cat,
                name = ADJUSTMENT_NAME,
                amount = adj,
                period = period,
                kind = LineKind.ADJUSTMENT,
                position = Int.MAX_VALUE,
            )
        }
    }
    return finish(categories, ps, cur, next)
}
