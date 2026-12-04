package io.github.buildinprogresstech.expenses

import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import okio.BufferedSink
import okio.source
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class HttpResult(val code: Int, val body: String)

/** The receipt file as a request body that reports how much has been sent (for the upload progress bar). */
private class ProgressBody(private val file: File, private val mime: String, private val onProgress: (Float) -> Unit) : RequestBody() {
    override fun contentType() = mime.toMediaType()
    override fun contentLength() = file.length()
    override fun writeTo(sink: BufferedSink) {
        val total = contentLength().coerceAtLeast(1)
        var sent = 0L
        var lastPct = -1
        file.source().use { src ->
            val buf = Buffer()
            while (true) {
                val n = src.read(buf, 16_384)
                if (n == -1L) break
                sink.write(buf, n)
                sent += n
                val pct = (sent * 100 / total).toInt()
                if (pct != lastPct) { lastPct = pct; onProgress(pct / 100f) }
            }
        }
    }
}

/**
 * Transitional: the old n8n webhook backend (header auth X-Grocery-Key), replaced by Room + Gemini on the phone:
 * expense-upload (Expense App Upload), expense-data (Expense App Data), expense-save (Expense App Save),
 * expense-receipt (Expense App Receipt).
 */
class Api(private val config: () -> Config) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private fun url(path: String) = config().serverUrl.trim().trimEnd('/') + "/webhook/" + path

    private fun key(): String = config().apiKey.trim().ifEmpty { throw IOException("No API key set (Settings)") }

    private fun get(path: String): String {
        val request = Request.Builder().url(url(path)).header("X-Grocery-Key", key()).get().build()
        client.newCall(request).execute().use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}: ${body.take(120)}")
            return body
        }
    }

    /** Every expense + budgets + categories, as compact arrays (see build_data.js). */
    @Throws(IOException::class)
    fun data(): String = get("expense-data")

    /** Status of receipts already sent (Expense App Uploads queue): pending, or done with what was read. */
    @Throws(IOException::class)
    fun uploadStatus(ids: List<String>): String = get("expense-data?parts=uploads&ids=" + ids.joinToString(","))

    /** Add (no fileId) or edit (fileId) one expense. n8n answers 201/200 with the row, 400 with errors, 404. */
    @Throws(IOException::class)
    fun save(body: JsonObject): HttpResult {
        val request = Request.Builder()
            .url(url("expense-save"))
            .header("X-Grocery-Key", key())
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { r -> return HttpResult(r.code, r.body.string()) }
    }

    /**
     * The line items of a receipt (Expense App Items). The first call has Gemini read them (about 10 s), later calls
     * come from n8n's cache; refresh = read again. 200 with the items, 400/404 with a message, 502 if Gemini failed.
     */
    @Throws(IOException::class)
    fun items(fileId: String, refresh: Boolean = false): HttpResult {
        val request = Request.Builder()
            .url(url("expense-items") + "?id=" + URLEncoder.encode(fileId, "UTF-8") + if (refresh) "&refresh=1" else "")
            .header("X-Grocery-Key", key())
            .get()
            .build()
        client.newCall(request).execute().use { r -> return HttpResult(r.code, r.body.string()) }
    }

    /** Saves a receipt's split: { fileId, items: [{ name, readName, price, taxed, category }] }. 200 / 400 with errors. */
    @Throws(IOException::class)
    fun split(body: JsonObject): HttpResult {
        val request = Request.Builder()
            .url(url("expense-split"))
            .header("X-Grocery-Key", key())
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { r -> return HttpResult(r.code, r.body.string()) }
    }

    /** The receipt file behind an expense (app upload or Drive), with its content type. Null when there is none. */
    @Throws(IOException::class)
    fun receipt(fileId: String): Pair<ByteArray, String>? {
        val request = Request.Builder()
            .url(url("expense-receipt") + "?id=" + URLEncoder.encode(fileId, "UTF-8"))
            .header("X-Grocery-Key", key())
            .get()
            .build()
        client.newCall(request).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            return r.body.bytes() to (r.header("Content-Type") ?: "image/jpeg")
        }
    }

    @Throws(IOException::class)
    fun upload(meta: QueuedReceipt, file: File, onProgress: (Float) -> Unit = {}): HttpResult {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("clientId", meta.clientId)
            .addFormDataPart("takenAt", meta.takenAt)
            .addFormDataPart("receipt", file.name, ProgressBody(file, meta.mimeType, onProgress))
        val request = Request.Builder()
            .url(url("expense-upload"))
            .header("X-Grocery-Key", key())
            .post(form.build())
            .build()
        client.newCall(request).execute().use { r -> return HttpResult(r.code, r.body.string()) }
    }
}
