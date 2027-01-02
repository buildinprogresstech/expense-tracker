package io.github.buildinprogresstech.expenses

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.META_INCOME
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.decodeBackup
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

/** Saving a backup to a file and restoring from one, with Drive left unconnected. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BackupFileTest {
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
}
