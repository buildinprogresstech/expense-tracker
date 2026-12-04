package io.github.buildinprogresstech.expenses

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Transitional: the old n8n webhook backend (header auth X-Grocery-Key). Only used for the one-time import of the
 * history (expense-data, Expense App Data) and to show receipts logged before the app read them itself
 * (expense-receipt, Expense App Receipt). Receipts are read on the phone; nothing is sent to n8n.
 */
class Api(private val config: () -> Config) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun url(path: String) = config().serverUrl.trim().trimEnd('/') + "/webhook/" + path

    private fun key(): String = config().apiKey.trim().ifEmpty { throw IOException("No n8n key set (Settings)") }

    /** Every expense + budgets + categories, as compact arrays (see build_data.js). */
    @Throws(IOException::class)
    fun data(): String {
        val request = Request.Builder().url(url("expense-data")).header("X-Grocery-Key", key()).get().build()
        client.newCall(request).execute().use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}: ${body.take(120)}")
            return body
        }
    }

    /** The receipt file behind an older expense (app upload or Drive), with its content type. Null when there is none. */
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
}
