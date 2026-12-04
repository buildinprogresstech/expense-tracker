package io.github.buildinprogresstech.expenses

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException

class ExpenseApp : Application() {
    lateinit var config: ConfigStore; private set
    lateinit var api: Api; private set
    lateinit var queue: UploadQueue; private set
    lateinit var expenses: ExpenseRepo; private set
    lateinit var scans: ScanLog; private set

    private val _queueState = MutableStateFlow(QueueState())
    val queueState: StateFlow<QueueState> = _queueState

    /** Upload progress (0..1) of the receipt being sent right now, by clientId. */
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress

    /** The expense history currently shown; replaced after every refresh, add or edit. */
    private val _data = MutableStateFlow(ExpenseData())
    val data: StateFlow<ExpenseData> = _data

    override fun onCreate() {
        super.onCreate()
        config = ConfigStore(this)
        api = Api { config.load() }
        queue = UploadQueue(this)
        expenses = ExpenseRepo(this, api)
        scans = ScanLog(this)
        _data.value = expenses.data
        // A receipt left "uploading" by a killed process is just waiting again.
        scans.scans.value.filter { it.state == ScanState.UPLOADING }.forEach { s -> scans.update(s.clientId) { it.copy(state = ScanState.WAITING) } }
        refreshQueueState()
        if (queue.pendingCount() > 0) UploadWorker.enqueue(this)
    }

    fun refreshQueueState() = _queueState.update { it.copy(pending = queue.pendingCount(), failed = queue.failedCount()) }
    fun setQueueError(message: String?) = _queueState.update { it.copy(lastError = message) }
    fun onUploaded() = _queueState.update {
        it.copy(pending = queue.pendingCount(), uploadedThisSession = it.uploadedThisSession + 1, lastError = null)
    }
    fun setProgress(clientId: String, value: Float?) = _progress.update { if (value == null) it - clientId else it + (clientId to value) }

    suspend fun refreshData() {
        _data.value = expenses.refresh()
    }

    /** App-wide scope: a refresh started from a screen keeps running if that screen goes away. */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    private val _refreshError = MutableStateFlow<String?>(null)
    val refreshError: StateFlow<String?> = _refreshError

    /** Reloads the history in the background unless a reload is already running or there's no key. */
    fun refreshInBackground() {
        if (_loading.value || config.load().apiKey.isBlank()) return
        _loading.value = true
        scope.launch {
            runCatching { refreshData() }
                .onSuccess { _refreshError.value = null }
                .onFailure { _refreshError.value = it.message }
            _loading.value = false
        }
    }

    /** Puts a receipt (photo or PDF) in the upload queue and the scan list, then starts the upload. */
    suspend fun queueReceipt(source: File, mime: String, takenAt: String) = withContext(Dispatchers.IO) {
        val id = java.util.UUID.randomUUID().toString()
        val kind = if (mime == "application/pdf") "pdf" else "photo"
        queue.add(source, QueuedReceipt(id, takenAt, mime))
        scans.add(Scan(id, System.currentTimeMillis(), ScanState.WAITING, kind = kind), source)
        refreshQueueState()
        UploadWorker.enqueue(this@ExpenseApp)
    }

    /**
     * Adds (no fileId in body) or edits an expense. Returns a short summary for the user; throws with n8n's reasons.
     * The history is reloaded afterwards so every screen shows the change.
     */
    suspend fun save(body: JsonObject): String = withContext(Dispatchers.IO) {
        val res = api.save(body)
        val o = runCatching { json.parseToJsonElement(res.body).jsonObject }.getOrNull()
        if (res.code !in 200..201 || o?.get("ok")?.jsonPrimitive?.contentOrNull != "true") {
            val reason = o?.get("errors")?.jsonArray?.joinToString("\n") { it.jsonPrimitive.content }?.ifBlank { null }
                ?: o?.get("message")?.jsonPrimitive?.contentOrNull ?: "HTTP ${res.code}"
            throw IOException(reason)
        }
        val action = o["action"]?.jsonPrimitive?.contentOrNull
        runCatching { refreshData() }
        when (action) {
            "add" -> "Added"
            "edit" -> "Saved:\n" + (o["changes"]?.jsonArray?.joinToString("\n") { it.jsonPrimitive.content } ?: "")
            "delete" -> (o["deleted"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1).let { n ->
                if (n > 1) "Deleted, with its ${n - 1} split row" + (if (n > 2) "s" else "") else "Deleted"
            }
            else -> "Nothing changed"
        }
    }

    /**
     * Follows up receipts sent in the last 2 hours through the upload queue status. A newly logged receipt
     * reloads the history so the dashboard includes it. Returns false when nothing is waiting.
     */
    suspend fun pollScans(): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val waiting = scans.scans.value.filter { it.state == ScanState.SENT && (it.sentAtMs ?: 0) > now - 2 * 3_600_000 }
        if (waiting.isEmpty()) return@withContext false
        val logged = runCatching { scans.applyStatus(api.uploadStatus(waiting.map { it.clientId })) }.getOrDefault(0)
        if (logged > 0) runCatching { refreshData() }
        true
    }

    /** A receipt's line items and current split (n8n reads them with Gemini the first time). Throws with n8n's reason. */
    suspend fun receiptItems(fileId: String, refresh: Boolean = false): ReceiptItems = withContext(Dispatchers.IO) {
        val res = api.items(fileId, refresh)
        val o = runCatching { json.parseToJsonElement(res.body).jsonObject }.getOrNull()
        if (res.code != 200 || o?.get("ok")?.jsonPrimitive?.contentOrNull != "true") {
            throw IOException(o?.get("message")?.jsonPrimitive?.contentOrNull ?: "HTTP ${res.code}")
        }
        ReceiptItems.parse(o)
    }

    /** Saves a split, reloads the history, and returns a one-line summary. Throws with n8n's reasons. */
    suspend fun saveSplit(body: JsonObject): String = withContext(Dispatchers.IO) {
        val res = api.split(body)
        val o = runCatching { json.parseToJsonElement(res.body).jsonObject }.getOrNull()
        if (res.code != 200 || o?.get("ok")?.jsonPrimitive?.contentOrNull != "true") {
            val reason = o?.get("errors")?.jsonArray?.joinToString("\n") { it.jsonPrimitive.content }?.ifBlank { null }
                ?: o?.get("message")?.jsonPrimitive?.contentOrNull ?: "HTTP ${res.code}"
            throw IOException(reason)
        }
        runCatching { refreshData() }
        val base = o["category"]?.jsonPrimitive?.contentOrNull ?: ""
        val rest = o["remainder"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0
        val parts = o["split"]?.jsonArray?.map { it.jsonObject } ?: emptyList()
        if (parts.isEmpty()) "Split removed: the whole receipt is back in $base"
        else "Split saved:\n" + (listOf("$base ${rest.money()}") + parts.map {
            (it["category"]?.jsonPrimitive?.contentOrNull ?: "") + " " + (it["amount"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0).money()
        }).joinToString("\n")
    }

    /** The receipt file for an expense, cached in cacheDir/receipts. Null when the expense has no file. */
    suspend fun receiptFile(rowFileId: String): Pair<File, String>? = withContext(Dispatchers.IO) {
        val fileId = rowFileId.substringBefore('~')   // a split row shows its receipt's file
        val dir = File(cacheDir, "receipts").apply { mkdirs() }
        val safe = fileId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        dir.listFiles { f -> f.nameWithoutExtension == safe }?.firstOrNull()?.let {
            return@withContext it to (if (it.extension == "pdf") "application/pdf" else "image/*")
        }
        val (bytes, type) = api.receipt(fileId) ?: return@withContext null
        val pdf = type.startsWith("application/pdf")
        val f = File(dir, "$safe." + if (pdf) "pdf" else "img")
        f.writeBytes(bytes)
        f to (if (pdf) "application/pdf" else "image/*")
    }
}
