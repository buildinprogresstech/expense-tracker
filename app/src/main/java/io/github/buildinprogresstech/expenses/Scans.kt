package io.github.buildinprogresstech.expenses

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Where each receipt is, from the shutter to the sheet:
 * WAITING (on the phone, no connection yet) → UPLOADING (with progress) → SENT (n8n has it; the Ingest reads it
 * within 5 min) → LOGGED (with what Gemini read) or UNREADABLE. FAILED = n8n rejected the upload itself (400).
 */
enum class ScanState { WAITING, UPLOADING, SENT, LOGGED, UNREADABLE, FAILED }

@Serializable
data class Scan(
    val clientId: String,
    val takenAtMs: Long,
    val state: ScanState,
    val detail: String = "",
    val merchant: String = "",
    val category: String = "",
    val amount: String = "",
    val date: String = "",
    val sentAtMs: Long? = null,
    val kind: String = "photo",   // "photo" or "pdf"
) {
    val fileId get() = "app-$clientId"
}

/** The last 30 receipts sent from this phone with small thumbnails, in files/scans.json and files/thumbs/. */
class ScanLog(context: Context) {
    private val file = File(context.filesDir, "scans.json")
    private val thumbs = File(context.filesDir, "thumbs").apply { mkdirs() }
    private val _scans = MutableStateFlow(load())
    val scans: StateFlow<List<Scan>> = _scans

    private fun load(): List<Scan> =
        runCatching { json.decodeFromString(ListSerializer(Scan.serializer()), file.readText()) }.getOrDefault(emptyList())

    fun thumb(clientId: String) = File(thumbs, "$clientId.jpg")

    @Synchronized
    fun add(scan: Scan, source: File?) {
        if (source != null) runCatching { makeThumb(source, scan.kind == "pdf", thumb(scan.clientId)) }
        save(listOf(scan) + _scans.value)
    }

    @Synchronized
    fun update(clientId: String, change: (Scan) -> Scan) {
        val cur = _scans.value
        if (cur.none { it.clientId == clientId }) return
        save(cur.map { if (it.clientId == clientId) change(it) else it })
    }

    private fun save(list: List<Scan>) {
        val keep = list.sortedByDescending { it.takenAtMs }.take(30)
        list.filterNot { s -> keep.any { it.clientId == s.clientId } }.forEach { thumb(it.clientId).delete() }
        _scans.value = keep
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(ListSerializer(Scan.serializer()), keep))
        tmp.renameTo(file)
    }

    /** Applies the n8n queue status (expense-data?parts=uploads). Returns how many receipts just got logged. */
    @Synchronized
    fun applyStatus(responseText: String): Int {
        val uploads = runCatching { json.parseToJsonElement(responseText).jsonObject["uploads"]!!.jsonArray }.getOrNull() ?: return 0
        var logged = 0
        for (u in uploads) {
            val o = u.jsonObject
            val id = o["clientId"]?.jsonPrimitive?.contentOrNull ?: continue
            if (o["status"]?.jsonPrimitive?.contentOrNull != "done") continue
            val note = o["note"]?.jsonPrimitive?.contentOrNull ?: ""
            update(id) { s ->
                if (!note.startsWith("logged")) {
                    s.copy(state = ScanState.UNREADABLE, detail = "Gemini couldn't read it")
                } else {
                    logged++
                    val p = note.split('|')   // logged|merchant|category|amount|date
                    s.copy(state = ScanState.LOGGED, merchant = p.getOrElse(1) { "" }, category = p.getOrElse(2) { "" },
                        amount = p.getOrElse(3) { "" }, date = p.getOrElse(4) { "" }, detail = "")
                }
            }
        }
        return logged
    }

    private fun makeThumb(src: File, pdf: Boolean, dst: File) {
        val bmp = if (pdf) pdfFirstPage(src, 240) else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(src.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 240) sample *= 2
            BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return
        dst.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        bmp.recycle()
    }
}

/** Renders the pages of a PDF to bitmaps, widthPx wide (white background). */
fun pdfPages(file: File, widthPx: Int, maxPages: Int = 10): List<Bitmap> {
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { r ->
            return (0 until minOf(r.pageCount, maxPages)).map { i ->
                r.openPage(i).use { page ->
                    val h = (widthPx.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    }
}

fun pdfFirstPage(file: File, widthPx: Int): Bitmap? = runCatching { pdfPages(file, widthPx, 1).firstOrNull() }.getOrNull()
