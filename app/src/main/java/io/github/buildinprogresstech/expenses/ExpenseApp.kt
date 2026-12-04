package io.github.buildinprogresstech.expenses

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.CategoryEdit
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.parseLegacyData
import java.io.File
import java.io.IOException

class ExpenseApp : Application() {
    lateinit var config: ConfigStore; private set
    lateinit var api: Api; private set
    lateinit var queue: ReceiptQueue; private set
    lateinit var expenses: ExpenseRepo; private set
    lateinit var scans: ScanLog; private set
    /** The user's Gemini API key, encrypted with a Keystore key. */
    lateinit var geminiKey: SecretStore; private set
    lateinit var gemini: GeminiClient; private set
    lateinit var reader: ReceiptReader; private set
    lateinit var backups: BackupRunner; private set

    /** Where daily backups go; null until the user connects Google Drive. */
    @Volatile var backupTarget: BackupTarget? = null; private set

    private val _queueState = MutableStateFlow(QueueState())
    val queueState: StateFlow<QueueState> = _queueState

    /** The expense history currently shown; follows the database. */
    private val _data = MutableStateFlow(ExpenseData())
    val data: StateFlow<ExpenseData> = _data

    /** Tax region and currency; follows the database. */
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings

    /** Whether first-run setup is done; null until the database has answered. */
    private val _setUp = MutableStateFlow<Boolean?>(null)
    val setUp: StateFlow<Boolean?> = _setUp

    override fun onCreate() {
        super.onCreate()
        config = ConfigStore(this)
        api = Api { config.load() }
        queue = ReceiptQueue(this)
        expenses = ExpenseRepo(AppDatabase.open(this))
        scans = ScanLog(this)
        geminiKey = KeystoreSecret(this)
        gemini = GeminiClient({ geminiKey.get() })
        reader = ReceiptReader(expenses, gemini, File(filesDir, "receipts"))
        backups = BackupRunner(expenses, { backupTarget })
        scope.launch { expenses.data.collect { _data.value = it } }
        scope.launch { expenses.settings.collect { _settings.value = it } }
        scope.launch { _setUp.value = withContext(Dispatchers.IO) { expenses.isSetUp() } }
        scope.launch {
            _imported.value = withContext(Dispatchers.IO) { expenses.isImported() }
            refreshInBackground()
        }
        // A receipt left "reading" by a killed process is just waiting again.
        scans.scans.value.filter { it.state == ScanState.READING || it.state == ScanState.UPLOADING }
            .forEach { s -> scans.update(s.clientId) { it.copy(state = ScanState.WAITING) } }
        refreshQueueState()
        if (queue.pendingCount() > 0) ReadWorker.enqueue(this)
    }

    /** Starts daily backups to [target] (Google Drive once it's connected). */
    fun connectBackups(target: BackupTarget) {
        backupTarget = target
        BackupWorker.schedule(this)
    }

    fun disconnectBackups() {
        backupTarget = null
        BackupWorker.cancel(this)
    }

    /** Replaces this phone's data with a backup; a restored backup also counts as set up when it was. */
    suspend fun restoreBackup(name: String) = withContext(Dispatchers.IO) {
        val summary = backups.restore(name)
        _setUp.value = expenses.isSetUp() || _setUp.value == true
        summary
    }

    fun refreshQueueState() = _queueState.update { it.copy(pending = queue.pendingCount(), failed = queue.failedCount()) }
    fun setQueueError(message: String?) = _queueState.update { it.copy(lastError = message) }
    fun onRead() = _queueState.update {
        it.copy(pending = queue.pendingCount(), readThisSession = it.readThisSession + 1, lastError = null)
    }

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

    /** Puts a receipt (photo or PDF) in the queue and the scan list, then starts reading it. */
    suspend fun queueReceipt(source: File, mime: String, takenAt: String) = withContext(Dispatchers.IO) {
        val id = java.util.UUID.randomUUID().toString()
        val kind = if (mime == "application/pdf") "pdf" else "photo"
        queue.add(source, QueuedReceipt(id, takenAt, mime))
        scans.add(Scan(id, System.currentTimeMillis(), ScanState.WAITING, kind = kind), source)
        refreshQueueState()
        ReadWorker.enqueue(this@ExpenseApp)
    }

    /** Saves the tax region and currency; throws with the reasons they were refused. */
    suspend fun saveSettings(s: AppSettings) = withContext(Dispatchers.IO) { expenses.saveSettings(s) }

    /** Adds, removes or moves a category; throws with the reason it was refused. */
    suspend fun editCategories(edit: CategoryEdit) = withContext(Dispatchers.IO) { expenses.editCategories(edit) }

    /** Ends first-run setup and starts reading any receipts already waiting. */
    suspend fun finishSetup() {
        withContext(Dispatchers.IO) { expenses.markSetUp() }
        _setUp.value = true
        ReadWorker.enqueue(this)
    }

    /** Adds (no fileId) or edits an expense. Returns a short summary for the user; throws with the reasons. */
    suspend fun save(req: SaveRequest): String = withContext(Dispatchers.IO) { expenses.save(req) }

    /** Deletes an expense (with its split rows and its receipt file). Returns a short summary; throws when it can't be deleted. */
    suspend fun delete(fileId: String): String = withContext(Dispatchers.IO) {
        expenses.delete(fileId).also { reader.deleteStoredFile(fileId) }
    }

    /**
     * A receipt's line items and current split. Stored items are used unless [refresh]; otherwise Gemini reads them
     * from the receipt file and they're stored. Throws with the reason.
     */
    suspend fun receiptItems(fileId: String, refresh: Boolean = false): ReceiptItems = withContext(Dispatchers.IO) {
        val baseId = fileId.substringBefore('~')
        if (!refresh) expenses.receiptItems(baseId)?.let { return@withContext it }
        val (file, _) = receiptFile(baseId) ?: throw IOException("This expense has no receipt file to read items from")
        reader.readItems(baseId, file)
    }

    /** Saves a split and returns a summary. Throws with the reasons it was refused. */
    suspend fun saveSplit(fileId: String, items: List<ReceiptItem>): String = withContext(Dispatchers.IO) {
        expenses.saveSplit(fileId, items.map { it.toCore() })
    }

    /**
     * The receipt file for an expense: kept on the phone for receipts read here; for older ones fetched from n8n
     * (transitional) and cached in cacheDir/receipts. Null when the expense has no file.
     */
    suspend fun receiptFile(rowFileId: String): Pair<File, String>? = withContext(Dispatchers.IO) {
        val fileId = rowFileId.substringBefore('~')   // a split row shows its receipt's file
        reader.storedFile(fileId)?.let { return@withContext it to (if (it.extension == "pdf") "application/pdf" else "image/*") }
        val dir = File(cacheDir, "receipts").apply { mkdirs() }
        val safe = ReceiptReader.safeName(fileId)
        dir.listFiles { f -> f.nameWithoutExtension == safe }?.firstOrNull()?.let {
            return@withContext it to (if (it.extension == "pdf") "application/pdf" else "image/*")
        }
        val cfg = config.load()
        if (cfg.serverUrl.isBlank() || cfg.apiKey.isBlank()) return@withContext null
        val (bytes, type) = api.receipt(fileId) ?: return@withContext null
        val pdf = type.startsWith("application/pdf")
        val f = File(dir, "$safe." + if (pdf) "pdf" else "img")
        f.writeBytes(bytes)
        f to (if (pdf) "application/pdf" else "image/*")
    }
}
