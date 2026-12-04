package io.github.buildinprogresstech.expenses

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.parseLegacyData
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

    /** The expense history currently shown; follows the database. */
    private val _data = MutableStateFlow(ExpenseData())
    val data: StateFlow<ExpenseData> = _data

    override fun onCreate() {
        super.onCreate()
        config = ConfigStore(this)
        api = Api { config.load() }
        queue = UploadQueue(this)
        expenses = ExpenseRepo(AppDatabase.open(this))
        scans = ScanLog(this)
        scope.launch { expenses.data.collect { _data.value = it } }
        scope.launch {
            _imported.value = withContext(Dispatchers.IO) { expenses.isImported() }
            refreshInBackground()
        }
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

    /** App-wide scope: work started from a screen keeps running if that screen goes away. */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    private val _refreshError = MutableStateFlow<String?>(null)
    val refreshError: StateFlow<String?> = _refreshError
    private val _imported = MutableStateFlow(true)
    /** False until the old backend's history has been copied into the database. */
    val imported: StateFlow<Boolean> = _imported

    /**
     * Transitional, runs once: copies the history from the old n8n backend into the database, or, when no backend
     * is set up, the copy the app cached in files/expenses.json. n8n and the sheet are left as they are.
     */
    suspend fun importLegacy(): Int = withContext(Dispatchers.IO) {
        if (expenses.isImported()) return@withContext 0
        val cfg = config.load()
        val cache = File(filesDir, "expenses.json")
        val text = when {
            cfg.serverUrl.isNotBlank() && cfg.apiKey.isNotBlank() -> api.data()
            cache.exists() -> cache.readText()
            else -> return@withContext 0
        }
        val n = expenses.importLegacy(parseLegacyData(text).getOrElse { throw IOException("Couldn't read the old data: ${it.message}") })
        _imported.value = true
        n
    }

    /** Starts the one-time import in the background unless it's done or already running. */
    fun refreshInBackground() {
        if (_loading.value || _imported.value) return
        _loading.value = true
        scope.launch {
            runCatching { importLegacy() }
                .onSuccess { _refreshError.value = null }
                .onFailure { _refreshError.value = it.message }
            _imported.value = expenses.isImported()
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

    /** Adds (no fileId) or edits an expense. Returns a short summary for the user; throws with the reasons. */
    suspend fun save(req: SaveRequest): String = withContext(Dispatchers.IO) { expenses.save(req) }

    /** Deletes an expense (with its split rows). Returns a short summary; throws when it can't be deleted. */
    suspend fun delete(fileId: String): String = withContext(Dispatchers.IO) { expenses.delete(fileId) }

    /**
     * Follows up receipts sent in the last 2 hours through the upload queue status. Returns false when nothing is
     * waiting. Transitional: what n8n logs isn't copied into the database; receipts are read on the phone from step 3.
     */
    suspend fun pollScans(): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val waiting = scans.scans.value.filter { it.state == ScanState.SENT && (it.sentAtMs ?: 0) > now - 2 * 3_600_000 }
        if (waiting.isEmpty()) return@withContext false
        runCatching { scans.applyStatus(api.uploadStatus(waiting.map { it.clientId })) }
        true
    }

    /**
     * A receipt's line items and current split. Stored items are used unless [refresh]; otherwise n8n reads them
     * with Gemini (transitional, until step 3) and they're stored. Throws with the reason.
     */
    suspend fun receiptItems(fileId: String, refresh: Boolean = false): ReceiptItems = withContext(Dispatchers.IO) {
        val baseId = fileId.substringBefore('~')
        if (!refresh) expenses.receiptItems(baseId)?.let { return@withContext it }
        val res = api.items(baseId, refresh)
        val o = runCatching { json.parseToJsonElement(res.body).jsonObject }.getOrNull()
        if (res.code != 200 || o?.get("ok")?.jsonPrimitive?.contentOrNull != "true") {
            throw IOException(o?.get("message")?.jsonPrimitive?.contentOrNull ?: "HTTP ${res.code}")
        }
        val read = ReceiptItems.parse(o)
        expenses.storeReadItems(baseId, read.items.map { it.toCore() }, read.receiptSubtotal, read.receiptTax, null)
        expenses.receiptItems(baseId) ?: throw IOException("This expense no longer exists")
    }

    /** Saves a split and returns a summary. Throws with the reasons it was refused. */
    suspend fun saveSplit(fileId: String, items: List<ReceiptItem>): String = withContext(Dispatchers.IO) {
        expenses.saveSplit(fileId, items.map { it.toCore() })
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
