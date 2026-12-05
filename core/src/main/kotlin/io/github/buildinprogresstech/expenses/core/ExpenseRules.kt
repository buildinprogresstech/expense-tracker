package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Add (fileId == null) or edit (fileId set) one expense, as typed in the app.
 * For an edit, a null paymentMethod/description/currency keeps the stored value.
 */
data class SaveRequest(
    val fileId: String? = null,
    val clientId: String? = null,
    val date: String,
    val merchant: String,
    val category: String,
    val amount: Double?,
    val currency: String? = null,
    val paymentMethod: String? = null,
    val description: String? = null,
    /** The amount in the home currency, typed from a card statement (foreign expenses only). */
    val homeAmount: Double? = null,
)

sealed interface SaveDecision {
    data class Add(val row: Expense) : SaveDecision
    data class Edit(val row: Expense, val changes: List<String>) : SaveDecision
    data class Unchanged(val fileId: String) : SaveDecision
    /** The same clientId was already saved (a retried add). */
    data class Duplicate(val fileId: String) : SaveDecision
    data class NotFound(val fileId: String) : SaveDecision
    data class Invalid(val errors: List<String>) : SaveDecision
}

const val MANUAL_PREFIX = "manual-"
const val MANUAL_SOURCE = "Manual entry (app)"
private val CLIENT_ID = Regex("^[a-z0-9-]{8,64}$")
private val ISO_DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")
private val CURRENCY = Regex("^[A-Z]{3}$")
private val EARLIEST = LocalDate.of(2000, 1, 1)

/** Ported from the n8n Check Save node. amount is signed: negative = refund. */
fun decideSave(
    req: SaveRequest,
    rows: List<Expense>,
    today: LocalDate,
    defaultCategories: List<String> = DEFAULT_CATEGORIES,
    defaultCurrency: String = "CAD",
): SaveDecision {
    val fileId = req.fileId.clean()
    val clientId = req.clientId.clean().lowercase()
    val existing = if (fileId.isNotEmpty()) rows.firstOrNull { it.fileId == fileId } else null
    if (fileId.isNotEmpty() && existing == null) return SaveDecision.NotFound(fileId)

    val errors = mutableListOf<String>()
    if (existing == null) {
        if (!CLIENT_ID.matches(clientId)) errors += "clientId must be 8-64 characters of a-z, 0-9 or -"
        else if (rows.any { it.fileId == MANUAL_PREFIX + clientId }) return SaveDecision.Duplicate(MANUAL_PREFIX + clientId)
    }

    val dateText = req.date.clean()
    val date = if (ISO_DATE.matches(dateText)) try { LocalDate.parse(dateText) } catch (_: DateTimeParseException) { null } else null
    when {
        date == null -> errors += "date must be YYYY-MM-DD"
        date.isAfter(today) -> errors += "date can't be in the future"
        date.isBefore(EARLIEST) -> errors += "date is too far back"
    }

    val merchant = req.merchant.clean().take(80)
    if (merchant.isEmpty()) errors += "merchant is required"

    val categories = knownCategories(defaultCategories, rows)
    val category = categories[req.category.clean().lowercase()]
    if (category == null) errors += "category must be one of: " + categories.values.joinToString(", ")

    val amount = req.amount?.takeIf { it.isFinite() }?.let { r2(it) }
    if (amount == null || amount == 0.0) errors += "amount must be a non-zero number (negative for a refund)"

    val currency = (req.currency.clean().ifEmpty { existing?.currency.clean() }.ifEmpty { defaultCurrency }).uppercase()
    if (!CURRENCY.matches(currency)) errors += "currency must be a 3-letter code"
    if (amount != null && amount != 0.0 && amountTooLarge(amount, currency, defaultCurrency)) errors += "amount is too large"
    if (existing != null && currency != existing.currency.clean().ifEmpty { defaultCurrency }.uppercase() &&
        receiptGroup(existing.baseFileId, rows).size > 1
    ) errors += "The currency of a split receipt can't be changed: remove the split first"

    if (errors.isNotEmpty()) return SaveDecision.Invalid(errors)

    val row = Expense(
        fileId = fileId.ifEmpty { MANUAL_PREFIX + clientId },
        date = date!!,
        merchant = merchant,
        category = category!!,
        amount = amount!!,
        currency = currency,
        paymentMethod = req.paymentMethod?.clean()?.take(80) ?: existing?.paymentMethod ?: "Unknown",
        description = req.description?.clean()?.take(300) ?: existing?.description ?: "",
        sourceFile = existing?.sourceFile ?: MANUAL_SOURCE,
        source = existing?.source ?: "manual",
        hasReceipt = existing?.hasReceipt ?: false,
    ).withFx(existing, req.homeAmount, defaultCurrency)
    if (existing == null) return SaveDecision.Add(row)

    val changes = buildList {
        fun text(label: String, old: String, new: String) {
            if (old != new) add("$label: ${old.ifEmpty { "—" }} → ${new.ifEmpty { "—" }}")
        }
        text("Date", existing.date.toString(), row.date.toString())
        text("Merchant", existing.merchant.clean(), row.merchant)
        text("Category", existing.category.clean(), row.category)
        if (r2(existing.amount) != row.amount) add("Amount: ${formatMoney(r2(existing.amount), existing.currency.ifBlank { defaultCurrency }, defaultCurrency)} → ${formatMoney(row.amount, row.currency, defaultCurrency)}")
        text("Currency", existing.currency.clean(), row.currency)
        if (row.fxSource == "manual" && row.homeAmount != existing.homeAmount) {
            add("Home amount: ${existing.homeAmount?.money() ?: "—"} → ${row.homeAmount?.money() ?: "—"}")
        }
        text("Payment Method", existing.paymentMethod.clean(), row.paymentMethod)
        text("Description", existing.description.clean(), row.description)
    }
    return if (changes.isEmpty()) SaveDecision.Unchanged(fileId) else SaveDecision.Edit(row, changes)
}

/**
 * Carries the exchange-rate fields over from [existing]. A changed amount or currency clears them (they get refilled);
 * a typed [typedHome] amount for a foreign expense is kept as "manual", and later rate fetches leave it alone.
 */
private fun Expense.withFx(existing: Expense?, typedHome: Double?, home: String): Expense {
    val changed = existing != null && (r2(existing.amount) != amount || !existing.currency.equals(currency, ignoreCase = true))
    var row = if (existing == null || changed) this
    else copy(homeAmount = existing.homeAmount, homeCurrency = existing.homeCurrency, fxRate = existing.fxRate, fxSource = existing.fxSource)
    if (currency.equals(home, ignoreCase = true)) return row.copy(homeAmount = null, homeCurrency = null, fxRate = null, fxSource = "")
    if (typedHome != null && typedHome.isFinite() && typedHome != 0.0 && !amountTooLarge(typedHome, home, home)) {
        val h = r2(kotlin.math.abs(typedHome)) * if (amount < 0) -1 else 1
        if (h != row.homeAmount || row.homeCurrency != home) {
            row = row.copy(homeAmount = h, homeCurrency = home, fxRate = h / amount, fxSource = "manual")
        }
    }
    return row
}

sealed interface DeletePlan {
    data class Invalid(val message: String) : DeletePlan
    data class NotFound(val fileId: String) : DeletePlan
    /** A split row's items go back through the split screen instead. */
    data class SplitPart(val message: String) : DeletePlan

    /** Delete [ids]: the expense and, for a split receipt, its split rows ([parts]). [total] is the sum of all. */
    data class Ok(val ids: List<String>, val parts: List<Expense>, val total: Double) : DeletePlan
}

/** Ported from the delete branch of the n8n Check Save node. */
fun planDelete(fileId: String?, rows: List<Expense>): DeletePlan {
    val id = fileId.clean()
    if (id.isEmpty()) return DeletePlan.Invalid("fileId is required to delete")
    if (rows.none { it.fileId == id }) return DeletePlan.NotFound(id)
    if (Expense.SPLIT_SEPARATOR in id) {
        return DeletePlan.SplitPart("This row is part of a split receipt. Move its items back with Items & split instead.")
    }
    val targets = receiptGroup(id, rows)
    return DeletePlan.Ok(
        ids = targets.map { it.fileId },
        parts = targets.filter { it.fileId != id },
        total = r2(targets.sumOf { it.amount }),
    )
}
