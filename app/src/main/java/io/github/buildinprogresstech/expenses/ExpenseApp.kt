package io.github.buildinprogresstech.expenses

import android.app.Application
import android.app.UiModeManager
import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.work.Configuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.Backup
import io.github.buildinprogresstech.expenses.core.BackupSummary
import io.github.buildinprogresstech.expenses.core.BACKUP_TOO_LARGE
import io.github.buildinprogresstech.expenses.core.CategoryEdit
import io.github.buildinprogresstech.expenses.core.MAX_BACKUP_FILE_BYTES
import io.github.buildinprogresstech.expenses.core.backupSaveName
import io.github.buildinprogresstech.expenses.core.bareAuthority
import io.github.buildinprogresstech.expenses.core.decodeBackup
import io.github.buildinprogresstech.expenses.core.isShareableSource
import io.github.buildinprogresstech.expenses.core.readAtMost
import io.github.buildinprogresstech.expenses.core.summary
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.GroupEdit
import io.github.buildinprogresstech.expenses.core.LineEdit
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.ThemeMode
import io.github.buildinprogresstech.expenses.core.themeModeFrom
import io.github.buildinprogresstech.expenses.core.mayDeleteCachedHistory
import io.github.buildinprogresstech.expenses.core.keepUntil
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth

/** Budget review state kept only on this phone (SharedPreferences "ui", never in backups). */
data class ReviewPhone(
    val hidden: Map<String, String> = emptyMap(),
    val laterMonth: YearMonth? = null,
    val nudgeDismissed: Boolean = false,
)

class ExpenseApp : Application(), Configuration.Provider {
    /** WorkManager starts on first use with its defaults (also in tests, where the automatic start isn't there). */
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    /** Who installed the app (Google Play is `com.android.vending`); all null when unknown (ADR 0023). */
    private val installSource by lazy {
        runCatching { packageManager.getInstallSourceInfo(packageName) }.getOrNull()
    }
    val installingPackage: String? get() = installSource?.installingPackageName
    val initiatingPackage: String? get() = installSource?.initiatingPackageName
    val originatingPackage: String? get() = installSource?.originatingPackageName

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

    /** Whether first-run setup is done; null until the saved data has loaded and the database has answered. */
    private val _setUp = MutableStateFlow<Boolean?>(null)
    val setUp: StateFlow<Boolean?> = _setUp

    /** Completes once the database's first [ExpenseData] emission has reached [_data]. */
    private val dataLoaded = CompletableDeferred<Unit>()

    /** Phone-only preferences (not in the database, so not in Drive backups: ADR 0019). */
    private val uiPrefs by lazy { getSharedPreferences("ui", MODE_PRIVATE) }

    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    /** The theme choice; System follows the phone's dark mode. */
    val themeMode: StateFlow<ThemeMode> = _themeMode

    fun setThemeMode(mode: ThemeMode) {
        uiPrefs.edit().putString("theme", mode.id).apply()
        _themeMode.value = mode
        applyNightMode(mode)
    }

    private val _reviewPhone = MutableStateFlow(ReviewPhone())
    val reviewPhone: StateFlow<ReviewPhone> = _reviewPhone

    /** Reloads the budget review phone-only prefs, dropping Keep entries whose date has passed (or can't be read). */
    fun loadReviewPhone(today: LocalDate = LocalDate.now()) {
        val all = uiPrefs.all
        val hidden = mutableMapOf<String, String>()
        val stale = mutableListOf<String>()
        for ((key, value) in all) {
            if (!key.startsWith("review.keep.")) continue
            val s = value as? String
            val until = s?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (until != null && until.isAfter(today)) hidden[key.removePrefix("review.keep.")] = s
            else stale.add(key)
        }
        val editor = uiPrefs.edit()
        stale.forEach { editor.remove(it) }
        editor.apply()
        val later = (all["review.laterMonth"] as? String)?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
        _reviewPhone.value = ReviewPhone(
            hidden = hidden,
            laterMonth = later,
            nudgeDismissed = uiPrefs.getBoolean("plan.nudgeDismissed", false),
        )
    }

    /** Hides [category] from budget review for three months from [today]. */
    fun keepBudget(category: String, today: LocalDate = LocalDate.now()) {
        uiPrefs.edit().putString("review.keep.${category.lowercase()}", keepUntil(today).toString()).apply()
        loadReviewPhone(today)
    }

    /** Hides the budget review card until next month. */
    fun reviewLater(today: LocalDate = LocalDate.now()) {
        uiPrefs.edit().putString("review.laterMonth", YearMonth.from(today).toString()).apply()
        loadReviewPhone(today)
    }

    /** Stops showing the dashboard planner nudge. */
    fun dismissPlanNudge() {
        uiPrefs.edit().putBoolean("plan.nudgeDismissed", true).apply()
        loadReviewPhone()
    }

    /** Sets the app's own night mode, so the window, system bars and Compose all agree. Idempotent. */
    private fun applyNightMode(mode: ThemeMode) {
        getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (mode) {
                ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }

    override fun onCreate() {
        super.onCreate()
        _themeMode.value = themeModeFrom(uiPrefs.getString("theme", null))
        applyNightMode(_themeMode.value)
        loadReviewPhone()
        queue = ReceiptQueue(this)
        expenses = ExpenseRepo(AppDatabase.open(this))
        scans = ScanLog(this)
        geminiKey = KeystoreSecret(this)
        // Called from the read's coroutine after each Gemini answer.
        gemini = GeminiClient({ geminiKey.get() }, usage = { model, code, tokens -> expenses.recordUsage(model, code, tokens) })
        store = GalleryStore(this)
        cleaner = PhotoCleaner(expenses, store)
        reader = ReceiptReader(expenses, gemini, store)
        backups = BackupRunner(expenses, { backupTarget })
        if (driveConnected) connectBackups(DriveBackupTarget(driveTokens))
        scope.launch { expenses.data.collect { _data.value = it; dataLoaded.complete(Unit) } }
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
        scope.launch {
            dataLoaded.await()
            _setUp.value = withContext(Dispatchers.IO) { expenses.isSetUp() }
        }
        scope.launch(Dispatchers.IO) { removeOldBackendFiles() }
        scope.launch(Dispatchers.IO) { runCatching { expenses.pruneUsage() } }
        // A receipt left "reading" by a killed process is just waiting again.
        scans.scans.value.filter { it.state == ScanState.READING || it.state == ScanState.UPLOADING }
            .forEach { s -> scans.update(s.clientId) { it.copy(state = ScanState.WAITING) } }
        refreshQueueState()
        if (queue.pendingCount() > 0) ReadWorker.enqueue(this)
    }

    /**
     * The old n8n backend's leftovers, removed quietly on every start (cheap once they're gone): its address and key (files/config.json, the key in
     * plain text), the receipts downloaded from it (cacheDir/receipts) and the cached history (files/expenses.json). The history goes only
     * once the import has marked itself done (`mayDeleteCachedHistory`); on a phone where it never finished the file is kept, as nothing else has that copy.
     */
    private suspend fun removeOldBackendFiles() {
        runCatching { File(filesDir, "config.json").delete() }
        runCatching { File(filesDir, "config.json.tmp").delete() }
        runCatching { File(cacheDir, "receipts").deleteRecursively() }
        runCatching {
            if (mayDeleteCachedHistory(expenses.meta("legacy_imported_at"))) File(filesDir, "expenses.json").delete()
        }
    }

    /** Starts daily backups to [target] (Google Drive once it's connected). */
    fun connectBackups(target: BackupTarget) {
        backupTarget = target
        BackupWorker.schedule(this)
    }

    fun disconnectBackups() {
        backupTarget = null
        backups.forgetLooked()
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

    /**
     * Disconnects Drive and takes the permission back from Google. The result says whether Google confirmed (it
     * can't when offline: the user can then remove the app in their Google account). A new sign-in waits for it
     * ([awaitRevoke]), so it can't be undone by a revoke that was still running.
     */
    fun disconnectDrive(): Deferred<Boolean> {
        drivePrefs.edit().putBoolean("connected", false).apply()
        disconnectBackups()
        // A new connection starts without the old error or "sign in again".
        scope.launch(Dispatchers.IO) { runCatching { backups.clearProblems() } }
        return scope.async(Dispatchers.IO) { driveTokens.revoke() }.also { revoking = it }
    }

    @Volatile private var revoking: Deferred<Boolean>? = null

    /** Waits (at most a few seconds) for a revoke that is still running. */
    suspend fun awaitRevoke() { withTimeoutOrNull(10_000) { revoking?.await() } }

    /**
     * Replaces this phone's data with a backup; a restored backup also counts as set up when it was. First-run setup
     * passes [keepSetup] so the setup screen stays up (to ask for the Gemini key, which isn't in backups) until it
     * calls [finishSetup]. (If the app is closed before that, the restored backup already says setup is done, so the next
     * start opens the dashboard without a key; the key can be added in Settings.)
     */
    suspend fun restoreBackup(name: String, keepSetup: Boolean = false) = withContext(Dispatchers.IO) {
        val summary = backups.restore(name)
        afterRestore(keepSetup)
        summary
    }

    /** After any restore: set-up state, rates for restored foreign expenses, and the rate worker. */
    private suspend fun afterRestore(keepSetup: Boolean) {
        if (!keepSetup) _setUp.value = expenses.isSetUp() || _setUp.value == true
        // The waiting-count watcher only fires when the count changes; a restore can bring back the same number.
        runCatching { expenses.fillRates(null) }
        FxWorker.enqueue(this)
    }

    /** Writes a backup to a document the user just created (ADR 0034). Returns its name and what it holds. */
    suspend fun saveBackupFile(uri: Uri): Pair<String, BackupSummary> = withContext(Dispatchers.IO) {
        val (bytes, summary) = backups.fileBackup() // NOTHING_TO_SAVE etc. fail here, before the file is touched
        val out = try {
            contentResolver.openOutputStream(uri, "wt")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw IOException(CANT_WRITE, e)
        } ?: throw IOException(CANT_WRITE)
        try {
            out.use { it.write(bytes) } // close() can report the provider's failure too
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(contentResolver, uri) } // don't leave a cut-off file behind
            if (e is CancellationException) throw e
            throw IOException(CANT_WRITE, e)
        }
        val name = contentResolver.pickedFileInfo(uri).name ?: backupSaveName(LocalDate.now())
        name to summary
    }

    /** Reads and checks a backup file the user picked; nothing on the phone changes (ADR 0008 for the uri). */
    suspend fun readBackupFile(uri: Uri): PickedBackup = withContext(Dispatchers.IO) {
        // 1. Only content from other apps (as importUri). Fail closed if the owner can't be looked up.
        val owner = try {
            bareAuthority(uri.authority)?.let { packageManager.resolveContentProvider(it, 0)?.packageName }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw IOException(CANT_OPEN, e)
        }
        if (!isShareableSource(uri.scheme, uri.authority, owner, packageName)) throw IOException(CANT_OPEN)
        // 2. The size, when the provider says.
        val info = contentResolver.pickedFileInfo(uri)
        if (info.size != null && info.size > MAX_BACKUP_FILE_BYTES) throw IOException(BACKUP_TOO_LARGE)
        // 3. At most MAX_BACKUP_FILE_BYTES, whatever SIZE said.
        val input = try {
            contentResolver.openInputStream(uri)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw IOException(CANT_OPEN, e)
        } ?: throw IOException(CANT_OPEN)
        val bytes = try {
            input.use { readAtMost(it, MAX_BACKUP_FILE_BYTES) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw IOException(CANT_READ, e)
        } ?: throw IOException(BACKUP_TOO_LARGE)
        // 4. Bounded unzip and every check; only a fully decoded backup leaves this function.
        val b = decodeBackup(bytes).getOrElse { throw IOException(it.message ?: "The backup file is damaged and can't be read", it) }
        PickedBackup(info.name ?: "the file", b, b.summary())
    }

    /** Replaces this phone's data with a picked backup already checked by [readBackupFile]; see [restoreBackup] for [keepSetup]. */
    suspend fun restoreBackupFile(b: Backup, keepSetup: Boolean = false): BackupSummary = withContext(Dispatchers.IO) {
        val summary = backups.restoreFrom(b)
        afterRestore(keepSetup)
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

    /** Deletes receipt files; says which ones Android only deletes after the user confirms and how many couldn't be deleted. */
    suspend fun deletePhotos(files: List<ReceiptFile>): DeleteOutcome = withContext(Dispatchers.IO) {
        deleteNamed(store, files).also { refreshPhotos() }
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

    /** Sets a category's emoji and/or hint for Gemini (null = leave as it is); throws with the reason when refused. */
    suspend fun styleCategory(name: String, emoji: String?, hint: String?) = withContext(Dispatchers.IO) { expenses.styleCategory(name, emoji, hint) }

    /** Saves typed budgets (category -> text, changed fields only); throws with the reasons they were refused. */
    suspend fun saveBudgets(typed: Map<String, String>) = withContext(Dispatchers.IO) { expenses.saveBudgets(typed) }

    suspend fun editGroups(edit: GroupEdit) =
        withContext(Dispatchers.IO) { expenses.editGroups(edit) }

    suspend fun setCategoryGroup(category: String, group: String) =
        withContext(Dispatchers.IO) { expenses.setCategoryGroup(category, group) }

    /** Saves typed plain budgets and typed line amounts/periods together; throws with the reasons they were refused. */
    suspend fun saveBudgetPlans(
        typed: Map<String, String>,
        periods: Map<String, BudgetPeriod>,
        lineTyped: Map<String, String> = emptyMap(),
        linePeriods: Map<String, BudgetPeriod> = emptyMap(),
    ) = withContext(Dispatchers.IO) { expenses.saveBudgetPlans(typed, periods, lineTyped, linePeriods) }

    /** Applies one structural budget line edit; throws with the reason it was refused. */
    suspend fun editLines(edit: LineEdit) = withContext(Dispatchers.IO) { expenses.editLines(edit) }

    /** Applies the budget review's Set (plain amounts and category Adjustments) in one transaction. */
    suspend fun applyBudgetChanges(changes: Map<String, Double>) =
        withContext(Dispatchers.IO) { expenses.applyBudgetChanges(changes) }

    suspend fun saveIncome(text: String) = withContext(Dispatchers.IO) { expenses.saveIncome(text) }

    suspend fun saveReviewThreshold(t: Int?) = withContext(Dispatchers.IO) { expenses.saveReviewThreshold(t) }

    suspend fun addHouseholdCategories(picked: List<String>) = withContext(Dispatchers.IO) { expenses.addHouseholdCategories(picked) }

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
            runCatching { deleteReceiptFiles(store, fileId) }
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
            "The receipt photo isn't on this phone (cleaned up, saved before a reinstall, or logged before this app), so its items can't be read",
        )
        reader.readItems(baseId, file)
    }

    /** Saves a split and returns a summary. Throws with the reasons it was refused. */
    suspend fun saveSplit(fileId: String, items: List<ReceiptItem>): String = withContext(Dispatchers.IO) {
        expenses.saveSplit(fileId, items.map { it.toCore() })
    }

    /**
     * The receipt file for an expense: in the gallery (copied to the cache to show or read). Null when there's no
     * file: cleaned up, saved before a reinstall, or logged before this app read receipts itself.
     */
    suspend fun receiptFile(rowFileId: String): Pair<File, String>? = withContext(Dispatchers.IO) {
        val fileId = rowFileId.substringBefore('~')   // a split row shows its receipt's file
        store.find(fileId)?.let { localCopy(it) }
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

private const val CANT_OPEN = "This file can't be opened"
private const val CANT_READ = "The file couldn't be read"
private const val CANT_WRITE = "The file couldn't be written"

/** A picked document's name and size, each null when the provider doesn't say (or fails to). */
private data class PickedFileInfo(val name: String?, val size: Long?)

private fun ContentResolver.pickedFileInfo(uri: Uri): PickedFileInfo = try {
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (!c.moveToFirst()) return@use PickedFileInfo(null, null)
        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val si = c.getColumnIndex(OpenableColumns.SIZE)
        val name = runCatching { if (ni >= 0 && !c.isNull(ni)) c.getString(ni) else null }.getOrNull()
            ?.replace(Regex("[\\p{Cc}\\p{Cf}]"), " ")?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
        val size = runCatching { if (si >= 0 && !c.isNull(si)) c.getLong(si) else null }.getOrNull()?.takeIf { it > 0 }
        PickedFileInfo(name, size)
    } ?: PickedFileInfo(null, null)
} catch (e: RuntimeException) {
    PickedFileInfo(null, null) // the name and size are only hints; reading still applies the limit
}
