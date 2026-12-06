package io.github.buildinprogresstech.expenses

import android.app.Application
import androidx.work.Configuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.CategoryEdit
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.parseLegacyData
import io.github.buildinprogresstech.expenses.core.receiptStem
import java.io.File
import java.io.IOException

class ExpenseApp : Application(), Configuration.Provider {
    /** WorkManager starts on first use with its defaults (also in tests, where the automatic start isn't there). */
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    lateinit var config: ConfigStore; private set
    lateinit var api: Api; private set
    lateinit var queue: ReceiptQueue; private set
    lateinit var expenses: ExpenseRepo; private set
    lateinit var scans: ScanLog; private set
    /** The user's Gemini API key, encrypted with a Keystore key. */
    lateinit var geminiKey: SecretStore; private set
    lateinit var gemini: GeminiClient; private set
    /** Exchange rates for foreign expenses. */
    val fx = FxClient()
    lateinit var reader: ReceiptReader; private set
    lateinit var backups: BackupRunner; private set
    /** Receipt photos and PDFs, in the phone's gallery. */
    lateinit var store: GalleryStore; private set
    lateinit var cleaner: PhotoCleaner; private set

    /** The receipt files in the gallery; null until first listed. */
    private val _photos = MutableStateFlow<List<ReceiptFile>?>(null)
    val photos: StateFlow<List<ReceiptFile>?> = _photos

    /** Receipt photos kept from the clean-up, by stem; follows the database. */
    private val _kept = MutableStateFlow<Set<String>>(emptySet())
    val kept: StateFlow<Set<String>> = _kept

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
        store = GalleryStore(this)
        cleaner = PhotoCleaner(expenses, store)
        reader = ReceiptReader(expenses, gemini, store)
        backups = BackupRunner(expenses, { backupTarget })
        if (driveConnected) connectBackups(DriveBackupTarget(driveTokens))
        scope.launch { expenses.data.collect { _data.value = it } }
        scope.launch {
            var auto: Boolean? = null
            expenses.settings.collect {
                _settings.value = it
                if (it.autoPhotoCleanup != auto) {
                    auto = it.autoPhotoCleanup
                    if (it.autoPhotoCleanup) PhotoCleanupWorker.schedule(this@ExpenseApp) else PhotoCleanupWorker.cancel(this@ExpenseApp)
                }
            }
        }
        scope.launch { expenses.kept.collect { _kept.value = it } }
        // Foreign expenses waiting for a rate (a new receipt, an edit, a restore, a new home currency, app start):
        // fill what is known on the phone right away, and ask the service in the background.
        scope.launch {
            expenses.waitingForRate.distinctUntilChanged().collect { n ->
                if (n > 0) {
                    withContext(Dispatchers.IO) { runCatching { expenses.fillRates(null) } }
                    FxWorker.enqueue(this@ExpenseApp)
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            moveOldReceiptsToGallery()
            refreshPhotos()
        }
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

    /** Google sign-in for Drive. */
    val driveTokens: GoogleDriveTokens by lazy { GoogleDriveTokens(this) }
    private val drivePrefs by lazy { getSharedPreferences("drive", MODE_PRIVATE) }

    /** Whether the user connected Google Drive (remembered across restarts). */
    val driveConnected: Boolean get() = drivePrefs.getBoolean("connected", false)

    /** Called once the user has agreed on Google's screen: backups go to Drive from now on, daily. */
    fun connectDrive() {
        drivePrefs.edit().putBoolean("connected", true).apply()
        connectBackups(DriveBackupTarget(driveTokens))
    }

    fun disconnectDrive() {
        drivePrefs.edit().putBoolean("connected", false).apply()
        disconnectBackups()
    }

    /** Replaces this phone's data with a backup; a restored backup also counts as set up when it was. */
    suspend fun restoreBackup(name: String) = withContext(Dispatchers.IO) {
        val summary = backups.restore(name)
        _setUp.value = expenses.isSetUp() || _setUp.value == true
        // The waiting-count watcher only fires when the count changes; a restore can bring back the same number.
        runCatching { expenses.fillRates(null) }
        FxWorker.enqueue(this@ExpenseApp)
        summary
    }

    /**
     * Receipts read before photos went to the gallery were kept in files/receipts as "<stem>.jpg|pdf". Moves them
     * to the gallery once (the clean-up counts their age from the move); a file is only removed after its gallery
     * copy is written.
     */
    private suspend fun moveOldReceiptsToGallery() {
        val old = File(filesDir, "receipts").listFiles().orEmpty().filter { it.extension == "jpg" || it.extension == "pdf" }
        for (f in old) {
            runCatching {
                store.save(f.nameWithoutExtension, f, f.extension == "pdf", java.time.Instant.ofEpochMilli(f.lastModified()))
                f.delete()
            }
        }
    }

    /** Lists the gallery's receipt files again. */
    suspend fun refreshPhotos() {
        _photos.value = withContext(Dispatchers.IO) { runCatching { store.list() }.getOrNull() ?: _photos.value.orEmpty() }
    }

    /** Runs the clean-up now; files Android must confirm come back in the result. */
    suspend fun cleanUpPhotos(): CleanupResult = withContext(Dispatchers.IO) {
        cleaner.clean().also { refreshPhotos() }
    }

    /** Deletes receipt files; returns the ones Android only deletes after the user confirms. */
    suspend fun deletePhotos(files: List<ReceiptFile>): List<ReceiptFile> = withContext(Dispatchers.IO) {
        files.filterNot { runCatching { store.delete(it) }.getOrDefault(true) }.also { refreshPhotos() }
    }

    /** Keeps receipt files from the clean-up, or stops keeping them. */
    suspend fun keepPhotos(stems: Collection<String>, keep: Boolean) = withContext(Dispatchers.IO) { expenses.setKept(stems, keep) }

    fun refreshQueueState() = _queueState.update { it.copy(pending = queue.pendingCount(), failed = queue.failedCount()) }
    fun setQueueError(message: String?) = _queueState.update { it.copy(lastError = message) }
    fun onRead() {
        _queueState.update { it.copy(pending = queue.pendingCount(), readThisSession = it.readThisSession + 1, lastError = null) }
        scope.launch { refreshPhotos() }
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

    /** Saves typed budgets (category -> text, changed fields only); throws with the reasons they were refused. */
    suspend fun saveBudgets(typed: Map<String, String>) = withContext(Dispatchers.IO) { expenses.saveBudgets(typed) }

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
        expenses.delete(fileId).also {
            // Android may want a confirmation for a photo from before a reinstall; then it stays, unlinked.
            runCatching { store.find(fileId)?.let { f -> store.delete(f) } }
            refreshPhotos()
        }
    }

    /**
     * A receipt's line items and current split. Stored items are used unless [refresh]; otherwise Gemini reads them
     * from the receipt file and they're stored. Throws with the reason.
     */
    suspend fun receiptItems(fileId: String, refresh: Boolean = false): ReceiptItems = withContext(Dispatchers.IO) {
        val baseId = fileId.substringBefore('~')
        if (!refresh) expenses.receiptItems(baseId)?.let { return@withContext it }
        val (file, _) = receiptFile(baseId) ?: throw IOException(
            "The receipt photo isn't on this phone (cleaned up, or saved before a reinstall), so its items can't be read",
        )
        reader.readItems(baseId, file)
    }

    /** Saves a split and returns a summary. Throws with the reasons it was refused. */
    suspend fun saveSplit(fileId: String, items: List<ReceiptItem>): String = withContext(Dispatchers.IO) {
        expenses.saveSplit(fileId, items.map { it.toCore() })
    }

    /**
     * The receipt file for an expense: in the gallery for receipts read here (copied to the cache to show or read);
     * for older ones fetched from n8n (transitional) and cached in cacheDir/receipts. Null when there's no file.
     */
    suspend fun receiptFile(rowFileId: String): Pair<File, String>? = withContext(Dispatchers.IO) {
        val fileId = rowFileId.substringBefore('~')   // a split row shows its receipt's file
        store.find(fileId)?.let { return@withContext localCopy(it) }
        val dir = File(cacheDir, "receipts").apply { mkdirs() }
        val safe = receiptStem(fileId)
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

    /** A gallery file copied to the cache, to show it or send it to Gemini. */
    suspend fun localCopy(file: ReceiptFile): Pair<File, String> = withContext(Dispatchers.IO) {
        val dir = File(cacheDir, "view").apply { mkdirs() }
        // Copies are short-lived: older ones go, the one being shown or read stays.
        val old = System.currentTimeMillis() - 10 * 60 * 1000
        dir.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
        val f = File(dir, "${System.nanoTime()}-${file.name}")
        store.copy(file, f)
        f to (if (file.pdf) PDF else "image/*")
    }
}
