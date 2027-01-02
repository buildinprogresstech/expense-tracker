package io.github.buildinprogresstech.expenses

import android.content.pm.ProviderInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.BACKUP_TOO_LARGE
import io.github.buildinprogresstech.expenses.core.MAX_BACKUP_FILE_BYTES
import io.github.buildinprogresstech.expenses.core.META_INCOME
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.decodeBackup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Saving a backup to a file and restoring from one, with Drive left unconnected. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BackupFileTest {
    private val app = ApplicationProvider.getApplicationContext<ExpenseApp>()

    @Before
    fun serve() {
        TestBackupProvider.reset()
        Robolectric.setupContentProvider(TestBackupProvider::class.java, "test.backupfile")
        Robolectric.setupContentProvider(TestBackupProvider::class.java, "${app.packageName}.testbackup")
    }

    private fun phone(setUp: Boolean = true): ExpenseApp {
        val app = ApplicationProvider.getApplicationContext<ExpenseApp>()
        if (setUp) runBlocking { app.finishSetup() }
        return app
    }

    @Test
    fun fileBackupDecodesToTheSavedExpenseAndLeavesDriveStatusAlone() = runBlocking {
        val app = phone()
        app.save(SaveRequest(clientId = "client-bf01", date = "2026-12-01", merchant = "Corner Grocer", category = "Groceries", amount = 12.34))

        val (bytes, summary) = app.backups.fileBackup()
        val decoded = decodeBackup(bytes).getOrThrow()
        assertEquals(1, decoded.expenses.size)
        assertEquals(1, summary.expenses)
        assertNull(app.backups.status().lastOkAt)
    }

    @Test
    fun aPhoneThatIsntSetUpThrowsNothingToSave() = runBlocking {
        val app = phone(setUp = false)
        assertFalse(app.expenses.isSetUp())

        val e = runCatching { app.backups.fileBackup() }.exceptionOrNull()
        assertTrue(e is IOException && e.message == BackupRunner.NOTHING_TO_SAVE)
    }

    @Test
    fun restoreBackupFileRestoresTheSeedFixture() = runBlocking {
        val app = phone(setUp = false)
        val fixtureBytes = checkNotNull(javaClass.getResourceAsStream("/backup-v5-seed.json.gz")) { "missing test fixture" }.use { it.readBytes() }

        app.restoreBackupFile(decodeBackup(fixtureBytes).getOrThrow())

        assertEquals(12, app.expenses.data.first().expenses.size)
        assertEquals("5200.0", app.expenses.meta(META_INCOME))
    }

    private suspend fun readFailure(uri: Uri): Throwable {
        val e = runCatching { app.readBackupFile(uri) }.exceptionOrNull()
        assertTrue("expected an IOException, got $e", e is IOException)
        return e!!
    }

    @Test
    fun readsAShareableBackupWithoutTouchingPhoneData() = runBlocking {
        val uri = Uri.parse("content://test.backupfile/seed")
        val picked = app.readBackupFile(uri)
        assertEquals(TestBackupProvider.NAME, picked.name)
        assertEquals(12, picked.summary.expenses)
        assertTrue(app.expenses.data.first().expenses.isEmpty())
    }

    @Test
    fun refusesThisAppsOwnAuthorityWithoutOpeningIt() = runBlocking {
        val e = readFailure(Uri.parse("content://${app.packageName}.testbackup/seed"))
        assertEquals("This file can't be opened", e.message)
        assertTrue(TestBackupProvider.opened.isEmpty())
    }

    @Test
    fun refusesAProviderOwnedByThisAppWithoutOpeningIt() = runBlocking {
        shadowOf(app.packageManager).addOrUpdateProvider(ProviderInfo().apply {
            authority = "test.ownedbyus"
            packageName = app.packageName
            name = TestBackupProvider::class.java.name
            applicationInfo = app.applicationInfo
        })
        val e = readFailure(Uri.parse("content://test.ownedbyus/seed"))
        assertEquals("This file can't be opened", e.message)
    }

    @Test
    fun refusesAFileSchemeUri() = runBlocking {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/backup-v5-seed.json.gz")).use { it.readBytes() }
        val file = File(app.cacheDir, "local-backup.json.gz").apply { writeBytes(bytes) }
        val e = readFailure(Uri.fromFile(file))
        assertEquals("This file can't be opened", e.message)
    }

    @Test
    fun refusesAnOversizedDeclaredSizeBeforeOpening() = runBlocking {
        val e = readFailure(Uri.parse("content://test.backupfile/huge-size"))
        assertEquals(BACKUP_TOO_LARGE, e.message)
        assertTrue(TestBackupProvider.opened.isEmpty())
    }

    @Test
    fun refusesAnOversizedStreamWhenSizeIsMissing() = runBlocking {
        val uri = Uri.parse("content://test.backupfile/no-size")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(ByteArray(MAX_BACKUP_FILE_BYTES + 1)) }
        val e = readFailure(uri)
        assertEquals(BACKUP_TOO_LARGE, e.message)
    }

    @Test
    fun refusesAMissingFileAsCantOpen() = runBlocking {
        val e = readFailure(Uri.parse("content://test.backupfile/missing"))
        assertEquals("This file can't be opened", e.message)
    }

    @Test
    fun reportsACutOffStreamAsCantRead() = runBlocking {
        val uri = Uri.parse("content://test.backupfile/no-size")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) {
            object : InputStream() {
                private var served = 0
                override fun read(): Int = if (served < 100) {
                    served++
                    'x'.code
                } else {
                    throw IOException("cut off")
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (served >= 100) throw IOException("cut off")
                    val n = minOf(len, 100 - served)
                    b.fill('x'.code.toByte(), off, off + n)
                    served += n
                    return n
                }
            }
        }
        val e = readFailure(uri)
        assertEquals("The file couldn't be read", e.message)
    }

    @Test
    fun reportsADamagedBackupWithTheDecoderMessage() = runBlocking {
        val e = readFailure(Uri.parse("content://test.backupfile/damaged"))
        assertEquals(decodeBackup("not a backup".toByteArray()).exceptionOrNull()?.message, e.message)
    }

    private suspend fun setUpWithOneExpense() {
        app.finishSetup()
        app.save(SaveRequest(clientId = "client-bf01", date = "2026-12-01", merchant = "Corner Grocer", category = "Groceries", amount = 12.34))
    }

    @Test
    fun writesABackupToAPickedFile() = runBlocking {
        setUpWithOneExpense()
        val uri = Uri.parse("content://test.backupfile/out")
        val buffer = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri, buffer)

        val (name, summary) = app.saveBackupFile(uri)

        assertEquals(TestBackupProvider.NAME, name)
        assertEquals(1, summary.expenses)
        assertEquals(1, decodeBackup(buffer.toByteArray()).getOrThrow().expenses.size)
        assertTrue(TestBackupProvider.calls.isEmpty())
    }

    @Test
    fun aFailedWriteReportsCantWriteAndDeletesTheDocument() = runBlocking {
        setUpWithOneExpense()
        val uri = Uri.parse("content://test.backupfile/out")
        shadowOf(app.contentResolver).registerOutputStream(uri, object : OutputStream() {
            override fun write(b: Int): Unit = throw IOException("disk full")
            override fun write(b: ByteArray, off: Int, len: Int): Unit = throw IOException("disk full")
        })

        val e = runCatching { app.saveBackupFile(uri) }.exceptionOrNull()
        assertTrue("expected an IOException, got $e", e is IOException)
        assertEquals("The file couldn't be written", e?.message)
        assertEquals(listOf("android:deleteDocument"), TestBackupProvider.calls)
    }

    @Test
    fun aCloseFailureReportsCantWriteAndDeletesTheDocument() = runBlocking {
        setUpWithOneExpense()
        val uri = Uri.parse("content://test.backupfile/out")
        shadowOf(app.contentResolver).registerOutputStream(uri, object : ByteArrayOutputStream() {
            override fun close() {
                throw IOException("provider failed")
            }
        })

        val e = runCatching { app.saveBackupFile(uri) }.exceptionOrNull()
        assertTrue("expected an IOException, got $e", e is IOException)
        assertEquals("The file couldn't be written", e?.message)
        assertEquals(listOf("android:deleteDocument"), TestBackupProvider.calls)
    }

    @Test
    fun anUnopenableTargetReportsCantWrite() = runBlocking {
        setUpWithOneExpense()
        val e = runCatching { app.saveBackupFile(Uri.parse("content://test.nobody/out")) }.exceptionOrNull()
        assertTrue("expected an IOException, got $e", e is IOException)
        assertEquals("The file couldn't be written", e?.message)
    }

    @Test
    fun savingAnUnSetUpPhoneToAFileTouchesNeitherStreamNorProvider() = runBlocking {
        val uri = Uri.parse("content://test.backupfile/out")
        val buffer = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri, buffer)

        val e = runCatching { app.saveBackupFile(uri) }.exceptionOrNull()
        assertTrue("expected an IOException, got $e", e is IOException)
        assertEquals(BackupRunner.NOTHING_TO_SAVE, e?.message)
        assertEquals(0, buffer.size())
        assertTrue(TestBackupProvider.calls.isEmpty())
    }

    @Test
    fun aCancellationWhileReadingABackupIsNotSwallowed() = runBlocking {
        val uri = Uri.parse("content://test.backupfile/no-size")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) {
            object : InputStream() {
                override fun read(): Int = throw CancellationException("stopped")
                override fun read(b: ByteArray, off: Int, len: Int): Int = throw CancellationException("stopped")
            }
        }

        val e = runCatching { app.readBackupFile(uri) }.exceptionOrNull()
        assertTrue("expected a CancellationException, got $e", e is CancellationException)
        assertFalse(e is IOException)
    }

    @Test
    fun aCancellationWhileWritingABackupStillDeletesAndIsRethrown() = runBlocking {
        setUpWithOneExpense()
        val uri = Uri.parse("content://test.backupfile/out")
        shadowOf(app.contentResolver).registerOutputStream(uri, object : OutputStream() {
            override fun write(b: Int): Unit = throw CancellationException("stopped")
            override fun write(b: ByteArray, off: Int, len: Int): Unit = throw CancellationException("stopped")
        })

        val e = runCatching { app.saveBackupFile(uri) }.exceptionOrNull()
        assertTrue("expected a CancellationException, got $e", e is CancellationException)
        assertEquals(listOf("android:deleteDocument"), TestBackupProvider.calls)
    }
}
