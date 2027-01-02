package io.github.buildinprogresstech.expenses

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.buildinprogresstech.expenses.core.shouldBackUp
import io.github.buildinprogresstech.expenses.core.BACKUPS_KEPT
import io.github.buildinprogresstech.expenses.core.BACKUP_META_PREFIX
import io.github.buildinprogresstech.expenses.core.Backup
import io.github.buildinprogresstech.expenses.core.BackupSummary
import io.github.buildinprogresstech.expenses.core.backupFileName
import io.github.buildinprogresstech.expenses.core.backupsToDelete
import io.github.buildinprogresstech.expenses.core.decodeBackup
import io.github.buildinprogresstech.expenses.core.encodeBackup
import io.github.buildinprogresstech.expenses.core.newestBackup
import io.github.buildinprogresstech.expenses.core.summary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Where backup files go: the app's folder in the user's Google Drive (drive.file), or a fake in tests. Files are
 * addressed by name; network and storage problems throw [IOException].
 */
interface BackupTarget {
    /** Names of the files in the backup folder (backups and anything else). */
    suspend fun list(): List<String>
    suspend fun upload(name: String, bytes: ByteArray)
    suspend fun download(name: String): ByteArray
    suspend fun delete(name: String)
}

sealed interface BackupOutcome {
    /** Backups aren't set up (no Drive account yet): nothing was done. */
    data object NotSetUp : BackupOutcome
    /** This phone hasn't finished first-run setup (or restored a backup), so there's nothing to back up yet. */
    data object PhoneEmpty : BackupOutcome
    /** [deleted]: older backups removed to keep [BACKUPS_KEPT]; [notDeleted]: ones that failed, tried again next time. */
    data class Done(val name: String, val deleted: List<String>, val notDeleted: List<String> = emptyList()) : BackupOutcome
}

/** The last backup as recorded on this phone (meta backup.*), for Settings. */
data class BackupStatus(
    val lastOkAt: Instant?,
    val lastName: String?,
    val lastError: String?,
    val lastErrorAt: Instant?,
    /** The last attempt needed a new Google sign-in and no backup has worked since. */
    val needsSignIn: Boolean = false,
)

/** A backup file the user picked and that read correctly, waiting for the user's yes: its display name, contents and summary. */
data class PickedBackup(val name: String, val backup: Backup, val summary: BackupSummary)

/**
 * Makes and restores backups: a snapshot of the database ([ExpenseRepo.snapshot]) in :core's file format, uploaded to
 * [target], keeping the [BACKUPS_KEPT] newest. [target] is null until the user connects Drive.
 */
class BackupRunner(
    private val repo: ExpenseRepo,
    private val target: () -> BackupTarget?,
    private val clock: () -> Instant = { Instant.now() },
) {
    /** One backup. Throws (IOException for network/Drive problems) after recording the error. */
    suspend fun backUp(): BackupOutcome = runLock.withLock {
        val t = target() ?: return@withLock BackupOutcome.NotSetUp
        if (!shouldBackUp(repo.isSetUp())) return@withLock BackupOutcome.PhoneEmpty
        val now = clock()
        recordErrors(now) {
            val bytes = encodeBackup(repo.snapshot(now))
            // Never upload a file that couldn't be restored.
            decodeBackup(bytes).getOrElse { throw IllegalStateException("The backup made on this phone doesn't read back: ${it.message}") }
            val name = backupFileName(now)
            t.upload(name, bytes)
            repo.setMeta(LAST_OK_AT, now.toString())
            repo.setMeta(LAST_NAME, name)
            repo.setMeta(LAST_ERROR, "")
            // The new backup is safe; trimming old ones may fail without failing the backup.
            val old = runCatching { backupsToDelete(t.list(), BACKUPS_KEPT, justMade = name) }.getOrDefault(emptyList())
            val failed = old.filter { n -> runCatching { t.delete(n) }.isFailure }
            BackupOutcome.Done(name, old - failed.toSet(), failed)
        }
    }

    /** A backup for a file the user picks (ADR 0034): the same bytes Drive gets. Never touches Drive's status (meta backup.*). */
    suspend fun fileBackup(): Pair<ByteArray, BackupSummary> = runLock.withLock {
        if (!shouldBackUp(repo.isSetUp())) throw IOException(NOTHING_TO_SAVE)
        val now = clock()
        val bytes = encodeBackup(repo.snapshot(now))
        // Never hand the user a file that couldn't be restored.
        val b = decodeBackup(bytes).getOrElse { throw IllegalStateException("The backup made on this phone doesn't read back: ${it.message}") }
        bytes to b.summary()
    }

    /** Replaces everything on this phone with a backup the user picked and [decodeBackup] already checked; one transaction ([ExpenseRepo.restore]). */
    suspend fun restoreFrom(b: Backup): BackupSummary = runLock.withLock {
        looked = null
        repo.restore(b)
        b.summary()
    }

    /** The newest backup in [target] and what it holds, to show before restoring; null when there is none. */
    suspend fun newest(): Pair<String, BackupSummary>? {
        looked = null
        val t = target() ?: return null
        val name = newestBackup(t.list()) ?: return null
        val b = read(t, name)
        looked = name to b // restoring it next doesn't download it again (names carry a timestamp, so one name is one file)
        return name to b.summary()
    }

    @Volatile private var looked: Pair<String, Backup>? = null

    /** Drops the backup kept from [newest] (when Drive is disconnected: the next one may be another account's). */
    fun forgetLooked() { looked = null }

    /** Replaces everything on this phone with the backup [name]. A bad file changes nothing and throws IOException. */
    suspend fun restore(name: String): BackupSummary = runLock.withLock {
        val t = target() ?: throw IOException("Backups aren't set up")
        val b = looked?.takeIf { it.first == name }?.second ?: read(t, name)
        looked = null
        repo.restore(b)
        b.summary()
    }

    private suspend fun read(t: BackupTarget, name: String) =
        decodeBackup(t.download(name)).getOrElse { throw IOException(it.message, it) }

    suspend fun status(): BackupStatus {
        val ok = repo.meta(LAST_OK_AT)?.let { runCatching { Instant.parse(it) }.getOrNull() }
        val needsAt = repo.meta(NEEDS_SIGN_IN_AT)?.let { runCatching { Instant.parse(it) }.getOrNull() }
        return BackupStatus(
            ok,
            repo.meta(LAST_NAME),
            repo.meta(LAST_ERROR)?.takeIf { it.isNotEmpty() },
            repo.meta(LAST_ERROR_AT)?.let { runCatching { Instant.parse(it) }.getOrNull() },
            // Stamped with when the failed attempt started, so a success that started later wins over a late failure.
            needsSignIn = needsAt != null && (ok == null || needsAt > ok),
        )
    }

    /** Forgets the last error and any "sign in again" (when Drive is disconnected, so a new connection starts clean). */
    suspend fun clearProblems() = runLock.withLock {
        repo.setMeta(LAST_ERROR, "")
        repo.setMeta(LAST_ERROR_AT, "")
        repo.setMeta(NEEDS_SIGN_IN_AT, "")
    }

    /** The user signed in again: forget "sign in again" until a new attempt says so. */
    suspend fun clearSignInNeeded() = repo.setMeta(NEEDS_SIGN_IN_AT, "")

    /** [startedAt] is when this attempt began. */
    private suspend fun <T> recordErrors(startedAt: Instant, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        runCatching {
            repo.setMeta(LAST_ERROR, e.message ?: e.javaClass.simpleName)
            repo.setMeta(LAST_ERROR_AT, clock().toString())
            if (e.needsSignIn) repo.setMeta(NEEDS_SIGN_IN_AT, startedAt.toString())
        }
        throw e
    }

    /** The daily job and "Back up now" share one process: only one backup or restore at a time. */
    private val runLock = Mutex()

    companion object {
        const val LAST_OK_AT = "${BACKUP_META_PREFIX}last_ok_at"
        const val LAST_NAME = "${BACKUP_META_PREFIX}last_name"
        const val LAST_ERROR = "${BACKUP_META_PREFIX}last_error"
        const val LAST_ERROR_AT = "${BACKUP_META_PREFIX}last_error_at"
        const val NEEDS_SIGN_IN_AT = "${BACKUP_META_PREFIX}needs_sign_in_at"
        const val NOTHING_TO_SAVE = "Nothing to save yet: this phone isn't set up. Restore a backup, or finish setup first."
    }
}

/**
 * What the daily job reports to WorkManager: network or Drive trouble is retried a few times with backoff; after
 * that, or on any other error, this day's run ends and the next day's tries again.
 */
suspend fun runBackup(runner: BackupRunner, attempt: Int): ListenableWorker.Result = try {
    runner.backUp()
    ListenableWorker.Result.success()
} catch (e: CancellationException) {
    throw e
} catch (e: IOException) {
    // Sign-in trouble can't be retried away: the user has to sign in on screen. The daily job stays scheduled in case it clears up.
    if (!e.needsSignIn && attempt + 1 < BackupWorker.MAX_TRIES) ListenableWorker.Result.retry() else ListenableWorker.Result.failure()
} catch (e: Exception) {
    ListenableWorker.Result.failure()
}

/** The daily backup. Scheduled once backups are set up ([schedule]); does nothing while they aren't. */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        runBackup((applicationContext as ExpenseApp).backups, runAttemptCount)
    }

    companion object {
        const val NAME = "daily-backup"
        const val MAX_TRIES = 4

        /** Once a day, with a network and enough battery. Calling it again keeps the existing schedule. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(NAME)
        }
    }
}
