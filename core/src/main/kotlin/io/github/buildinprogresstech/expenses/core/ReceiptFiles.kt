package io.github.buildinprogresstech.expenses.core

import java.time.Duration
import java.time.Instant

/*
 * Receipt photos and PDFs kept on the phone (Pictures/Expenses and Documents/Expenses): their names, which expense
 * each belongs to, and which ones the clean-up deletes. They are never part of a backup.
 */

/** Photos older than this many days are deleted by the clean-up, unless kept. 0 = never. */
const val DEFAULT_PHOTO_DAYS = 30
const val MAX_PHOTO_DAYS = 3650

/** When the gallery says a photo will be deleted soon. */
const val CLEANUP_WARNING_DAYS = 7

/** A receipt's file name without "receipt-" and the extension: its fileId with only safe characters left. */
fun receiptStem(fileId: String): String =
    fileId.substringBefore(Expense.SPLIT_SEPARATOR).replace(Regex("[^A-Za-z0-9_-]"), "_")

/** "receipt-app-<id>.jpg" or ".pdf": the name a receipt read by this app is saved under. */
fun receiptFileName(fileId: String, pdf: Boolean): String = "receipt-" + receiptStem(fileId) + if (pdf) ".pdf" else ".jpg"

private val RECEIPT_NAME = Regex("""^receipt-([A-Za-z0-9_-]+)\.(jpg|pdf)$""")

/** The stem of a file this app saved; null for any other file (the user's own, or a renamed copy). */
fun receiptStemOf(name: String): String? = RECEIPT_NAME.matchEntire(name)?.groupValues?.get(1)

/** One file in the receipt folders. [deletable]: this app may delete it without asking the user. */
data class ReceiptFileInfo(val name: String, val savedAt: Instant, val deletable: Boolean)

/** What a clean-up does: [delete] right away; [needsConfirm] only after the user confirms in Android's dialog. */
data class PhotoCleanup(val delete: List<String>, val needsConfirm: List<String>) {
    val isEmpty get() = delete.isEmpty() && needsConfirm.isEmpty()
}

/**
 * Which receipt files the clean-up deletes: files this app saved ([receiptStemOf]) that are at least [days] days
 * old and not kept ([keptStems]). Files the user put in the folder themselves are never deleted. [days] = 0 turns
 * the clean-up off.
 */
fun photosToClean(files: List<ReceiptFileInfo>, now: Instant, days: Int, keptStems: Set<String>): PhotoCleanup {
    if (days <= 0) return PhotoCleanup(emptyList(), emptyList())
    val due = files.filter { f ->
        val stem = receiptStemOf(f.name) ?: return@filter false
        stem !in keptStems && !f.savedAt.plus(Duration.ofDays(days.toLong())).isAfter(now)
    }
    val (now_, later) = due.partition { it.deletable }
    return PhotoCleanup(now_.map { it.name }, later.map { it.name })
}

/**
 * How many days are left before the clean-up deletes a file (0 = at the next clean-up), or null when it never
 * will: clean-up off, the file is kept, or it isn't a file this app saved.
 */
fun daysUntilCleanup(name: String, savedAt: Instant, now: Instant, days: Int, keptStems: Set<String>): Long? {
    if (days <= 0) return null
    val stem = receiptStemOf(name) ?: return null
    if (stem in keptStems) return null
    val left = Duration.between(now, savedAt.plus(Duration.ofDays(days.toLong())))
    if (left.isNegative || left.isZero) return 0
    return (left.toMillis() + Duration.ofDays(1).toMillis() - 1) / Duration.ofDays(1).toMillis()
}

/**
 * The expense each file belongs to (its receipt's own row, not a split part), by name; null = not linked to any
 * expense (deleted, or not saved by this app).
 */
fun linkReceipts(names: List<String>, expenses: List<Expense>): Map<String, Expense?> {
    val byStem = expenses.filter { it.fileId.isNotBlank() && !it.isSplitPart }.associateBy { receiptStem(it.fileId) }
    return names.associateWith { n -> receiptStemOf(n)?.let { byStem[it] } }
}

/** A picked photo that belongs to an expense: the picked file's [name] and the expense's [fileId]. */
data class PickedReceipt(val name: String, val fileId: String)

/**
 * "Find older receipts": which of the photos the user picked are receipt photos of [expenses]. A photo matches when its
 * name is exactly `receipt-<stem>.jpg` ([receiptStemOf]) for the receipt's own row (not a split part). PDFs, other
 * names, renamed copies ("receipt-x (1).jpg"), upper-case names and receipts that no longer exist are skipped; a
 * receipt picked twice is returned once, from its first name.
 */
fun matchPickedReceipts(names: List<String>, expenses: List<Expense>): List<PickedReceipt> {
    val byStem = expenses.filter { it.fileId.isNotBlank() && !it.isSplitPart }.associateBy { receiptStem(it.fileId) }
    val seen = mutableSetOf<String>()
    return names.mapNotNull { n ->
        if (!n.endsWith(".jpg")) return@mapNotNull null
        val stem = receiptStemOf(n) ?: return@mapNotNull null
        val e = byStem[stem] ?: return@mapNotNull null
        if (seen.add(stem)) PickedReceipt(n, e.fileId) else null
    }
}
