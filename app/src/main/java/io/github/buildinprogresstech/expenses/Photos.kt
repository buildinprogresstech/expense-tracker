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
import io.github.buildinprogresstech.expenses.core.ReceiptFileInfo
import io.github.buildinprogresstech.expenses.core.matchPickedReceipts
import io.github.buildinprogresstech.expenses.core.photosToClean
import io.github.buildinprogresstech.expenses.core.receiptFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

/** One receipt photo or PDF on the phone. [deletable]: the app may delete it without asking the user. */
data class ReceiptFile(
    val uri: Uri,
    val name: String,
    val mime: String,
    val savedAt: Instant,
    val size: Long,
    val deletable: Boolean,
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

    /**
     * Brings back a receipt photo the user picked in "Find older receipts" (its original is hidden from the app after a
     * reinstall): saves a copy under the same name, owned by this app. Does nothing when the receipt is already visible.
     */
    suspend fun restore(fileId: String, source: File) {
        if (find(fileId) == null) save(fileId, source, false, Instant.now())
    }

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
 * so it sees older photos only after the user picks them (copied back by [restore]), older PDFs only through a
 * folder the user picked ([hasFolderAccess]), and deleting an older file needs the user to confirm in Android's dialog.
 * The app asks for no photo permission.
 */
class GalleryStore(private val context: Context) : ReceiptStore {
    private val resolver get() = context.contentResolver
    private val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    override suspend fun list(): List<ReceiptFile> = withContext(Dispatchers.IO) {
        val media = query(images, PHOTO_DIR) + query(images, RESTORED_DIR) + query(files, PDF_DIR).filter { it.pdf }
        val seen = media.map { it.name }.toSet()
        (media + folderFiles().filter { it.name !in seen }).sortedByDescending { it.savedAt }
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

    /** Photos brought back by "Find older receipts" go in their own folder: the original, hidden from the app, keeps its name in [PHOTO_DIR]. */
    override suspend fun restore(fileId: String, source: File) {
        if (find(fileId) == null) write(images, RESTORED_DIR, receiptFileName(fileId, false), false, source)
    }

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
            false   // not this app's file: needs MediaStore.createDeleteRequest, which shows Android's dialog
        } catch (e: java.io.FileNotFoundException) {
            true
        }
    }

    /** Files in [dir] (all of them, or the one called [name]) that the app can see. */
    private fun query(collection: Uri, dir: String, name: String? = null): List<ReceiptFile> {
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
                    )
                }
            }
        }
        return out
    }

    /** Whether the user picked the receipts folder, so PDFs from before a reinstall can be seen. */
    fun hasFolderAccess(): Boolean = folderTree() != null

    private fun folderTree(): Uri? = resolver.persistedUriPermissions.firstOrNull { it.isReadPermission && it.isWritePermission }?.uri

    /** Files in the folder the user picked (Documents/Expenses): these can be read and deleted without a dialog. */
    private fun folderFiles(): List<ReceiptFile> {
        val tree = folderTree() ?: return emptyList()
        val out = mutableListOf<ReceiptFile>()
        runCatching {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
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
                        Instant.ofEpochMilli(c.getLong(3)), c.getLong(4), deletable = true,
                    )
                }
            }
        }
        return out
    }

    companion object {
        const val PHOTO_DIR = "Pictures/Expenses/"
        const val PDF_DIR = "Documents/Expenses/"
        const val RESTORED_DIR = "Pictures/Expenses/Restored/"

        /** Where the folder picker opens, so the user only has to tap "Use this folder". */
        val PDF_FOLDER_HINT: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents/Expenses")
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
        val byName = all.associateBy { it.name }
        var deleted = 0
        var failed = 0
        val confirm = plan.needsConfirm.mapNotNull { byName[it] }.toMutableList()
        for (f in plan.delete.mapNotNull { byName[it] }) {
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

/** A photo the user picked: its display [name] and a readable copy of it in [file]. */
class PickedFile(val name: String, val file: File)

/**
 * "Find older receipts" for photos: those of [picked] that are receipt photos of a known expense (:core's
 * matchPickedReceipts) are brought back through [ReceiptStore.restore]. Returns how many receipts were found.
 */
suspend fun restorePicked(store: ReceiptStore, expenses: List<io.github.buildinprogresstech.expenses.core.Expense>, picked: List<PickedFile>): Int {
    val byName = picked.associateBy { it.name }
    var n = 0
    for (m in matchPickedReceipts(picked.map { it.name }, expenses)) {
        val f = byName[m.name] ?: continue
        if (runCatching { store.restore(m.fileId, f.file) }.isSuccess) n++
    }
    return n
}
