package io.github.buildinprogresstech.expenses

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.FolderGrant
import io.github.buildinprogresstech.expenses.core.RECEIPT_FOLDERS
import io.github.buildinprogresstech.expenses.core.ReceiptFileInfo
import io.github.buildinprogresstech.expenses.core.coveredFolders
import io.github.buildinprogresstech.expenses.core.folderFileSavedAt
import io.github.buildinprogresstech.expenses.core.missingFolders as coreMissingFolders
import io.github.buildinprogresstech.expenses.core.photosToClean
import io.github.buildinprogresstech.expenses.core.receiptFileName
import io.github.buildinprogresstech.expenses.core.receiptGroupKey
import io.github.buildinprogresstech.expenses.core.receiptStemOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * One receipt photo or PDF on the phone. [deletable]: the app may delete it without asking the user. [savedAt] is the
 * clean-up clock (for a file found through a folder grant, no earlier than the grant: ADR 0018); [takenAt] is the file's
 * own date, for showing and sorting. [restoredCopy]: an app-owned copy made by v0.8.0 in Pictures/Expenses/Restored/.
 */
data class ReceiptFile(
    val uri: Uri,
    val name: String,
    val mime: String,
    val savedAt: Instant,
    val size: Long,
    val deletable: Boolean,
    val takenAt: Instant = savedAt,
    val restoredCopy: Boolean = false,
) {
    val pdf get() = mime == "application/pdf"
    fun info() = ReceiptFileInfo(name, savedAt, deletable)
}

/**
 * Where receipt files are kept: the phone's gallery ([GalleryStore]) or a plain folder in tests. A receipt read by
 * this app is saved under :core's receiptFileName, so it can be found again from its expense.
 */
interface ReceiptStore {
    /** Every file in the receipt folders, the app's and any the user put there, newest first. */
    suspend fun list(): List<ReceiptFile>

    /** The file of the receipt [fileId], or null when it isn't on this phone (deleted, or not visible to the app). */
    suspend fun find(fileId: String): ReceiptFile?

    /**
     * Saves a receipt's file; does nothing when it's already there. Throws IOException when it can't be written.
     * [savedAt] is used where the store can set it (a folder); the gallery always records the time it was added.
     */
    suspend fun save(fileId: String, source: File, pdf: Boolean, savedAt: Instant)

    /** Copies [file] to [dest], to show it or send it to Gemini. */
    suspend fun copy(file: ReceiptFile, dest: File)

    /** Deletes [file]: true when it's gone, false when Android needs the user to confirm (a file the app doesn't own). */
    suspend fun delete(file: ReceiptFile): Boolean
}

/** A plain folder: the store used in tests. Every file in it can be deleted. */
class FolderReceiptStore(private val dir: File) : ReceiptStore {
    override suspend fun list(): List<ReceiptFile> = dir.listFiles().orEmpty()
        .filter { it.isFile && !it.name.endsWith(".tmp") }
        .map { f -> ReceiptFile(Uri.fromFile(f), f.name, if (f.extension == "pdf") PDF else "image/jpeg", Instant.ofEpochMilli(f.lastModified()), f.length(), true) }
        .sortedByDescending { it.savedAt }

    override suspend fun find(fileId: String) =
        listOf(false, true).map { File(dir, receiptFileName(fileId, it)) }.firstOrNull { it.exists() }
            ?.let { f -> list().firstOrNull { it.name == f.name } }

    override suspend fun save(fileId: String, source: File, pdf: Boolean, savedAt: Instant) {
        dir.mkdirs()
        val kept = File(dir, receiptFileName(fileId, pdf))
        if (kept.exists()) return
        val tmp = File(kept.path + ".tmp")
        source.copyTo(tmp, overwrite = true)
        if (!tmp.renameTo(kept)) throw IOException("Couldn't save the receipt file")
        kept.setLastModified(savedAt.toEpochMilli())
    }

    override suspend fun copy(file: ReceiptFile, dest: File) { File(file.uri.path!!).copyTo(dest, overwrite = true) }

    override suspend fun delete(file: ReceiptFile): Boolean { File(file.uri.path!!).delete(); return true }
}

const val PDF = "application/pdf"

/**
 * The phone's gallery: photos in Pictures/Expenses, PDFs in Documents/Expenses. Saving needs no permission.
 * The app sees and deletes the files it saved itself; after a reinstall Android no longer counts them as the app's,
 * so it sees older photos and PDFs only through the folders the user granted (ADR 0018: Pictures/Expenses and
 * Documents/Expenses, see [missingFolders]). Files in a granted folder are listed by name, never copied, and can be
 * deleted without Android's dialog; deleting any other older file needs the user to confirm.
 * The app asks for no photo permission.
 */
class GalleryStore(private val context: Context) : ReceiptStore {
    private val resolver get() = context.contentResolver
    private val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    override suspend fun list(): List<ReceiptFile> = withContext(Dispatchers.IO) {
        val own = query(images, PHOTO_DIR) + query(files, PDF_DIR).filter { it.pdf }
        // Copies in Restored/ (made by v0.8.0) are separate files: both them and the original in the folder are listed.
        val seen = own.map { it.name }.toSet()   // the folder grant lists these same folders: each file once
        (own + query(images, RESTORED_DIR, restored = true) + folderFiles().filter { it.name !in seen }).sortedByDescending { it.takenAt }
    }

    override suspend fun find(fileId: String): ReceiptFile? = withContext(Dispatchers.IO) {
        val photo = receiptFileName(fileId, false)
        val pdf = receiptFileName(fileId, true)
        query(images, PHOTO_DIR, photo).firstOrNull()
            ?: query(images, RESTORED_DIR, photo).firstOrNull()
            ?: query(files, PDF_DIR, pdf).firstOrNull()
            ?: folderFiles().firstOrNull { it.name == photo || it.name == pdf }
    }

    override suspend fun save(fileId: String, source: File, pdf: Boolean, savedAt: Instant) =
        write(if (pdf) files else images, if (pdf) PDF_DIR else PHOTO_DIR, receiptFileName(fileId, pdf), pdf, source)

    private suspend fun write(collection: Uri, dir: String, name: String, pdf: Boolean, source: File) = withContext(Dispatchers.IO) {
        if (query(collection, dir, name).isNotEmpty()) return@withContext
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (pdf) PDF else "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Couldn't save the receipt to the gallery")
        try {
            resolver.openOutputStream(uri)!!.use { out -> source.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw if (e is IOException) e else IOException("Couldn't save the receipt to the gallery: ${e.message}", e)
        }
        Unit
    }

    override suspend fun copy(file: ReceiptFile, dest: File) = withContext(Dispatchers.IO) {
        val input = resolver.openInputStream(file.uri) ?: throw IOException("The receipt file can't be opened")
        input.use { i -> dest.outputStream().use { i.copyTo(it) } }
        Unit
    }

    override suspend fun delete(file: ReceiptFile): Boolean = withContext(Dispatchers.IO) {
        try {
            if (DocumentsContract.isDocumentUri(context, file.uri)) DocumentsContract.deleteDocument(resolver, file.uri)
            else resolver.delete(file.uri, null, null)
            true
        } catch (e: SecurityException) {
            // A MediaStore file that isn't the app's: Android's dialog (MediaStore.createDeleteRequest) can delete it. A file
            // in a granted folder has no such dialog (its grant was revoked): that is a failure, never a "needs confirming".
            if (DocumentsContract.isDocumentUri(context, file.uri)) throw IOException("The receipt file can't be deleted: folder access was removed", e)
            false
        } catch (e: java.io.FileNotFoundException) {
            true
        }
    }

    /** Files in [dir] (all of them, or the one called [name]) that the app can see. */
    private fun query(collection: Uri, dir: String, name: String? = null, restored: Boolean = false): List<ReceiptFile> {
        val cols = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
        )
        val where = StringBuilder("${MediaStore.MediaColumns.RELATIVE_PATH} = ?")
        val args = mutableListOf(dir)
        if (name != null) { where.append(" AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?"); args += name }
        val out = mutableListOf<ReceiptFile>()
        runCatching {
            resolver.query(collection, cols, where.toString(), args.toTypedArray(), null)?.use { c ->
                while (c.moveToNext()) {
                    out += ReceiptFile(
                        uri = ContentUris.withAppendedId(collection, c.getLong(0)),
                        name = c.getString(1) ?: continue,
                        mime = c.getString(2) ?: "application/octet-stream",
                        // When it entered the gallery (not the photo's EXIF date, which can be much older for a
                        // picked photo); Android sets it and keeps it across reinstalls.
                        savedAt = Instant.ofEpochSecond(c.getLong(3)),
                        size = c.getLong(4),
                        deletable = c.getString(5) == context.packageName,
                        restoredCopy = restored,
                    )
                }
            }
        }
        return out
    }

    /** Every folder tree the user granted (read and write), with when it was granted. */
    private fun grants(): List<Pair<Uri, FolderGrant>> =
        resolver.persistedUriPermissions.filter { it.isReadPermission && it.isWritePermission }.mapNotNull { p ->
            val id = runCatching { DocumentsContract.getTreeDocumentId(p.uri) }.getOrNull() ?: return@mapNotNull null
            p.uri to FolderGrant(p.uri.authority.orEmpty(), id, Instant.ofEpochMilli(maxOf(p.persistedTime, 0L)))
        }

    /** The receipt folders (as hints) the user hasn't granted yet, so "Find older receipts" knows which pickers to show. */
    fun missingFolders(): List<Uri> {
        val missing = coreMissingFolders(grants().map { it.second }, RECEIPT_FOLDERS)
        return FOLDER_HINTS.filter { h -> DocumentsContract.getDocumentId(h) in missing }
    }

    /**
     * Files in the two receipt folders, through whichever grant covers each (a grant of a parent counts); other grants are
     * ignored. They can be read and deleted without a dialog. A file counts as saved no earlier than its grant (ADR 0018).
     */
    private fun folderFiles(): List<ReceiptFile> {
        val all = grants()
        val out = mutableListOf<ReceiptFile>()
        for (cover in coveredFolders(all.map { it.second }, RECEIPT_FOLDERS)) runCatching {
            val tree = all.first { it.second == cover.grant }.first
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, cover.listId)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            resolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val mime = c.getString(2) ?: continue
                    if (mime != PDF && !mime.startsWith("image/")) continue
                    out += ReceiptFile(
                        DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), c.getString(1) ?: continue, mime,
                        folderFileSavedAt(Instant.ofEpochMilli(c.getLong(3)), cover.grant.grantedAt), c.getLong(4), deletable = true,
                        takenAt = Instant.ofEpochMilli(c.getLong(3)),
                    )
                }
            }
        }
        return out.distinctBy { receiptGroupKey(it.name, it.uri.toString()) }   // a receipt name once; other files each
    }

    companion object {
        const val PHOTO_DIR = "Pictures/Expenses/"
        const val PDF_DIR = "Documents/Expenses/"
        const val RESTORED_DIR = "Pictures/Expenses/Restored/"

        private const val STORAGE = "com.android.externalstorage.documents"

        /** Where the folder pickers open, so the user only has to tap "Use this folder". */
        val PHOTO_FOLDER_HINT: Uri = DocumentsContract.buildDocumentUri(STORAGE, "primary:Pictures/Expenses")
        val PDF_FOLDER_HINT: Uri = DocumentsContract.buildDocumentUri(STORAGE, "primary:Documents/Expenses")
        val FOLDER_HINTS = listOf(PHOTO_FOLDER_HINT, PDF_FOLDER_HINT)
    }
}

/** What one clean-up did. [needsConfirm]: older files Android only deletes after the user confirms. */
data class CleanupResult(val deleted: Int, val needsConfirm: List<ReceiptFile>, val failed: Int = 0)

/**
 * Deletes receipt photos older than the setting (:core's photosToClean): the ones the app may delete right away;
 * the rest are returned for Android's confirmation dialog. Never touches the database: expenses, splits and line
 * items stay.
 */
class PhotoCleaner(
    private val repo: ExpenseRepo,
    private val store: ReceiptStore,
    private val clock: () -> Instant = { Instant.now() },
) {
    suspend fun clean(settings: AppSettings? = null): CleanupResult {
        val s = settings ?: repo.settings()
        val all = store.list()
        val plan = photosToClean(all.map { it.info() }, clock(), s.photoDays, repo.kept())
        // A name can be on the phone twice (an older app-owned copy in Restored/ and the original): :core decides per name,
        // from the newest copy, and then every copy of a due name goes.
        val byName = all.groupBy { it.name }
        var deleted = 0
        var failed = 0
        val confirm = mutableListOf<ReceiptFile>()
        for (f in (plan.delete + plan.needsConfirm).flatMap { byName[it].orEmpty() }) {
            if (!f.deletable) { confirm += f; continue }
            when (runCatching { store.delete(f) }.getOrNull()) {
                true -> deleted++
                false -> confirm += f
                null -> failed++
            }
        }
        repo.setMeta(LAST_CLEANUP, clock().toString())
        return CleanupResult(deleted, confirm, failed)
    }

    companion object {
        /** This phone's own bookkeeping, like the backup.* keys: not in backups. */
        const val LAST_CLEANUP = "backup.photos_cleaned_at"
    }
}

/** The daily clean-up, when it's turned on in Settings. Deletes only what needs no confirmation. */
class PhotoCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as ExpenseApp
        val s = app.expenses.settings()
        if (!s.autoPhotoCleanup) return@withContext Result.success()
        runCatching { app.cleaner.clean(s) }
        app.refreshPhotos()
        Result.success()
    }

    companion object {
        const val NAME = "photo-cleanup"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<PhotoCleanupWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(NAME)
        }
    }
}

/**
 * Deletes [files] and every other file on the phone with the same name (an app-owned copy in Restored/ next to the
 * original); returns the ones Android only deletes after the user confirms and how many failed. A failure leaves that file and goes on.
 */
suspend fun deleteNamed(store: ReceiptStore, files: List<ReceiptFile>): DeleteOutcome {
    val names = files.map { it.name }.filter { receiptStemOf(it) != null }.toSet()   // only this app's receipt names have copies to match
    val targets = (files + store.list().filter { it.name in names }).distinctBy { it.uri }
    val confirm = mutableListOf<ReceiptFile>()
    var failed = 0
    for (t in targets) when (runCatching { store.delete(t) }.getOrNull()) {
        true -> Unit
        false -> confirm += t
        null -> failed++   // an error (for example the folder's access was removed): the file is still there
    }
    return DeleteOutcome(confirm, failed)
}

/** What [deleteNamed] did: [needsConfirm] only Android's dialog can delete; [failed] files couldn't be deleted at all. */
data class DeleteOutcome(val needsConfirm: List<ReceiptFile>, val failed: Int) {
    val ok get() = needsConfirm.isEmpty() && failed == 0
}

/** Deletes every receipt file of [fileId] (photo or PDF, each copy of it); see [deleteNamed]. */
suspend fun deleteReceiptFiles(store: ReceiptStore, fileId: String): DeleteOutcome {
    val names = setOf(receiptFileName(fileId, false), receiptFileName(fileId, true))
    return deleteNamed(store, store.list().filter { it.name in names })
}
