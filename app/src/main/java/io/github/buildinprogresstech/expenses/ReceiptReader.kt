package io.github.buildinprogresstech.expenses

import io.github.buildinprogresstech.expenses.core.GeminiFailure
import io.github.buildinprogresstech.expenses.core.GeminiModels
import io.github.buildinprogresstech.expenses.core.ReceiptOutcome
import io.github.buildinprogresstech.expenses.core.finishReceipt
import io.github.buildinprogresstech.expenses.core.parseReadItems
import io.github.buildinprogresstech.expenses.core.parseReceiptFields
import io.github.buildinprogresstech.expenses.core.receiptFieldsRequest
import io.github.buildinprogresstech.expenses.core.receiptItemsRequest
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Base64
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense

/** What became of one scanned receipt. */
sealed interface ReadOutcome {
    /** Stored (or already stored by an earlier, interrupted run). */
    data class Logged(val expense: CoreExpense, val dateNote: String) : ReadOutcome
    /** Gemini found no merchant or no amount: nothing is stored. */
    data object Unreadable : ReadOutcome
    data class Failed(val failure: GeminiFailure) : ReadOutcome
    /** Gemini answered, but not in the expected form (cut off, not JSON). Worth another try. */
    data class BadAnswer(val message: String) : ReadOutcome
}

/**
 * Reads receipts on the phone with the user's Gemini key: the fields of a new scan (stored as an expense, the file
 * kept in [receiptsDir]) and, on request, a receipt's line items. The checks are :core's (finishReceipt,
 * parseReceiptFields, parseReadItems).
 */
class ReceiptReader(
    private val repo: ExpenseRepo,
    private val gemini: GeminiClient,
    private val receiptsDir: File,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    /** The kept receipt file of an expense (photo or PDF), or null when it isn't on the phone. */
    fun storedFile(fileId: String): File? {
        val safe = safeName(fileId.substringBefore(CoreExpense.SPLIT_SEPARATOR))
        return listOf("jpg", "pdf").map { File(receiptsDir, "$safe.$it") }.firstOrNull { it.exists() }
    }

    fun deleteStoredFile(fileId: String) { storedFile(fileId)?.delete() }

    /**
     * Reads one queued receipt and stores it as expense "app-<clientId>". Safe to run again for the same receipt:
     * the row is only added once. Network problems throw IOException.
     */
    @Throws(IOException::class)
    suspend fun read(meta: QueuedReceipt, file: File): ReadOutcome {
        val pdf = meta.mimeType == "application/pdf"
        val currency = repo.settings().currency
        val body = receiptFieldsRequest(base64(file), meta.mimeType, repo.categoryList(), currency)
        val response = when (val a = gemini.generate(GeminiModels.FIELDS, body)) {
            is GeminiClient.Answer.Failed -> return ReadOutcome.Failed(a.failure)
            is GeminiClient.Answer.Ok -> a.body
        }
        val fields = parseReceiptFields(response).getOrElse { return ReadOutcome.BadAnswer(it.message ?: "unreadable answer") }
        val fileId = "app-${meta.clientId}"
        val sourceFile = "Expense app ${meta.clientId}." + if (pdf) "pdf" else "jpg"
        return when (val out = finishReceipt(fileId, fields, capturedDay(meta.takenAt), sourceFile, repo.categoryList(), currency)) {
            ReceiptOutcome.Unreadable -> ReadOutcome.Unreadable
            is ReceiptOutcome.Logged -> {
                receiptsDir.mkdirs()
                val kept = File(receiptsDir, safeName(fileId) + if (pdf) ".pdf" else ".jpg")
                if (!kept.exists()) {
                    val tmp = File(kept.path + ".tmp")
                    file.copyTo(tmp, overwrite = true)
                    tmp.renameTo(kept)
                }
                repo.addRead(out.expense)
                ReadOutcome.Logged(repo.expense(fileId) ?: out.expense, out.dateNote)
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
        val body = receiptItemsRequest(base64(file), fileType(file), repo.settings().region)
        val response = when (val a = gemini.generate(GeminiModels.ITEMS, body)) {
            is GeminiClient.Answer.Failed -> throw IOException(a.failure.message)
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

        fun safeName(fileId: String) = fileId.replace(Regex("[^A-Za-z0-9_-]"), "_")
    }
}
