package io.github.buildinprogresstech.expenses.core

import java.time.LocalDate

/** A receipt date after the checks: [note] is empty when the date read was kept. */
data class CheckedDate(val date: LocalDate, val note: String)

private const val WINDOW_DAYS = 60L
private val YMD = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})")

private fun ymd(y: Int, m: Int, d: Int): LocalDate? = runCatching { LocalDate.of(y, m, d) }.getOrNull()

/**
 * Guards against misread receipt dates (e.g. 2017-10-26 for a receipt photographed in Oct 2026).
 * A date is kept if it's in the capture's year or within 60 days before it, and not after the capture day (+1).
 * Otherwise: the same month/day in the capture's year, then with month and day swapped, then the previous year,
 * else the capture date. A same-year date more than 60 days back is swapped (day <-> month) when that lands
 * within the window, e.g. 2026-01-11 on a Nov 2026 capture becomes 2026-11-01.
 *
 * Ported from the n8n Check Receipt Date node. [captured] is the photo's day in the user's time zone.
 */
fun checkReceiptDate(raw: String?, captured: LocalDate): CheckedDate {
    val text = raw.clean()
    if (text.isEmpty()) return CheckedDate(captured, "")
    val earliest = captured.minusDays(WINDOW_DAYS)
    val latest = captured.plusDays(1)
    fun plausible(d: LocalDate?) = d != null && !d.isAfter(latest) && (d.year == captured.year || !d.isBefore(earliest))

    val m = YMD.find(text)
    val (y, mo, d) = m?.destructured?.let { (a, b, c) -> Triple(a.toInt(), b.toInt(), c.toInt()) } ?: Triple(0, 0, 0)
    val read = if (m != null) ymd(y, mo, d) else null

    if (!plausible(read)) {
        val fixed = if (m == null) null else listOf(ymd(captured.year, mo, d), ymd(captured.year, d, mo), ymd(captured.year - 1, mo, d))
            .firstOrNull { plausible(it) }
        return if (fixed != null) CheckedDate(fixed, "date read as $text, corrected")
        else CheckedDate(captured, "date read as $text, used capture date")
    }
    read!!
    if (read.isBefore(earliest) && d <= 12 && mo != d) {
        val swapped = ymd(read.year, d, mo)
        if (swapped != null && !swapped.isBefore(earliest) && !swapped.isAfter(latest)) {
            return CheckedDate(swapped, "date read as $text, corrected (day and month swapped)")
        }
    }
    return CheckedDate(read, "")
}

/** What the receipt reader returned, before the checks. */
data class ReceiptFields(
    val merchant: String?,
    val date: String?,
    val amount: Double?,
    val category: String?,
    val paymentMethod: String? = null,
    val description: String? = null,
    val currency: String? = null,
    val isReturn: Boolean = false,
)

sealed interface ReceiptOutcome {
    /** No merchant or a $0/missing amount: nothing is logged, the user is told. */
    data object Unreadable : ReceiptOutcome
    data class Logged(val expense: Expense, val dateNote: String, val isReturn: Boolean) : ReceiptOutcome
}

/**
 * Applies the checks to one read receipt: date correction, and returns/refunds stored as a negative amount
 * (a negative total also counts as a return) with a "Return: " description. A corrected date is noted at the end
 * of the description, " [⚠️ date read as …]", as the n8n Format Expense Row node did. The row is an app receipt
 * (source "app", with its receipt file).
 */
fun finishReceipt(
    fileId: String,
    fields: ReceiptFields,
    captured: LocalDate,
    sourceFile: String,
    defaultCategories: List<String> = DEFAULT_CATEGORIES,
    defaultCurrency: String = "CAD",
): ReceiptOutcome {
    val merchant = fields.merchant.clean()
    val amount = fields.amount?.takeIf { it.isFinite() }
    if (merchant.isEmpty() || amount == null || amount == 0.0) return ReceiptOutcome.Unreadable

    val isReturn = fields.isReturn || amount < 0
    var description = fields.description.clean()
    if (isReturn && !Regex("^(return|refund)", RegexOption.IGNORE_CASE).containsMatchIn(description)) {
        description = "Return: $description".trim()
    }
    val date = checkReceiptDate(fields.date, captured)
    val category = defaultCategories.firstOrNull { it.equals(fields.category.clean(), ignoreCase = true) } ?: "Other"
    return ReceiptOutcome.Logged(
        Expense(
            fileId = fileId,
            date = date.date,
            merchant = merchant.take(80),
            category = category,
            amount = r2(if (isReturn) -kotlin.math.abs(amount) else amount),
            currency = fields.currency.clean().uppercase().ifEmpty { defaultCurrency },
            paymentMethod = fields.paymentMethod.clean().ifEmpty { "Unknown" },
            description = description.take(300) + if (date.note.isNotEmpty()) " [⚠️ ${date.note}]" else "",
            sourceFile = sourceFile,
            source = "app",
            hasReceipt = true,
        ),
        dateNote = date.note,
        isReturn = isReturn,
    )
}
