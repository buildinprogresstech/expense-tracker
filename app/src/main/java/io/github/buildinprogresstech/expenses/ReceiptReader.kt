package io.github.buildinprogresstech.expenses

import io.github.buildinprogresstech.expenses.core.GeminiFailure
import io.github.buildinprogresstech.expenses.core.quotaResetAt
import java.time.format.DateTimeFormatter
import io.github.buildinprogresstech.expenses.core.ReceiptOutcome
import io.github.buildinprogresstech.expenses.core.finishReceipt
import io.github.buildinprogresstech.expenses.core.parseReadItems
import io.github.buildinprogresstech.expenses.core.parseReceiptFields
import io.github.buildinprogresstech.expenses.core.receiptFieldsRequest
import io.github.buildinprogresstech.expenses.core.receiptItemsRequest
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Base64
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/** What became of one scanned receipt. */
sealed interface ReadOutcome {
    /** Stored (or already stored by an earlier, interrupted run). */
    /** [amountText] is the amount as the user sees it, in the receipt's currency, formatted against the home currency this read used. */
    data class Logged(val expense: CoreExpense, val dateNote: String, val amountText: String) : ReadOutcome
    /** Gemini found no merchant or no amount: nothing is stored. */
    data object Unreadable : ReadOutcome
    /** [model] is the one this call used: the setting can change while a read is running, and a daily limit belongs to it. */
    data class Failed(val failure: GeminiFailure, val model: String) : ReadOutcome
    /** Gemini answered, but not in the expected form (cut off, not JSON). Worth another try. */
    data class BadAnswer(val message: String) : ReadOutcome
}

/** What to tell the user about a failure; a daily limit names the model and when it resets, in the user's own time. */
fun failureText(failure: GeminiFailure, model: String, zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now()): String = when {
    failure is GeminiFailure.Quota && failure.daily ->
        "Daily limit for $model reached; receipts will be read after " +
            quotaResetAt(now).atZone(zone).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm")) + " (midnight Pacific), or choose another model in Settings"
    failure is GeminiFailure.Model -> "The Gemini model $model isn't available: choose another in Settings"
    else -> failure.message
}

/**
 * Reads receipts on the phone with the user's Gemini key: the fields of a new scan (stored as an expense, the file
 * saved in [store], the phone's gallery) and, on request, a receipt's line items. The checks are :core's (finishReceipt,
 * parseReceiptFields, parseReadItems).
 */
class ReceiptReader(
    private val repo: ExpenseRepo,
    private val gemini: GeminiClient,
    private val store: ReceiptStore,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val clock: () -> Instant = { Instant.now() },
) {

    /**
     * Reads one queued receipt and stores it as expense "app-<clientId>". Safe to run again for the same receipt:
     * the row is only added once. Network problems throw IOException.
     */
    @Throws(IOException::class)
    suspend fun read(meta: QueuedReceipt, file: File): ReadOutcome {
        val pdf = meta.mimeType == "application/pdf"
        val settings = repo.settings()
        val currency = settings.currency
        val body = receiptFieldsRequest(base64(file), meta.mimeType, repo.categoryList(), currency, zone().id, repo.categoryHints())
        val response = when (val a = gemini.generate(settings.geminiModel, body)) {
            is GeminiClient.Answer.Failed -> return ReadOutcome.Failed(a.failure, settings.geminiModel)
            is GeminiClient.Answer.Ok -> a.body
        }
        val fields = parseReceiptFields(response).getOrElse { return ReadOutcome.BadAnswer(it.message ?: "unreadable answer") }
        val fileId = "app-${meta.clientId}"
        val sourceFile = "Expense app ${meta.clientId}." + if (pdf) "pdf" else "jpg"
        return when (val out = finishReceipt(fileId, fields, capturedDay(meta.takenAt), sourceFile, repo.categoryList(), currency)) {
            ReceiptOutcome.Unreadable -> ReadOutcome.Unreadable
            is ReceiptOutcome.Logged -> {
                // The file is saved before the row, so a logged receipt always has its photo; the queue keeps
                // its own copy until this returns.
                store.save(fileId, file, pdf, clock())
                repo.addRead(out.expense)
                val logged = repo.expense(fileId) ?: out.expense
                ReadOutcome.Logged(logged, out.dateNote, io.github.buildinprogresstech.expenses.core.formatMoney(logged.amount, logged.currency, currency))
            }
        }
    }

    /**
     * Reads a receipt's line items from [file] (a photo or PDF) and stores them (every item in the receipt's own category), then
     * returns them with the current split. Throws with the reason when they can't be read.
     */
    @Throws(IOException::class)
    suspend fun readItems(baseFileId: String, file: File): ReceiptItems {
        val base = repo.expense(baseFileId) ?: throw IOException("This expense no longer exists")
        val settings = repo.settings()
        val body = receiptItemsRequest(base64(file), fileType(file), settings.region, base.currency.ifBlank { settings.currency }, settings.currency)
        val response = when (val a = gemini.generate(settings.geminiModel, body)) {
            is GeminiClient.Answer.Failed -> throw IOException(failureText(a.failure, settings.geminiModel, zone(), clock()))
            is GeminiClient.Answer.Ok -> a.body
        }
        val read = parseReadItems(response, base.category.ifBlank { "Other" }).getOrElse { throw IOException(it.message) }
        repo.storeReadItems(baseFileId, read.items, read.subtotal, read.tax, read.total)
        return repo.receiptItems(baseFileId) ?: throw IOException("This expense no longer exists")
    }

    /** The photo's day in the user's time zone; the time it was queued if the capture time can't be read. */
    private fun capturedDay(takenAt: String): LocalDate =
        runCatching { OffsetDateTime.parse(takenAt).atZoneSameInstant(zone()).toLocalDate() }.getOrElse { LocalDate.now(zone()) }

    private fun base64(file: File): String = Base64.getEncoder().encodeToString(file.readBytes())

    companion object {
        /** A receipt file's type from its first bytes: PDF, PNG, WebP, else JPEG. */
        fun fileType(file: File): String {
            val head = ByteArray(12)
            val n = file.inputStream().use { it.read(head) }
            fun starts(vararg b: Int) = n >= b.size && b.indices.all { head[it] == b[it].toByte() }
            return when {
                starts(0x25, 0x50, 0x44, 0x46) -> "application/pdf"
                starts(0x89, 0x50, 0x4E, 0x47) -> "image/png"
                starts(0x52, 0x49, 0x46, 0x46) && n >= 12 && String(head, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
                else -> "image/jpeg"
            }
        }
    }
}
