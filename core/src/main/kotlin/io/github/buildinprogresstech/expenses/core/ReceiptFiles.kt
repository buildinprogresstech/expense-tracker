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
 * The newest [ReceiptFileInfo.savedAt] of each file name. A name can be on the phone twice (an older app-owned copy
 * and the original found through a folder grant): its clean-up clock is that of the newest copy.
 */
fun newestSavedAt(files: List<ReceiptFileInfo>): Map<String, Instant> =
    files.groupBy { it.name }.mapValues { (_, copies) -> copies.maxOf { it.savedAt } }

/**
 * Which receipt names the clean-up deletes: files this app saved ([receiptStemOf]) that are at least [days] days old
 * and not kept ([keptStems]). Decided per name: a name is due only when its newest copy is ([newestSavedAt]), and then
 * every copy goes. Each name is listed once; it is in [PhotoCleanup.needsConfirm] when some copy needs Android's
 * dialog. Files the user put in the folder themselves are never deleted. [days] = 0 turns the clean-up off.
 */
fun photosToClean(files: List<ReceiptFileInfo>, now: Instant, days: Int, keptStems: Set<String>): PhotoCleanup {
    if (days <= 0) return PhotoCleanup(emptyList(), emptyList())
    val newest = newestSavedAt(files)
    val due = files.groupBy { it.name }.filter { (name, _) ->
        val stem = receiptStemOf(name) ?: return@filter false
        stem !in keptStems && !newest.getValue(name).plus(Duration.ofDays(days.toLong())).isAfter(now)
    }
    val (now_, later) = due.entries.partition { (_, copies) -> copies.all { it.deletable } }
    return PhotoCleanup(now_.map { it.key }, later.map { it.key })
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

/*
 * Folder grants (ADR 0018): "Find older receipts" asks the user for access to the two receipt folders. Only these two
 * folders are ever listed or deleted, whatever else the user granted.
 */

/** Android's storage provider: the only one whose trees can be the receipt folders. */
const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

/** The receipt folders as storage document ids: photos first, then PDFs. */
val RECEIPT_FOLDERS = listOf("primary:Pictures/Expenses", "primary:Documents/Expenses")

/** A folder tree the user granted: its provider, its root document id and when the grant was made. */
data class FolderGrant(val authority: String, val documentId: String, val grantedAt: Instant)

/** [wanted] is listed through [grant]; [listId] is the document id to list (the grant's own id when it is the folder itself). */
data class FolderCover(val wanted: String, val grant: FolderGrant, val listId: String)

private fun folderKey(id: String) = id.trim().lowercase().let { if (it.endsWith(":")) it else it.trimEnd('/') }

/** Whether [grant] is the [wanted] folder or a folder above it, on the storage provider. Names compare ignoring case. */
fun folderCovers(grant: FolderGrant, wanted: String): Boolean {
    if (grant.authority != EXTERNAL_STORAGE_AUTHORITY) return false
    val g = folderKey(grant.documentId)
    val w = folderKey(wanted)
    if (g.isEmpty()) return false
    return w == g || w.startsWith(if (g.endsWith(":")) g else "$g/")
}

/**
 * For each [wanted] folder a grant covers, the grant to list it through (the closest one when several cover it).
 * Grants that cover none of them are ignored: their files are never listed and never deleted.
 */
fun coveredFolders(grants: List<FolderGrant>, wanted: List<String>): List<FolderCover> = wanted.mapNotNull { w ->
    val g = grants.filter { folderCovers(it, w) }.maxByOrNull { folderKey(it.documentId).length } ?: return@mapNotNull null
    FolderCover(w, g, if (folderKey(g.documentId) == folderKey(w)) g.documentId else w)
}

/** The [wanted] folders no grant covers yet: the ones still to ask for. */
fun missingFolders(grants: List<FolderGrant>, wanted: List<String>): List<String> {
    val covered = coveredFolders(grants, wanted).map { it.wanted }.toSet()
    return wanted.filter { it !in covered }
}

/** The first of the [missing] receipt folders that [picked] (what the user just chose) covers; null = it covers none of them. */
fun pickedFolderFor(picked: FolderGrant, missing: List<String>): String? = missing.firstOrNull { folderCovers(picked, it) }

/**
 * What makes two receipt files "the same one": this app's receipt names ([receiptStemOf]) are the same receipt whatever
 * folder they are in; any other file is its own, identified by [id] (its URI), even when another file has its name.
 */
fun receiptGroupKey(name: String, id: String): String = if (receiptStemOf(name) != null) "name:$name" else "id:$id"

/** "primary:Pictures/Expenses" -> "Pictures/Expenses", for messages. */
fun folderLabel(wanted: String): String = wanted.substringAfter(':')

/**
 * When a file found through a folder grant counts as saved, for the clean-up: its own date, but never before the
 * grant was made, so a file that was already old when the user granted the folder gets a full period first.
 */
fun folderFileSavedAt(lastModified: Instant, grantedAt: Instant): Instant = maxOf(lastModified, grantedAt)

/** How many receipt files ([receiptStemOf] names) in [after] weren't in [before]: what "Find older receipts" found. */
fun newReceiptCount(before: Collection<String>, after: Collection<String>): Int {
    val seen = before.toSet()
    return after.toSet().count { it !in seen && receiptStemOf(it) != null }
}
