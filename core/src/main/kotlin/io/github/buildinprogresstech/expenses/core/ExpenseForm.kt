package io.github.buildinprogresstech.expenses.core

import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/** The values typed into the add/edit form. [homeText] is the statement amount of a foreign expense. */
data class ExpenseForm(
    val amount: String = "",
    val refund: Boolean = false,
    val merchant: String = "",
    val category: String = "",
    val date: String = "",
    val payment: String = "",
    val description: String = "",
    val homeText: String = "",
)

/** What Save does with the typed form: send [request] to [decideSave], or show [message] and stay. */
sealed interface FormCheck {
    data class Ok(val request: SaveRequest) : FormCheck
    data class Invalid(val message: String) : FormCheck
}

/**
 * Turns the add/edit form into a [SaveRequest]. [fileId] is the row being edited (null when adding, which then uses
 * [clientId] so a retried add isn't saved twice). Amounts may be typed with a comma or a "$"; "Refund / return" stores
 * the amount negative. A [foreign] expense may carry the home amount from the card statement; blank keeps the rate.
 * Only the form's own checks are here; [decideSave] still checks the rest (future dates, known categories, size).
 */
fun checkExpenseForm(form: ExpenseForm, fileId: String?, clientId: String?, foreign: Boolean): FormCheck {
    val a = typedAmount(form.amount)
    val error = when {
        a == null || a <= 0 -> "Enter the amount, e.g. 45.20"
        form.merchant.isBlank() -> "Enter the merchant"
        form.category.isBlank() -> "Pick a category"
        runCatching { LocalDate.parse(form.date.trim()) }.isFailure -> "Date must be YYYY-MM-DD"
        else -> null
    }
    if (error != null) return FormCheck.Invalid(error)
    val typedHome = form.homeText.takeIf { foreign && it.isNotBlank() }?.let { typedAmount(it) }
    if (foreign && form.homeText.isNotBlank() && (typedHome == null || typedHome <= 0)) {
        return FormCheck.Invalid("Enter the amount from your statement, e.g. 14.57")
    }
    val adding = fileId == null
    return FormCheck.Ok(
        SaveRequest(
            fileId = fileId,
            clientId = if (adding) clientId else null,
            date = form.date.trim(),
            merchant = form.merchant.trim(),
            category = form.category,
            amount = if (form.refund) -a!! else a!!,
            paymentMethod = form.payment.trim().ifBlank { if (adding) "Unknown" else "" },
            description = form.description.trim(),
            homeAmount = typedHome,
        )
    )
}

private fun typedAmount(text: String): Double? = text.replace(',', '.').replace("$", "").trim().toDoubleOrNull()


/** How long from [now] until the next day starts in [now]'s zone, when the form's Today and Yesterday chips move. */
fun untilTomorrow(now: ZonedDateTime): Duration =
    Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.zone))
