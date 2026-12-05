package io.github.buildinprogresstech.expenses

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** What the exchange-rate service said about one currency pair on one date. */
sealed interface FxAnswer {
    data class Rate(val rate: Double) : FxAnswer
    /** The service doesn't know the currency. */
    data object Unsupported : FxAnswer
    /** The service knows the currency but has no rate for that date. */
    data object NoRate : FxAnswer
}

/**
 * Fetches a day's exchange rate from frankfurter.dev (central banks' reference rates, no key). Only the currency
 * codes and the date are sent. [baseUrl] is replaced by a MockWebServer in tests.
 */
class FxClient(
    private val baseUrl: String = "https://api.frankfurter.dev",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    /** 1 [base] = rate [quote]. [date] null = the latest rate. Network problems and server errors throw IOException. */
    @Throws(IOException::class)
    fun rate(date: LocalDate?, base: String, quote: String): FxAnswer {
        val url = baseUrl.trimEnd('/') + "/v2/rate/$base/$quote" + (date?.let { "?date=$it" } ?: "")
        client.newCall(Request.Builder().url(url).header("Accept", "application/json").get().build()).execute().use { r ->
            val text = r.body.string()
            return when {
                r.isSuccessful -> {
                    val rate = runCatching { (Json.parseToJsonElement(text) as JsonObject)["rate"]?.jsonPrimitive?.doubleOrNull }.getOrNull()
                    if (rate != null && rate > 0 && rate.isFinite()) FxAnswer.Rate(rate) else throw IOException("Unexpected answer from the exchange-rate service")
                }
                r.code == 404 -> FxAnswer.NoRate
                r.code == 422 || r.code == 400 -> FxAnswer.Unsupported
                else -> throw IOException("The exchange-rate service answered ${r.code}")
            }
        }
    }
}

/** What one pass of filling rates did. [retry]: the service couldn't be reached, try again later. */
data class FxReport(val filled: Int, val waiting: Int, val retry: Boolean)

/** Fills missing exchange rates in the background (needs a network connection; backs off when the service is down). */
class FxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as ExpenseApp
        val report = runCatching { app.expenses.fillRates(app.fx::rate) }.getOrElse { return@withContext Result.retry() }
        if (report.retry) Result.retry() else Result.success()
    }

    companion object {
        private const val NAME = "fx-rates"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<FxWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
