package io.github.buildinprogresstech.expenses

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import io.github.buildinprogresstech.expenses.core.MAX_BACKUP_FILE_BYTES
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.CopyOnWriteArrayList

/** Serves made-up backup files (and failure modes) from a content provider for [ExpenseApp.readBackupFile] tests. */
class TestBackupProvider : ContentProvider() {
    companion object {
        val opened = CopyOnWriteArrayList<String>()
        val calls = CopyOnWriteArrayList<String>()
        const val NAME = "sumslip-backup-2026-12-01.json.gz"

        fun reset() {
            opened.clear()
            calls.clear()
        }
    }

    override fun onCreate() = true

    override fun getType(uri: Uri): String? = "application/gzip"

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
        val fixtureSize = checkNotNull(javaClass.getResourceAsStream("/backup-v5-seed.json.gz")) { "missing test fixture" }
            .use { it.readBytes().size.toLong() }
        val row: Pair<String, Any?> = when (uri.lastPathSegment) {
            "seed" -> NAME to fixtureSize
            "huge-size" -> NAME to (MAX_BACKUP_FILE_BYTES + 1L)
            "no-size", "out" -> NAME to null
            "damaged" -> "damaged.json.gz" to 12L
            else -> NAME to null // includes "missing"
        }
        val (name, size) = row
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
            addRow(arrayOf<Any?>(name, size))
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val segment = uri.lastPathSegment.orEmpty()
        opened.add(segment)
        if (segment == "missing") throw FileNotFoundException("gone")
        val bytes = when (segment) {
            "damaged" -> "not a backup".toByteArray()
            else -> checkNotNull(javaClass.getResourceAsStream("/backup-v5-seed.json.gz")) { "missing test fixture" }.use { it.readBytes() }
        }
        val f = File(context!!.cacheDir, "served-backup-$segment").apply { writeBytes(bytes) }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        calls.add(method)
        return null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
