package io.github.buildinprogresstech.expenses

import androidx.room.withTransaction
import io.github.buildinprogresstech.expenses.core.Backup
import io.github.buildinprogresstech.expenses.core.BackupBudget
import io.github.buildinprogresstech.expenses.core.BackupBudgetLine
import io.github.buildinprogresstech.expenses.core.BackupExpense
import io.github.buildinprogresstech.expenses.core.BackupItem
import io.github.buildinprogresstech.expenses.core.BackupReceipt
import io.github.buildinprogresstech.expenses.core.checkBackup
import io.github.buildinprogresstech.expenses.core.isBackedUpMeta
import io.github.buildinprogresstech.expenses.core.CategoryEdit
import io.github.buildinprogresstech.expenses.core.DeletePlan
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.FX_FETCHED
import io.github.buildinprogresstech.expenses.core.FX_MANUAL_RATE
import io.github.buildinprogresstech.expenses.core.FxQuote
import io.github.buildinprogresstech.expenses.core.fillRates
import io.github.buildinprogresstech.expenses.core.formatMoney
import io.github.buildinprogresstech.expenses.core.needsRate
import io.github.buildinprogresstech.expenses.core.spendAmount
import io.github.buildinprogresstech.expenses.core.reconcileFx
import io.github.buildinprogresstech.expenses.core.staleTypedRateRows
import io.github.buildinprogresstech.expenses.core.SaveDecision
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.SplitItem
import io.github.buildinprogresstech.expenses.core.SplitPlan
import io.github.buildinprogresstech.expenses.core.TokenUsage
import io.github.buildinprogresstech.expenses.core.UsageRow
import io.github.buildinprogresstech.expenses.core.quotaDay
import io.github.buildinprogresstech.expenses.core.usageCutoff
import io.github.buildinprogresstech.expenses.core.decideSave
import io.github.buildinprogresstech.expenses.core.budgetsAfterCategoryEdit
import io.github.buildinprogresstech.expenses.core.BudgetLine
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.LineEdit
import io.github.buildinprogresstech.expenses.core.LinesResult
import io.github.buildinprogresstech.expenses.core.adjustTo
import io.github.buildinprogresstech.expenses.core.editLineAmounts
import io.github.buildinprogresstech.expenses.core.editLines as coreEditLines
import io.github.buildinprogresstech.expenses.core.linesAfterCategoryEdit
import io.github.buildinprogresstech.expenses.core.linesOf
import io.github.buildinprogresstech.expenses.core.plansWithLines
import io.github.buildinprogresstech.expenses.core.DEFAULT_BUDGET_GROUPS
import io.github.buildinprogresstech.expenses.core.META_INCOME
import io.github.buildinprogresstech.expenses.core.incomeFromMeta
import io.github.buildinprogresstech.expenses.core.DEFAULT_REVIEW_THRESHOLD
import io.github.buildinprogresstech.expenses.core.META_REVIEW_THRESHOLD
import io.github.buildinprogresstech.expenses.core.reviewThresholdFromMeta
import io.github.buildinprogresstech.expenses.core.reviewThresholdProblem
import io.github.buildinprogresstech.expenses.core.reviewThresholdToMeta
import io.github.buildinprogresstech.expenses.core.categoryGroups as coreCategoryGroups
import io.github.buildinprogresstech.expenses.core.assignmentsAfterGroupEdit
import io.github.buildinprogresstech.expenses.core.editBudgetPlans
import io.github.buildinprogresstech.expenses.core.GroupEdit
import io.github.buildinprogresstech.expenses.core.editGroups as coreEditGroups
import io.github.buildinprogresstech.expenses.core.planStarters
import io.github.buildinprogresstech.expenses.core.parseIncome
import io.github.buildinprogresstech.expenses.core.editCategories
import io.github.buildinprogresstech.expenses.core.BackupCategoryStyle
import io.github.buildinprogresstech.expenses.core.CategoryStyle
import io.github.buildinprogresstech.expenses.core.categoryHints
import io.github.buildinprogresstech.expenses.core.listedCategory
import io.github.buildinprogresstech.expenses.core.restorableStyles
import io.github.buildinprogresstech.expenses.core.restorableGroups
import io.github.buildinprogresstech.expenses.core.restorableCategoryGroups
import io.github.buildinprogresstech.expenses.core.restorableLines
import io.github.buildinprogresstech.expenses.core.BackupCategoryGroup
import io.github.buildinprogresstech.expenses.core.styleCategory as coreStyleCategory
import io.github.buildinprogresstech.expenses.core.normalized
import io.github.buildinprogresstech.expenses.core.settingsFromMeta
import io.github.buildinprogresstech.expenses.core.validateSettings
import io.github.buildinprogresstech.expenses.core.planDelete
import io.github.buildinprogresstech.expenses.core.planSplit
import io.github.buildinprogresstech.expenses.core.receiptGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import io.github.buildinprogresstech.expenses.core.DEFAULT_CATEGORIES as CORE_DEFAULT_CATEGORIES
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/** One expense as the screens show it. amount is signed: a refund/return is negative and lowers its category's spend. */
data class Expense(
    val date: LocalDate,
    val merchant: String,
    val category: String,
    val amount: Double,
    val currency: String,
    val payment: String,
    val description: String,
    val fileId: String,
    val source: String,      // app, drive, slack, manual, none
    val hasReceipt: Boolean,
    /** In [homeCurrency], once an exchange rate is known; see :core's Fx.kt. */
    val homeAmount: Double? = null,
    val homeCurrency: String? = null,
    val fxRate: Double? = null,
    val fxSource: String = "",
) {
    val month: YearMonth get() = YearMonth.from(date)
    val editable get() = fileId.isNotBlank()
    /** A split receipt's extra rows have File ID '<receipt's File ID>~<category>'; this is the receipt's own. */
    val baseFileId get() = fileId.substringBefore('~')
    val isSplitPart get() = '~' in fileId
    /** Receipts (app or Drive) can be split item by item; refunds can't. */
    val splittable get() = hasReceipt && fileId.isNotBlank() && amount > 0

    /** For :core's rules (sourceFile isn't shown, so it's left empty). */
    fun toCore() = CoreExpense(
        fileId, date, merchant, category, amount, currency, payment, description, "", source, hasReceipt,
        homeAmount, homeCurrency, fxRate, fxSource,
    )

    /** What it counts as in totals, in the [home] currency; null while it waits for an exchange rate. */
    fun spend(home: String): Double? = spendAmount(toCore(), home)

    /** A foreign expense still waiting for an exchange rate. */
    fun waiting(home: String): Boolean = needsRate(toCore(), home)

    /** Its own amount in its own currency ("¥15,000"); the home currency looks like "$1,234.50". */
    fun amountText(home: String): String = formatMoney(amount, currency, home)

    companion object {
        fun of(e: CoreExpense) = Expense(
            e.date, e.merchant, e.category, e.amount, e.currency, e.paymentMethod, e.description, e.fileId, e.source, e.hasReceipt,
            e.homeAmount, e.homeCurrency, e.fxRate, e.fxSource,
        )
    }
}

data class ExpenseData(
    val expenses: List<Expense> = emptyList(),
    /** Monthly equivalents of [budgetPlans], for totals and charts. */
    val budgets: Map<String, Double> = emptyMap(),
    val categories: List<String> = DEFAULT_CATEGORIES,
    /** What the user set per category (emoji, Gemini hint), keyed by lower-case name; only categories with a style. */
    val categoryStyles: Map<String, CategoryStyle> = emptyMap(),
    val budgetPlans: Map<String, BudgetPlan> = emptyMap(),
    val groups: List<String> = DEFAULT_BUDGET_GROUPS,
    /** Every listed category's resolved budget group, in category order. */
    val categoryGroups: Map<String, String> = coreCategoryGroups(DEFAULT_CATEGORIES, emptyMap(), DEFAULT_BUDGET_GROUPS),
    val income: Double? = null,
    /** Budget review threshold percent; null means Off. */
    val reviewThreshold: Int? = DEFAULT_REVIEW_THRESHOLD,
    val budgetLines: List<BudgetLine> = emptyList(),
)

val DEFAULT_CATEGORIES: List<String> = CORE_DEFAULT_CATEGORIES

/**
 * Expenses, budgets, categories and receipts' line items, stored on the phone (Room). Every change is decided by
 * the rules in :core (decideSave, planDelete, planSplit) and written in one transaction; the screens follow [data].
 */
private const val FX_SERVICE = "frankfurter"
private const val FX_UNSUPPORTED = "unsupported"
private const val FX_RETRY_DAYS = 7L

class ExpenseRepo(private val db: AppDatabase, private val today: () -> LocalDate = { LocalDate.now() }) {
    private val dao = db.dao()

    private val baseData: Flow<ExpenseData> = combine(
        dao.observeExpenses(), dao.observeBudgets(), dao.observeCategories(), dao.observeBudgetGroups(), dao.observeMeta(),
    ) { rows, budgetRows, cats, groupRows, metaRows ->
        val categories = cats.map { it.name }.ifEmpty { DEFAULT_CATEGORIES }
        val groups = groupRows.map { it.name }.ifEmpty { DEFAULT_BUDGET_GROUPS }
        // Budgets of categories not on the list (e.g. from an old backup) don't count, here or in the editor.
        val kept = budgetsAfterCategoryEdit(categories, budgetRows.associate { it.category to it.amount }).keys
        val plans = budgetRows.filter { it.category in kept }
            .associate { it.category to BudgetPlan(it.amount, BudgetPeriod.of(it.period) ?: BudgetPeriod.MONTHLY) }
        val assigned = cats.filter { it.budgetGroup.isNotEmpty() }.associate { it.name.lowercase() to it.budgetGroup }
        val meta = metaRows.associate { it.key to it.value }
        ExpenseData(
            expenses = rows.map { Expense.of(it.toCore()) },
            budgets = plans.mapValues { it.value.monthly },
            categories = categories,
            categoryStyles = cats.filter { it.emoji.isNotEmpty() || it.hint.isNotEmpty() }
                .associate { it.name.lowercase() to CategoryStyle(it.emoji, it.hint) },
            budgetPlans = plans,
            groups = groups,
            categoryGroups = coreCategoryGroups(categories, assigned, groups),
            income = incomeFromMeta(meta[META_INCOME]),
            reviewThreshold = reviewThresholdFromMeta(meta[META_REVIEW_THRESHOLD]),
        )
    }

    val data: Flow<ExpenseData> = combine(baseData, dao.observeBudgetLines()) { d, budgetLineRows ->
        d.copy(budgetLines = budgetLineRows.map { it.toCore() })
    }

    /** The user's settings (tax region, currency), kept in the meta table. */
    val settings: Flow<AppSettings> = dao.observeMeta().map { rows -> settingsFromMeta(rows.associate { it.key to it.value }) }

    suspend fun settings(): AppSettings = settingsFromMeta(dao.allMeta().associate { it.key to it.value })

    /** Saves settings after :core's checks; throws with the reasons they were refused. */
    suspend fun saveSettings(s: AppSettings) {
        val n = reconcileFx(settings(), s.normalized())
        val errors = validateSettings(n)
        if (errors.isNotEmpty()) throw IOException(errors.joinToString("\n"))
        db.withTransaction {
            // Rows converted with a typed rate that was corrected or removed wait for a rate again.
            dao.upsert(staleTypedRateRows(dao.expenses().map { it.toCore() }, n).map(ExpenseRow::of))
            // A manual rate the user removed is gone from the settings, so its key goes too.
            dao.deleteMetaLikeExcept(AppSettings.KEY_FX_MANUAL + "%", n.fxManual.keys.map { AppSettings.KEY_FX_MANUAL + it })
            dao.setMetas(n.toMeta().map { (k, v) -> MetaRow(k, v) })
        }
    }

    // --- this phone's Gemini usage (a table of its own, not in backups) ---

    /** One Gemini answer: counts a request (and a limited one for HTTP 429) and, for a 200, its tokens. */
    suspend fun recordUsage(model: String, httpCode: Int, tokens: TokenUsage?, now: Instant = Instant.now()) {
        dao.addUsage(
            quotaDay(now).toString(), model, 1, if (httpCode == 429) 1 else 0,
            if (httpCode == 200) tokens?.prompt ?: 0 else 0, if (httpCode == 200) tokens?.output ?: 0 else 0,
        )
    }

    /** Gemini said the daily limit of [model] is reached: reading with it waits for the next quota day. */
    suspend fun flagDailyLimit(model: String, limit: Long?, now: Instant = Instant.now()) =
        dao.flagDailyLimit(quotaDay(now).toString(), model, limit ?: 0)

    suspend fun dailyLimitReached(model: String, now: Instant = Instant.now()): Boolean =
        dao.dailyLimitHit(quotaDay(now).toString(), model) == true

    /** The usage rows of this quota month; follows the database. */
    fun usage(now: () -> Instant = { Instant.now() }): Flow<List<UsageRow>> =
        dao.observeUsageSince(quotaDay(now()).withDayOfMonth(1).toString()).map { rows ->
            rows.map { UsageRow(LocalDate.parse(it.day), it.model, it.requests, it.limited, it.promptTokens, it.outputTokens, it.dailyLimitHit, it.dailyLimit) }
        }

    suspend fun pruneUsage(now: Instant = Instant.now()) = dao.deleteUsageBefore(usageCutoff(now).toString())

    /** How many foreign expenses are waiting for an exchange rate; follows the database and the home currency. */
    val waitingForRate: Flow<Int> = combine(dao.observeExpenses(), settings) { rows, s ->
        rows.count { needsRate(it.toCore(), s.currency) }
    }

    /**
     * Gives the waiting foreign expenses their home amounts. A rate comes from, in order: one the user typed for
     * the currency, the cache, then [fetch] (only when the settings allow it; null = don't go online). A currency
     * the service doesn't have is remembered for a week so it isn't asked again at every pass. A network error
     * stops the pass with [FxReport.retry]; what was found so far is kept.
     */
    suspend fun fillRates(fetch: ((LocalDate?, String, String) -> FxAnswer)?): FxReport {
        val s = settings()
        val home = s.currency
        val waiting = dao.expenses().map { it.toCore() }.filter { needsRate(it, home) }
        if (waiting.isEmpty()) return FxReport(0, 0, false)
        val found = HashMap<Pair<LocalDate, String>, FxQuote>()
        var retry = false
        for ((date, cur) in waiting.map { it.date to it.currency }.distinct()) {
            val quote = try { resolveRate(s, date, cur, if (s.fxAuto) fetch else null) } catch (_: IOException) { retry = true; break }
            if (quote != null) found[date to cur] = quote
        }
        val changed = db.withTransaction {
            val rows = dao.expenses().map { it.toCore() }
            fillRates(rows, home) { d, c -> found[d to c] }.also { dao.upsert(it.map(ExpenseRow::of)) }
        }
        val left = waiting.count { w -> changed.none { it.fileId == w.fileId } }
        return FxReport(changed.size, left, retry)
    }

    private suspend fun resolveRate(s: AppSettings, date: LocalDate, cur: String, fetch: ((LocalDate?, String, String) -> FxAnswer)?): FxQuote? {
        s.fxManual[cur]?.let { return FxQuote(it, FX_MANUAL_RATE) }
        val key = date.toString()
        val cached = dao.fxRate(key, cur, s.currency)
        if (cached != null) {
            if (cached.source != FX_UNSUPPORTED) return FxQuote(cached.rate, FX_FETCHED)
            // Asked before and the service didn't have it: don't ask again for a week.
            if (LocalDate.parse(cached.fetchedAt).plusDays(FX_RETRY_DAYS).isAfter(today())) return null
        }
        if (fetch == null) return null
        var answer = fetch(date, cur, s.currency)
        // A very recent day may not be published yet: the latest rate is the closest there is.
        if (answer == FxAnswer.NoRate && !date.isBefore(today().minusDays(3))) answer = fetch(null, cur, s.currency)
        return when (answer) {
            is FxAnswer.Rate -> {
                dao.upsertFxRates(listOf(FxRateRow(key, cur, s.currency, answer.rate, FX_SERVICE, today().toString())))
                FxQuote(answer.rate, FX_FETCHED)
            }
            else -> {
                dao.upsertFxRates(listOf(FxRateRow(key, cur, s.currency, 0.0, FX_UNSUPPORTED, today().toString())))
                null
            }
        }
    }

    /** Changes the category list (:core's editCategories); expenses keep their category. Throws with the reason. */
    suspend fun editCategories(edit: CategoryEdit): List<String> = db.withTransaction {
        val next = editCategories(categories(), edit).getOrElse { throw IOException(it.message) }
        // Each kept category carries its emoji, hint and budget group over; a removed one takes them with it.
        val styles = dao.categoryRows().associateBy { it.name.lowercase() }
        dao.replaceCategories(next.mapIndexed { i, n ->
            val old = styles[n.lowercase()]
            CategoryRow(n, i, old?.emoji.orEmpty(), old?.hint.orEmpty(), old?.budgetGroup.orEmpty())
        })
        // A removed category's budget goes with it.
        val stored = dao.budgets().associate { it.category to it.amount }
        val gone = stored.keys - budgetsAfterCategoryEdit(next, stored).keys
        if (gone.isNotEmpty()) dao.deleteBudgets(gone.toList())
        val before = lines()
        val after = linesAfterCategoryEdit(next, before)
        if (after != before) dao.replaceBudgetLines(after.map(BudgetLineRow::of))
        next
    }

    /**
     * Sets a category's emoji and/or hint (null = leave as it is; :core's styleCategory decides). Throws with the
     * reason when refused. The category list is stored first if it was still only the defaults, so the update has a row.
     */
    suspend fun styleCategory(name: String, emoji: String?, hint: String?): Unit = db.withTransaction {
        if (dao.categoryRows().isEmpty()) dao.replaceCategories(DEFAULT_CATEGORIES.mapIndexed { i, n -> CategoryRow(n, i) })
        val rows = dao.categoryRows()
        val current = listedCategory(rows.map { it.name }, name)?.let { l -> rows.firstOrNull { it.name == l } }?.let { CategoryStyle(it.emoji, it.hint) } ?: CategoryStyle()
        val (listed, style) = coreStyleCategory(rows.map { it.name }, name, emoji, hint, current).getOrElse { throw IOException(it.message) }
        dao.updateCategoryStyle(listed, style.emoji, style.hint)
    }

    /** The hints to give Gemini, by category name as listed. */
    suspend fun categoryHints(): Map<String, String> =
        categoryHints(categories(), dao.categoryRows().associate { it.name.lowercase() to CategoryStyle(it.emoji, it.hint) })

    /**
     * Saves the budgets the user typed ([typed]: category -> text, only changed fields; :core's editBudgets decides).
     * All or nothing, in one transaction. Throws with the reasons when any field is refused.
     */
    suspend fun saveBudgets(typed: Map<String, String>): Map<String, Double> =
        saveBudgetPlans(typed, emptyMap()).mapValues { it.value.amount }

    /**
     * Saves typed budget amounts and/or period picks for plain categories and typed line amounts/periods
     * ([lineTyped], [linePeriods], keyed by line id), keeping existing periods for amount-only changes. A category
     * with lines refuses plain amount/period keys. All or nothing, in one transaction: the budgets table is rewritten
     * from the plain results and the lines' derived totals together. Throws with every reason when anything is refused.
     */
    suspend fun saveBudgetPlans(
        typed: Map<String, String>,
        periods: Map<String, BudgetPeriod>,
        lineTyped: Map<String, String> = emptyMap(),
        linePeriods: Map<String, BudgetPeriod> = emptyMap(),
    ): Map<String, BudgetPlan> = db.withTransaction {
        val cats = categories()
        val current = plans()
        val allLines = lines()
        val currency = settings().currency
        val lined = cats.filter { linesOf(it, allLines).isNotEmpty() }

        val problems = mutableListOf<String>()
        val plainTyped = typed.toMutableMap()
        val plainPeriods = periods.toMutableMap()
        for (key in (typed.keys + periods.keys).distinct()) {
            val cat = listedCategory(cats, key)
            if (cat != null && cat in lined) {
                problems += "$cat is broken down into items: change them instead"
                plainTyped.remove(key)
                plainPeriods.remove(key)
            }
        }

        val plain = editBudgetPlans(cats, current, plainTyped, plainPeriods, currency)
            .onFailure { problems += it.message.orEmpty() }
            .getOrNull()
        val lineRes = editLineAmounts(cats, plain ?: current, allLines, lineTyped, linePeriods, currency)
            .onFailure { problems += it.message.orEmpty() }
            .getOrNull()
        if (problems.isNotEmpty() || plain == null || lineRes == null) {
            throw IOException(problems.joinToString("\n"))
        }

        val next = plansWithLines(cats, plain, lineRes.lines)
        dao.replaceBudgetLines(lineRes.lines.map(BudgetLineRow::of))
        writePlans(next)
        next
    }

    /** Applies one structural budget line [edit] (split, add, rename, remove, move, reorder, unassigned) in one transaction. */
    suspend fun editLines(edit: LineEdit): LinesResult = db.withTransaction {
        val s = settings()
        val r = coreEditLines(categories(), plans(), lines(), edit, s.region, s.currency)
            .getOrElse { throw IOException(it.message) }
        dao.replaceBudgetLines(r.lines.map(BudgetLineRow::of))
        writePlans(r.plans)
        r
    }

    /** Applies the budget review's Set: plain targets and Adjustment lines on lined categories, in one transaction. */
    suspend fun applyBudgetChanges(changes: Map<String, Double>): Map<String, BudgetPlan> = db.withTransaction {
        val r = adjustTo(categories(), plans(), lines(), changes) { UUID.randomUUID().toString() }
        dao.replaceBudgetLines(r.lines.map(BudgetLineRow::of))
        writePlans(r.plans)
        r.plans
    }

    private suspend fun lines(): List<BudgetLine> = dao.budgetLines().map { it.toCore() }

    private suspend fun plans(): Map<String, BudgetPlan> = dao.budgets().associate {
        it.category to BudgetPlan(it.amount, BudgetPeriod.of(it.period) ?: BudgetPeriod.MONTHLY)
    }

    private suspend fun writePlans(next: Map<String, BudgetPlan>) {
        dao.clearBudgets()
        dao.upsertBudgets(next.map { (c, p) -> BudgetRow(c, p.amount, p.period.id) })
    }

    // --- budget plan: groups, category groups and income ---

    private suspend fun groups(): List<String> = dao.budgetGroups().map { it.name }.ifEmpty { DEFAULT_BUDGET_GROUPS }

    /**
     * Applies a group edit to the group table and materialises every listed category's resolved group on its row, so a
     * rename or remove also moves categories that were on their default group. One transaction; throws when refused.
     */
    suspend fun editGroups(edit: GroupEdit): List<String> = db.withTransaction {
        val currentGroups = groups()
        val newGroups = coreEditGroups(currentGroups, edit).getOrElse { throw IOException(it.message) }
        if (dao.categoryRows().isEmpty()) dao.replaceCategories(DEFAULT_CATEGORIES.mapIndexed { i, n -> CategoryRow(n, i) })
        val rows = dao.categoryRows()
        val assigned = rows.filter { it.budgetGroup.isNotEmpty() }.associate { it.name.lowercase() to it.budgetGroup }
        val resolved = coreCategoryGroups(rows.map { it.name }, assigned, currentGroups)
        val next = assignmentsAfterGroupEdit(resolved, edit, newGroups)
        dao.replaceBudgetGroups(newGroups.map { BudgetGroupRow(it, 0) })
        dao.replaceCategories(rows.map { r -> r.copy(budgetGroup = next[r.name].orEmpty()) })
        newGroups
    }

    /** Moves one category into [group] (stored in the group list's spelling). Throws when either isn't listed. */
    suspend fun setCategoryGroup(category: String, group: String): Unit = db.withTransaction {
        if (dao.categoryRows().isEmpty()) dao.replaceCategories(DEFAULT_CATEGORIES.mapIndexed { i, n -> CategoryRow(n, i) })
        val listed = listedCategory(dao.categoryRows().map { it.name }, category)
            ?: throw IOException("There's no category called \"${category.trim()}\"")
        val g = groups().firstOrNull { it.equals(group.trim(), ignoreCase = true) } ?: throw IOException("$group isn't a group")
        dao.updateCategoryGroup(listed, g)
    }

    /** Saves monthly take-home income (null after blank/0); throws when refused. */
    suspend fun saveIncome(text: String): Double? = db.withTransaction {
        val value = parseIncome(text, settings().currency).getOrElse { throw IOException(it.message) }
        if (value == null) dao.deleteMeta(META_INCOME) else dao.setMeta(MetaRow(META_INCOME, value.toString()))
        value
    }

    /** Saves the budget review threshold percent (null = Off); throws when refused. */
    suspend fun saveReviewThreshold(t: Int?) {
        reviewThresholdProblem(t)?.let { throw IOException(it) }
        dao.setMeta(MetaRow(META_REVIEW_THRESHOLD, reviewThresholdToMeta(t)))
    }

    /** Adds the picked household starter categories (above Other, with emoji, hint and group); returns their names. */
    suspend fun addHouseholdCategories(picked: List<String>): List<String> = db.withTransaction {
        val starters = planStarters(categories(), groups(), picked).getOrElse { throw IOException(it.message) }
        var current = categories()
        for (s in starters) {
            val next = editCategories(current, CategoryEdit.Add(s.name)).getOrElse { throw IOException(it.message) }
            val oldRows = dao.categoryRows().associateBy { it.name.lowercase() }
            dao.replaceCategories(next.mapIndexed { i, n ->
                val sMatch = if (n.equals(s.name, ignoreCase = true)) s else null
                if (sMatch != null) CategoryRow(n, i, sMatch.emoji, sMatch.hint, sMatch.group)
                else {
                    val old = oldRows[n.lowercase()]
                    CategoryRow(n, i, old?.emoji.orEmpty(), old?.hint.orEmpty(), old?.budgetGroup.orEmpty())
                }
            })
            current = next
        }
        starters.map { it.name }
    }

    /** True once first-run setup was finished (or skipped). */
    suspend fun isSetUp(): Boolean = dao.meta(META_SET_UP) != null

    /** Keeps the time already there (a restored backup brings its own). */
    suspend fun markSetUp() { if (dao.meta(META_SET_UP) == null) dao.setMeta(MetaRow(META_SET_UP, Instant.now().toString())) }

    /** Everything a backup holds, read in one transaction so it's a consistent picture. */
    suspend fun snapshot(at: Instant): Backup = db.withTransaction {
        val items = dao.allReceiptItems().groupBy { it.fileId }
        val groupRows = dao.budgetGroups().map { it.name }
        val effective = groupRows.ifEmpty { DEFAULT_BUDGET_GROUPS }
        Backup(
            createdAt = at.toString(),
            expenses = dao.expenses().sortedBy { it.fileId }.map { BackupExpense.of(it.toCore()) },
            budgets = dao.budgets().map { BackupBudget(it.category, it.amount, BudgetPeriod.of(it.period)?.id ?: BudgetPeriod.MONTHLY.id) },
            budgetLines = dao.budgetLines().map { BackupBudgetLine.of(it.toCore()) },
            categories = dao.categories(),
            categoryStyles = dao.categoryRows().filter { it.emoji.isNotEmpty() || it.hint.isNotEmpty() }
                .map { BackupCategoryStyle(it.name, it.emoji, it.hint) },
            receipts = dao.allReceiptReads().map { r ->
                BackupReceipt(r.fileId, r.subtotal, r.tax, r.total, items[r.fileId].orEmpty().map { BackupItem.of(it.toCore()) })
            },
            meta = dao.allMeta().filter { isBackedUpMeta(it.key) }.associate { it.key to it.value },
            keptReceipts = dao.kept(),
            budgetGroups = groupRows,
            categoryGroups = dao.categoryRows().mapNotNull { r ->
                if (r.budgetGroup.isEmpty()) null
                else effective.firstOrNull { it.equals(r.budgetGroup.trim(), ignoreCase = true) }
                    ?.let { BackupCategoryGroup(r.name, it) }
            },
        )
    }

    /**
     * Replaces everything on this phone with [b], in one transaction: if any row fails nothing changes. This phone's
     * backup bookkeeping (backup.* meta) stays. Receipt photos aren't touched.
     */
    suspend fun restore(b: Backup) {
        val problems = checkBackup(b)
        if (problems.isNotEmpty()) throw IOException("The backup can't be restored: " + problems.joinToString("; "))
        db.withTransaction {
            dao.clearExpenses()
            dao.clearBudgets()
            dao.clearReceiptReads()
            dao.clearMetaExceptBackup()
            dao.clearKept()
            dao.upsert(b.expenses.map { ExpenseRow.of(it.toExpense()) })
            val lines = b.restorableLines()
            val lined = lines.filter { it.category.isNotEmpty() }.mapTo(HashSet()) { it.category.lowercase() }
            // Plain budgets as they are (unlisted ones too, as before); a category with lines gets its lines' total instead.
            val plain = b.budgets.filter { it.category.lowercase() !in lined }.associate { it.category to it.plan() }
            val derived = plansWithLines(b.categories.ifEmpty { DEFAULT_CATEGORIES }, emptyMap(), lines)
            dao.upsertBudgets((plain + derived).map { (c, p) -> BudgetRow(c, p.amount, p.period.id) })
            dao.replaceBudgetLines(lines.map(BudgetLineRow::of))   // also clears the phone's lines (v1–v4: none)
            dao.replaceBudgetGroups(b.restorableGroups().map { BudgetGroupRow(it, 0) })
            val cg = b.restorableCategoryGroups()
            val styles = b.restorableStyles()
            dao.replaceCategories(b.categories.mapIndexed { i, n -> CategoryRow(n, i, styles[n]?.emoji.orEmpty(), styles[n]?.hint.orEmpty(), cg[n].orEmpty()) })
            dao.insertReceiptReads(b.receipts.map { ReceiptReadRow(it.fileId, it.subtotal, it.tax, it.total) })
            dao.insertReceiptItems(b.receipts.flatMap { r ->
                r.items.mapIndexed { i, it -> ReceiptItemRow(r.fileId, i, it.name, it.readName, it.price, it.tax, it.category) }
            })
            dao.setMetas(b.meta.filterKeys(::isBackedUpMeta).map { (k, v) -> MetaRow(k, v) })
            dao.keep(b.keptReceipts.map { KeptReceiptRow(it) })
        }
    }

    /** Receipt photos kept from the clean-up, by stem. */
    val kept: Flow<Set<String>> = dao.observeKept().map { it.toSet() }

    suspend fun kept(): Set<String> = dao.kept().toSet()

    /** Keeps (or stops keeping) receipt photos from the clean-up, by their file name's stem. */
    suspend fun setKept(stems: Collection<String>, keep: Boolean) {
        if (keep) dao.keep(stems.map { KeptReceiptRow(it) }) else dao.unkeep(stems.toList())
    }

    suspend fun meta(key: String): String? = dao.meta(key)

    suspend fun setMeta(key: String, value: String) = dao.setMeta(MetaRow(key, value))

    private suspend fun rows(): List<CoreExpense> = dao.expenses().map { it.toCore() }
    private suspend fun categories(): List<String> = dao.categories().ifEmpty { DEFAULT_CATEGORIES }

    /** The user's categories, in order (the defaults until some are stored). */
    suspend fun categoryList(): List<String> = categories()

    suspend fun expense(fileId: String): CoreExpense? = dao.expense(fileId)?.toCore()

    /** Adds a receipt just read. Returns false when a row with its fileId is already stored (it is left as it is). */
    suspend fun addRead(e: CoreExpense): Boolean = dao.insertNew(listOf(ExpenseRow.of(e))).first() != -1L

    /** Adds (no fileId) or edits an expense. Returns a short summary for the user; throws with the reasons it was refused. */
    suspend fun save(req: SaveRequest): String = db.withTransaction {
        when (val d = decideSave(req, rows(), today(), categories(), settings().currency)) {
            is SaveDecision.Add -> { dao.upsert(listOf(ExpenseRow.of(d.row))); "Added" }
            is SaveDecision.Edit -> {
                val before = rows().firstOrNull { it.fileId == d.row.fileId }
                dao.upsert(listOf(ExpenseRow.of(d.row)))
                // Items read for another currency (other prompt, other tax rules) are read again when asked for.
                if (before != null && !before.currency.equals(d.row.currency, ignoreCase = true)) {
                    dao.deleteReceiptReads(listOf(d.row.baseFileId))
                    dao.clearReceiptItems(d.row.baseFileId)
                }
                "Saved:\n" + d.changes.joinToString("\n")
            }
            is SaveDecision.Unchanged -> "Nothing changed"
            is SaveDecision.Duplicate -> "Added"
            is SaveDecision.NotFound -> throw IOException("This expense no longer exists")
            is SaveDecision.Invalid -> throw IOException(d.errors.joinToString("\n"))
        }
    }

    /** Deletes an expense and, for a split receipt, its split rows. Throws when it can't be deleted. */
    suspend fun delete(fileId: String): String = db.withTransaction {
        when (val p = planDelete(fileId, rows())) {
            is DeletePlan.Ok -> {
                dao.deleteExpenses(p.ids)
                dao.deleteReceiptReads(p.ids)
                val n = p.ids.size
                if (n > 1) "Deleted, with its ${n - 1} split row" + (if (n > 2) "s" else "") else "Deleted"
            }
            is DeletePlan.SplitPart -> throw IOException(p.message)
            is DeletePlan.NotFound -> throw IOException("This expense no longer exists")
            is DeletePlan.Invalid -> throw IOException(p.message)
        }
    }

    /** True when the receipt's line items are stored (they don't need reading again). */
    suspend fun hasItems(baseFileId: String): Boolean = dao.receiptRead(baseFileId) != null && dao.receiptItems(baseFileId).isNotEmpty()

    /** Stores line items just read from a receipt, with the subtotal, tax and total printed on it. */
    suspend fun storeReadItems(baseFileId: String, items: List<SplitItem>, subtotal: Double?, tax: Double?, total: Double?) =
        dao.saveReceiptItems(baseFileId, items, ReceiptReadRow(baseFileId, subtotal, tax, total))

    /** A receipt's stored line items with its current split, or null when the expense or its items aren't stored. */
    suspend fun receiptItems(baseFileId: String): ReceiptItems? {
        val rows = rows()
        val base = rows.firstOrNull { it.fileId == baseFileId } ?: return null
        val read = dao.receiptRead(baseFileId) ?: return null
        val items = dao.receiptItems(baseFileId).map { it.toCore() }
        if (items.isEmpty()) return null
        val parts = receiptGroup(baseFileId, rows).filter { it.fileId != baseFileId }
        return ReceiptItems(
            fileId = baseFileId,
            currency = base.currency.ifBlank { settings().currency },
            home = settings().currency,
            merchant = base.merchant,
            date = base.date.toString(),
            category = base.category.ifBlank { "Other" },
            total = io.github.buildinprogresstech.expenses.core.r2(base.amount + parts.sumOf { it.amount }),
            receiptSubtotal = read.subtotal,
            receiptTax = read.tax,
            items = items.map { ReceiptItem(it.name, it.readName, it.price, it.tax, it.category) },
            split = parts.map { it.category to it.amount },
        )
    }

    /** Saves a receipt's split (rows and items together) and returns a summary. Throws with the reasons it was refused. */
    suspend fun saveSplit(fileId: String, items: List<SplitItem>): String = db.withTransaction {
        val baseId = fileId.substringBefore(CoreExpense.SPLIT_SEPARATOR)
        val tax = dao.receiptRead(baseId)?.tax
        when (val p = planSplit(baseId, rows(), items, tax, settings().region, categories(), settings().currency)) {
            is SplitPlan.Ok -> {
                dao.upsert(p.upserts.map { ExpenseRow.of(it) })
                if (p.deleteIds.isNotEmpty()) dao.deleteExpenses(p.deleteIds)
                dao.saveReceiptItems(baseId, items)
                val base = p.upserts.first()
                val home = settings().currency
                fun fmt(x: Double) = formatMoney(x, base.currency, home)
                if (p.result.others.isEmpty()) "Split removed: the whole receipt is back in ${base.category}"
                else "Split saved:\n" + (listOf("${base.category} ${fmt(p.result.remainder)}") +
                    p.result.others.map { "${it.category} ${fmt(it.amount)}" }).joinToString("\n")
            }
            is SplitPlan.NotFound -> throw IOException("This expense no longer exists")
            is SplitPlan.Rejected -> throw IOException(p.errors.joinToString("\n"))
        }
    }

    companion object {
        const val META_SET_UP = "setup_done_at"
    }
}

/** Spend per category in one month, with its budget (0 = none). */
data class CategorySpend(val category: String, val spent: Double, val budget: Double) {
    val pct: Double get() = if (budget > 0) spent / budget else 0.0
}

/** In the [home] currency; foreign expenses count at their home amount and are left out while they wait for a rate. */
fun monthSpend(data: ExpenseData, month: YearMonth, home: String): List<CategorySpend> {
    val byCat = data.expenses.filter { it.month == month }.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.spend(home) ?: 0.0 } }
    val cats = (data.budgets.keys + byCat.keys).distinct()
    return cats.map { CategorySpend(it, byCat[it] ?: 0.0, data.budgets[it] ?: 0.0) }
        .filter { it.budget > 0 || it.spent != 0.0 }
        .sortedByDescending { it.spent }
}

fun Double.money(): String {
    val s = String.format(java.util.Locale.CANADA, "%,.2f", kotlin.math.abs(this))
    return (if (this < 0) "-$" else "$") + s
}

fun Double.moneyShort(): String {
    val a = kotlin.math.abs(this)
    val s = if (a >= 1000) String.format(java.util.Locale.CANADA, "%.1fk", a / 1000) else String.format(java.util.Locale.CANADA, "%.0f", a)
    return (if (this < 0) "-$" else "$") + s
}
