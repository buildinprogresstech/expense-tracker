package io.github.buildinprogresstech.expenses

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.buildinprogresstech.expenses.core.GeminiFailure
import io.github.buildinprogresstech.expenses.core.FailureStep
import io.github.buildinprogresstech.expenses.core.resumeAfterDailyLimit
import io.github.buildinprogresstech.expenses.core.setAsideAfterBadAnswer
import io.github.buildinprogresstech.expenses.core.stepAfterFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.math.max

/** One receipt waiting to be read. Its expense is "app-<clientId>", so reading it twice never logs it twice. */
@Serializable
data class QueuedReceipt(
    val clientId: String,
    val takenAt: String,
    val mimeType: String = "image/jpeg",
    val attempts: Int = 0,
    /** Cut-off or garbled answers only: rate limits and network problems don't count towards setting a receipt aside. */
    val badAnswers: Int = 0,
    val lastError: String? = null,
)

data class QueueState(val pending: Int = 0, val failed: Int = 0, val lastError: String? = null, val readThisSession: Int = 0)

/**
 * Receipts waiting to be read, in files/queue: <epochMs>-<clientId>.<jpg|pdf> plus a .json with the metadata.
 * They survive app restarts and reboots; WorkManager reads them with Gemini when there's a network.
 * A receipt that can't be read (unreadable, refused by Gemini, or bad answers 3 times) moves to queue/failed
 * so it doesn't block the rest.
 */
class ReceiptQueue(context: Context) {
    private val dir = File(context.filesDir, "queue").apply { mkdirs() }
    private val failedDir = File(dir, "failed").apply { mkdirs() }

    private fun metaFiles(d: File) = (d.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()).sortedBy { it.name }

    private fun dataFile(meta: File): File? =
        listOf("jpg", "pdf").map { File(meta.parentFile, meta.name.removeSuffix(".json") + "." + it) }.firstOrNull { it.exists() }

    @Synchronized
    fun next(): Pair<QueuedReceipt, File>? {
        for (m in metaFiles(dir)) {
            val meta = runCatching { json.decodeFromString(QueuedReceipt.serializer(), m.readText()) }.getOrNull()
            val data = dataFile(m)
            if (meta == null || data == null) { m.delete(); data?.delete(); continue }
            return meta to data
        }
        return null
    }

    fun pendingCount() = metaFiles(dir).size
    fun failedCount() = metaFiles(failedDir).size

    /** Adds a camera/gallery photo (shrunk, rotated, EXIF dropped) or a PDF (as is). Runs on a background thread. */
    @Synchronized
    fun add(source: File, meta: QueuedReceipt) {
        val base = "${System.currentTimeMillis()}-${meta.clientId}"
        val isPdf = meta.mimeType == "application/pdf"
        val ext = if (isPdf) "pdf" else "jpg"
        val tmp = File(dir, "$base.$ext.tmp")
        if (isPdf) source.copyTo(tmp, overwrite = true) else shrinkPhoto(source, tmp)
        tmp.renameTo(File(dir, "$base.$ext"))
        File(dir, "$base.json").writeText(json.encodeToString(QueuedReceipt.serializer(), meta.copy(mimeType = if (isPdf) meta.mimeType else "image/jpeg")))
    }

    private fun metaOf(data: File) = File(data.parentFile, data.nameWithoutExtension + ".json")

    @Synchronized
    fun remove(data: File) {
        data.delete()
        metaOf(data).delete()
    }

    @Synchronized
    fun noteError(data: File, meta: QueuedReceipt, error: String, badAnswer: Boolean = false) {
        val next = meta.copy(
            attempts = meta.attempts + 1,
            badAnswers = meta.badAnswers + if (badAnswer) 1 else 0,
            lastError = error,
        )
        metaOf(data).writeText(json.encodeToString(QueuedReceipt.serializer(), next))
    }

    @Synchronized
    fun moveToFailed(data: File, meta: QueuedReceipt, error: String) {
        data.renameTo(File(failedDir, data.name))
        File(failedDir, data.nameWithoutExtension + ".json").writeText(json.encodeToString(QueuedReceipt.serializer(), meta.copy(lastError = error)))
        metaOf(data).delete()
    }

    companion object {
        /** Long side of the kept photo. Long receipts stay readable for Gemini, ~1 MB instead of ~6 MB. */
        const val MAX_SIDE = 3072

        fun shrinkPhoto(src: File, dst: File) {
            val rotation = when (ExifInterface(src.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(src.path, bounds)
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val decoded = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: throw IOException("Could not read the photo")
            val scale = MAX_SIDE.toFloat() / max(decoded.width, decoded.height)
            val m = Matrix().apply {
                if (scale < 1f) postScale(scale, scale)
                if (rotation != 0f) postRotate(rotation)
            }
            val out = if (m.isIdentity) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
            // Re-encoding drops the EXIF block, including the phone's GPS tags.
            dst.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            if (out !== decoded) out.recycle()
            decoded.recycle()
        }
    }
}

/**
 * Starts reading again after a daily Gemini limit, just after the quota day changes (midnight Pacific). It can't be
 * ReadWorker itself: that is expedited (which can't have a delay) and a running worker can't reschedule itself.
 */
class ResumeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        ReadWorker.enqueue(applicationContext)
        return Result.success()
    }

    companion object {
        private const val NAME = "resume-reading"

        fun schedule(context: Context, now: Instant = Instant.now()) {
            val delay = java.time.Duration.between(now, resumeAfterDailyLimit(now))
            val request = OneTimeWorkRequestBuilder<ResumeWorker>().setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS).build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** Reads queued receipts one by one with Gemini, oldest first, picking up receipts added while it runs. */
class ReadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as ExpenseApp
        var retry = false
        // A daily limit already hit today for the chosen model: don't spend more calls on 429s until the quota day changes.
        val model = app.expenses.settings().geminiModel
        if (app.queue.next() != null && app.expenses.dailyLimitReached(model)) {
            val text = failureText(GeminiFailure.Quota("", daily = true), model)
            app.queue.next()?.let { (meta, _) -> app.scans.update(meta.clientId) { it.copy(state = ScanState.WAITING, detail = text) } }
            app.setQueueError(text)
            ResumeWorker.schedule(applicationContext)
            return@withContext Result.success()
        }
        loop@ while (true) {
            val (meta, file) = app.queue.next() ?: break
            app.scans.update(meta.clientId) { it.copy(state = ScanState.READING, detail = "") }
            val out = try {
                app.reader.read(meta, file)
            } catch (e: IOException) {
                app.scans.update(meta.clientId) { it.copy(state = ScanState.WAITING, detail = "Waiting for a connection") }
                app.queue.noteError(file, meta, e.message ?: "network error")
                app.setQueueError("Waiting for a connection")
                retry = true
                break
            }
            when (out) {
                is ReadOutcome.Logged -> {
                    app.queue.remove(file)
                    val e = out.expense
                    app.scans.update(meta.clientId) {
                        it.copy(state = ScanState.LOGGED, merchant = e.merchant, category = e.category, amount = out.amountText,
                            date = e.date.toString(), detail = out.dateNote)
                    }
                    app.onRead()
                }
                ReadOutcome.Unreadable -> {
                    app.queue.moveToFailed(file, meta, "unreadable")
                    app.scans.update(meta.clientId) { it.copy(state = ScanState.UNREADABLE, detail = "") }
                }
                is ReadOutcome.BadAnswer -> {
                    if (setAsideAfterBadAnswer(meta.badAnswers)) {
                        app.queue.moveToFailed(file, meta, out.message)
                        app.scans.update(meta.clientId) { it.copy(state = ScanState.FAILED, detail = out.message) }
                    } else {
                        app.queue.noteError(file, meta, out.message, badAnswer = true)
                        app.scans.update(meta.clientId) { it.copy(state = ScanState.WAITING, detail = "Will try again") }
                        retry = true
                        break@loop
                    }
                }
                is ReadOutcome.Failed -> {
                    val f = out.failure
                    // The model this call used, not the one chosen when the worker started: it may have been switched since.
                    val text = failureText(f, out.model)
                    when (val step = stepAfterFailure(f, Instant.now())) {
                        // Waits for a working key or model: saving Settings starts the worker again.
                        FailureStep.WaitForUser -> {
                            app.scans.update(meta.clientId) { it.copy(state = ScanState.WAITING, detail = text) }
                            app.setQueueError(text)
                            break@loop
                        }
                        // No point retrying today: wait for the quota day to change (or another model).
                        is FailureStep.PauseUntil -> {
                            app.scans.update(meta.clientId) { it.copy(state = ScanState.WAITING, detail = text) }
                            app.setQueueError(text)
                            runCatching { app.expenses.flagDailyLimit(out.model, step.limit) }
                            ResumeWorker.schedule(applicationContext)
                            break@loop
                        }
                        FailureStep.RetryLater -> {
                            app.scans.update(meta.clientId) { it.copy(state = ScanState.WAITING, detail = text) }
                            app.queue.noteError(file, meta, f.message)
                            app.setQueueError(text)
                            retry = true
                            break@loop
                        }
                        FailureStep.SetAside -> {
                            app.queue.moveToFailed(file, meta, f.message)
                            app.scans.update(meta.clientId) { it.copy(state = ScanState.FAILED, detail = f.message) }
                        }
                    }
                }
            }
        }
        if (app.queue.next() == null) app.setQueueError(null)
        app.refreshQueueState()
        if (retry) Result.retry() else Result.success()
    }

    companion object {
        private const val NAME = "read-receipts"
        /** now = true replaces a worker that is only waiting out a retry delay, so a new receipt goes right away. */
        fun enqueue(context: Context, now: Boolean = true) {
            val wm = WorkManager.getInstance(context.applicationContext)
            val infos = wm.getWorkInfosForUniqueWork(NAME)
            infos.addListener({
                val running = runCatching { infos.get() }.getOrDefault(emptyList()).any { it.state == WorkInfo.State.RUNNING }
                val request = OneTimeWorkRequestBuilder<ReadWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
                val policy = if (now && !running) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
                wm.enqueueUniqueWork(NAME, policy, request)
            }, Runnable::run)
        }
    }
}
