package io.github.buildinprogresstech.expenses.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Everything the app needs to start again on a new phone: expenses, budgets, categories, receipts' line items and
 * the settings. Not in it: the Gemini key (it lives in this phone's Keystore and is entered again) and the receipt
 * photos and PDFs themselves.
 *
 * [version] is the backup format's own number, not the database's: a backup made by an older app can always be
 * restored, one made by a newer app is refused ([decodeBackup]).
 */
@Serializable
data class Backup(
    val format: String = BACKUP_FORMAT,
    val version: Int = BACKUP_VERSION,
    /** When it was made, ISO-8601 UTC. */
    val createdAt: String,
    val expenses: List<BackupExpense> = emptyList(),
    val budgets: List<BackupBudget> = emptyList(),
    /** In the order the app shows them. */
    val categories: List<String> = emptyList(),
    /** Emoji and Gemini hint the user set per category; only categories with one of them are listed. Missing before version 3. */
    val categoryStyles: List<BackupCategoryStyle> = emptyList(),
    val receipts: List<BackupReceipt> = emptyList(),
    /** Settings and facts such as setup_done_at; see [isBackedUpMeta]. */
    val meta: Map<String, String> = emptyMap(),
    /** Receipt photos the user chose to keep from the clean-up, by [receiptStem]. The photos themselves aren't here. */
    val keptReceipts: List<String> = emptyList(),
    /** Budget groups in order; empty means the default groups. Missing before version 4. */
    val budgetGroups: List<String> = emptyList(),
    /** Budget group per category, only for non-empty assignments. Missing before version 4. */
    val categoryGroups: List<BackupCategoryGroup> = emptyList(),
    /** Lines inside categories' budgets; an unassigned line has category "" and the removed name in removedFrom. Missing before version 5. */
    val budgetLines: List<BackupBudgetLine> = emptyList(),
)

@Serializable
data class BackupExpense(
    val fileId: String,
    /** yyyy-MM-dd */
    val date: String,
    val merchant: String,
    val category: String,
    val amount: Double,
    val currency: String,
    val paymentMethod: String = "",
    val description: String = "",
    val sourceFile: String = "",
    val source: String = "",
    val hasReceipt: Boolean = false,
    /** Home-currency amount, currency, rate and where they came from; see [Expense]. Missing in version 1 backups. */
    val homeAmount: Double? = null,
    val homeCurrency: String? = null,
    val fxRate: Double? = null,
    val fxSource: String = "",
) {
    fun toExpense() = Expense(
        fileId, LocalDate.parse(date), merchant, category, amount, currency, paymentMethod, description, sourceFile, source, hasReceipt,
        homeAmount, homeCurrency, fxRate, fxSource,
    )

    companion object {
        fun of(e: Expense) = BackupExpense(
            e.fileId, e.date.toString(), e.merchant, e.category, e.amount, e.currency, e.paymentMethod, e.description,
            e.sourceFile, e.source, e.hasReceipt, e.homeAmount, e.homeCurrency, e.fxRate, e.fxSource,
        )
    }
}

@Serializable
data class BackupCategoryStyle(val name: String, val emoji: String = "", val hint: String = "")

@Serializable
data class BackupCategoryGroup(val name: String, val group: String)

@Serializable
data class BackupBudget(val category: String, val amount: Double, val period: String = "monthly") {
    fun plan(): BudgetPlan = BudgetPlan(amount, BudgetPeriod.of(period) ?: BudgetPeriod.MONTHLY)
}

@Serializable
data class BackupBudgetLine(
    val id: String,
    val category: String,
    val name: String,
    val amount: Double,
    val period: String = "monthly",
    val kind: String = "line",
    val position: Int = 0,
    val removedFrom: String = "",
) {
    fun toLine() = BudgetLine(
        id, category, name, amount, BudgetPeriod.of(period) ?: BudgetPeriod.MONTHLY,
        LineKind.of(kind) ?: LineKind.LINE, position, removedFrom,
    )

    companion object {
        fun of(l: BudgetLine) = BackupBudgetLine(
            l.id, l.category, l.name, l.amount, l.period.id, l.kind.id, l.position, l.removedFrom,
        )
    }
}

/** A receipt whose line items were read: its printed totals and the items as the user left them. */
@Serializable
data class BackupReceipt(
    val fileId: String,
    val subtotal: Double? = null,
    val tax: Double? = null,
    val total: Double? = null,
    val items: List<BackupItem> = emptyList(),
)

@Serializable
data class BackupItem(
    val name: String,
    val readName: String,
    val price: Double,
    /** hst, gst, none, or null = not answered. */
    val tax: String? = null,
    val category: String,
) {
    fun toSplitItem() = SplitItem(name = name, price = price, tax = Tax.of(tax), category = category, readName = readName)

    companion object {
        fun of(i: SplitItem) = BackupItem(i.name, i.readName, i.price, i.tax?.key, i.category)
    }
}

const val BACKUP_FORMAT = "expense-tracker-backup"
/**
 * 2: expenses carry their home amount, rate and its source. Version 1 backups restore as they are (their foreign
 * rows get a rate fetched again); an app that only knows version 1 refuses a version 2 file instead of silently
 * dropping the amounts a user typed from a card statement.
 * 3: categories can carry an emoji and a hint for Gemini ([BackupCategoryStyle]). Older backups restore with the
 * default emojis; an app that only knows version 2 refuses a version 3 file instead of dropping the typed hints.
 * 4: budget groups, each category's group, and a budget's period (monthly or yearly). Older backups restore with the
 * default groups and every budget monthly; an app that only knows version 3 refuses a version 4 file instead of
 * reading a yearly amount as monthly.
 * 5: budget lines inside a category ([BackupBudgetLine]). Older backups restore without lines; an app that only knows
 * version 4 refuses a version 5 file instead of dropping the lines.
 */
const val BACKUP_VERSION = 5

/** How many backups are kept in the user's Drive; older ones are deleted after a new one is uploaded. */
const val BACKUPS_KEPT = 7

/** Most bytes a backup file picked by the user may have (10 MB compressed). */
const val MAX_BACKUP_FILE_BYTES = 10 * 1024 * 1024

/** Most JSON bytes a backup file may unpack to (50 MB), so a small gzip can't fill the phone's memory. */
const val MAX_BACKUP_JSON_BYTES = 50 * 1024 * 1024

const val BACKUP_TOO_LARGE = "This file is too large to be a backup"

/** Reads [input] in 64 KiB chunks and returns its bytes, or null as soon as the total exceeds [max]. */
fun readAtMost(input: InputStream, max: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val chunk = ByteArray(64 * 1024)
    var total = 0
    while (true) {
        val n = input.read(chunk)
        if (n < 0) break
        total += n
        if (total > max) return null
        out.write(chunk, 0, n)
    }
    return out.toByteArray()
}

/** Meta keys about the backups themselves (last run, last error) are this phone's, not part of a backup. */
const val BACKUP_META_PREFIX = "backup."

fun isBackedUpMeta(key: String): Boolean = !key.startsWith(BACKUP_META_PREFIX)

/**
 * Whether this phone's data is worth uploading. A phone that hasn't finished first-run setup is empty (maybe a new
 * phone about to restore): backing it up would put an empty backup on top of the real ones, and after a week of
 * daily runs keep-7 would delete them all.
 */
fun shouldBackUp(setUp: Boolean): Boolean = setUp

/** Whether Google's answer includes [scope]: the consent screen lets people untick a permission. */
fun grantsScope(granted: Collection<String>?, scope: String): Boolean = granted?.contains(scope) == true

private val json = Json {
    ignoreUnknownKeys = true   // a newer app's extra fields in the same version don't break an older one
    encodeDefaults = true
    explicitNulls = false
}

/** The backup file's bytes: gzipped JSON. */
fun encodeBackup(b: Backup): ByteArray {
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { it.write(json.encodeToString(Backup.serializer(), b).toByteArray(Charsets.UTF_8)) }
    return out.toByteArray()
}

/** Reads and checks a backup file, unpacking at most [maxJson] bytes of JSON. Fails with a message the user can read; nothing is restored from a bad file. */
fun decodeBackup(bytes: ByteArray, maxJson: Int = MAX_BACKUP_JSON_BYTES): Result<Backup> = runCatching {
    // gzip files start with 1f 8b; anything else was never a backup.
    require(bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) { "This isn't a backup file from this app" }
    val text = try {
        val unpacked = GZIPInputStream(ByteArrayInputStream(bytes)).use { readAtMost(it, maxJson) }
            ?: throw IllegalArgumentException(BACKUP_TOO_LARGE)
        unpacked.toString(Charsets.UTF_8)
    } catch (e: java.io.IOException) {
        throw IllegalArgumentException("The backup file is damaged and can't be read")
    }
    val b = try {
        json.decodeFromString(Backup.serializer(), text)
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("The backup file is damaged and can't be read")
    }
    require(b.format == BACKUP_FORMAT) { "This isn't a backup file from this app" }
    require(b.version >= 1) { "The backup file is damaged and can't be read" }
    require(b.version <= BACKUP_VERSION) { "This backup was made by a newer version of the app. Update the app, then restore it." }
    val problems = checkBackup(b)
    require(problems.isEmpty()) { "The backup file is damaged: " + problems.joinToString("; ") }
    b
}

/** What's wrong with a backup's contents; empty = fine to restore. */
fun checkBackup(b: Backup): List<String> {
    val errors = mutableListOf<String>()
    fun dup(what: String, keys: List<String>) {
        val d = keys.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        if (d.isNotEmpty()) errors += "$what listed twice: ${d.take(3).joinToString()}"
    }
    if (runCatching { Instant.parse(b.createdAt) }.isFailure) errors += "no valid creation time"
    b.expenses.forEach { e ->
        if (e.fileId.isBlank()) errors += "an expense has no id"
        if (runCatching { LocalDate.parse(e.date) }.isFailure) errors += "${e.fileId} has no valid date"
        if (!e.amount.isFinite()) errors += "${e.fileId} has no valid amount"
        if (e.homeAmount?.isFinite() == false || e.fxRate?.let { !it.isFinite() || it <= 0 } == true) errors += "${e.fileId} has no valid home amount"
    }
    dup("expenses", b.expenses.map { it.fileId })
    dup("budgets", b.budgets.map { it.category })
    dup("categories", b.categories.map { it.lowercase() })
    dup("category styles", b.categoryStyles.map { it.name.lowercase() })
    dup("budget groups", b.budgetGroups.map { it.clean().lowercase() })
    dup("category groups", b.categoryGroups.map { it.name.lowercase() })
    if (b.budgets.any { BudgetPeriod.of(it.period) == null }) errors += "a budget has an unknown period"
    if (b.budgetGroups.any { it.clean().isEmpty() || it.clean().length > MAX_BUDGET_GROUP_LENGTH }) errors += "a budget group has no valid name"
    dup("receipts", b.receipts.map { it.fileId })
    dup("kept receipts", b.keptReceipts)
    if (b.budgets.any { !it.amount.isFinite() }) errors += "a budget has no valid amount"
    dup("budget lines", b.budgetLines.map { it.id })
    if (b.budgetLines.any { it.id.isBlank() }) errors += "a budget line has no id"
    if (b.budgetLines.any { !it.amount.isFinite() }) errors += "a budget line has no valid amount"
    if (b.budgetLines.any { BudgetPeriod.of(it.period) == null }) errors += "a budget line has an unknown period"
    if (b.budgetLines.any { LineKind.of(it.kind) == null }) errors += "a budget line has an unknown kind"
    if (b.budgetLines.any { it.name.isBlank() || it.name.trim().length > MAX_LINE_NAME }) errors += "a budget line has no valid name"
    if (b.budgetLines.filter { it.category.isNotEmpty() && LineKind.of(it.kind) == LineKind.ADJUSTMENT }
            .groupingBy { it.category.lowercase() }.eachCount().any { it.value > 1 }
    ) errors += "a category has two adjustments"
    if (b.receipts.any { r -> r.items.any { !it.price.isFinite() } }) errors += "an item has no valid price"
    return errors.distinct().take(10)
}

/**
 * The styles a restore writes, keyed by the category's spelling in [Backup.categories]. A style for a category that
 * isn't listed is dropped, and an emoji or hint that no longer passes the rules (the emoji list may change between
 * versions) is blanked: a restore never fails over a style.
 */
fun Backup.restorableStyles(): Map<String, CategoryStyle> {
    val spelling = categories.associateBy { it.lowercase() }
    return categoryStyles.mapNotNull { s ->
        val name = spelling[s.name.lowercase()] ?: return@mapNotNull null
        val emoji = s.emoji.takeIf { it in CATEGORY_EMOJIS } ?: ""
        val hint = s.hint.trim().takeIf { categoryStyleProblem("", it) == null } ?: ""
        if (emoji.isEmpty() && hint.isEmpty()) null else name to CategoryStyle(emoji, hint)
    }.toMap()
}

/** The budget groups a restore writes; empty means the app keeps using its default groups. Never capped at 8. */
fun Backup.restorableGroups(): List<String> = budgetGroups
    .map { it.clean() }
    .filter { it.isNotEmpty() && it.length <= MAX_BUDGET_GROUP_LENGTH }
    .distinctBy { it.lowercase() }

/** Category -> group assignments a restore writes, using listed spellings and dropping unlisted or unknown pairs. */
fun Backup.restorableCategoryGroups(): Map<String, String> {
    val spelling = categories.associateBy { it.lowercase() }
    val groups = restorableGroups().ifEmpty { DEFAULT_BUDGET_GROUPS }
    return categoryGroups.mapNotNull { cg ->
        val name = spelling[cg.name.lowercase()] ?: return@mapNotNull null
        val g = groups.firstOrNull { it.equals(cg.group.clean(), ignoreCase = true) } ?: return@mapNotNull null
        name to g
    }.toMap()
}

/** The lines a restore writes: listed spelling (categories empty = the defaults), lines of unlisted categories unassigned
 *  with removedFrom, every Adjustment that is or becomes unassigned dropped, positions renumbered (Adjustment last). */
fun Backup.restorableLines(): List<BudgetLine> {
    val spelling = categories.ifEmpty { DEFAULT_CATEGORIES }.associateBy { it.lowercase() }
    return renumbered(budgetLines.mapNotNull { b ->
        val l = b.toLine()
        val listed = if (l.category.isEmpty()) null else spelling[l.category.lowercase()]
        when {
            listed != null -> l.copy(category = listed, removedFrom = "")
            l.kind == LineKind.ADJUSTMENT -> null
            l.category.isEmpty() -> l
            else -> l.copy(category = "", removedFrom = l.category)
        }
    })
}

/** A few facts to show before restoring. */
data class BackupSummary(val createdAt: Instant, val expenses: Int, val newest: LocalDate?, val oldest: LocalDate?)

fun Backup.summary(): BackupSummary {
    val dates = expenses.map { LocalDate.parse(it.date) }
    return BackupSummary(Instant.parse(createdAt), expenses.size, dates.maxOrNull(), dates.minOrNull())
}

private val NAME_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
private val NAME = Regex("""^expenses-backup-(\d{4}-\d{2}-\d{2}T\d{6}Z)\.json\.gz$""")

/** "expenses-backup-2026-12-04T031500Z.json.gz": sorts by time, and says when it was made. */
fun backupFileName(at: Instant): String = "expenses-backup-${NAME_TIME.format(at)}.json.gz"

/** Suggested name when the user saves a backup to a file. Drive's `backupTime` doesn't match it, which is fine. */
fun backupSaveName(date: LocalDate): String = "sumslip-backup-$date.json.gz"

/** When a backup file was made, from its name; null for any other file. */
fun backupTime(name: String): Instant? =
    NAME.matchEntire(name)?.let { runCatching { Instant.from(NAME_TIME.parse(it.groupValues[1])) }.getOrNull() }

/**
 * Which backups to delete so the [keep] newest stay. Only files named by [backupFileName] count; anything else in
 * the folder is never touched. [justMade], the backup just uploaded, is always kept (and counts as one of [keep]),
 * even if the phone's clock was wrong and its name looks older than the rest.
 */
fun backupsToDelete(names: List<String>, keep: Int = BACKUPS_KEPT, justMade: String? = null): List<String> {
    require(keep >= 1) { "keep at least one backup" }
    val dated = names.mapNotNull { n -> backupTime(n)?.let { n to it } }
        .distinctBy { it.first }
        .sortedByDescending { it.second }
    val (mine, others) = dated.partition { it.first == justMade }
    return (mine + others).drop(keep).map { it.first }
}

/** The newest backup to offer for restore, or null when there's none. */
fun newestBackup(names: List<String>): String? = names.mapNotNull { n -> backupTime(n)?.let { n to it } }.maxByOrNull { it.second }?.first
