package io.github.buildinprogresstech.expenses

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** The Backups section of Settings, driven through the real screen with an in-memory Drive. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BackupEditorTest {
    @get:Rule val compose = createComposeRule()

    @Before
    fun serveBackupFiles() {
        TestBackupProvider.reset()
        Robolectric.setupContentProvider(TestBackupProvider::class.java, "test.backupfile")
    }

    private fun pickerReturning(uri: Uri): ActivityResultRegistryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                @Suppress("UNCHECKED_CAST")
                dispatchResult(requestCode, uri as O)
            }
        }
    }

    private fun connectedApp(target: FakeTarget, setUp: Boolean = true): ExpenseApp {
        val app = ApplicationProvider.getApplicationContext<ExpenseApp>()
        if (setUp) kotlinx.coroutines.runBlocking { app.finishSetup() }
        app.getSharedPreferences("drive", android.content.Context.MODE_PRIVATE).edit().putBoolean("connected", true).commit()
        app.connectBackups(target)
        return app
    }

    /** The work runs on real IO threads, so wait in real time, letting the screen redraw between looks. */
    private fun eventually(check: () -> Unit) {
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            compose.waitForIdle()
            if (runCatching(check).isSuccess) return
            check_(end)
            Thread.sleep(50)
        }
    }

    private fun check_(end: Long) { if (System.currentTimeMillis() > end) throw AssertionError("Timed out waiting for the screen") }

    @Test
    fun backUpNowUploadsAFileAndSaysSo() {
        val target = FakeTarget()
        val app = connectedApp(target)
        compose.setContent { BackupEditor(app) }

        compose.onNodeWithText("Back up now").performSemanticsAction(SemanticsActions.OnClick)
        eventually { assertEquals(1, target.files.size) }
        eventually { compose.onNodeWithText("✓ Backed up").assertExists() }

        assertEquals(1, target.files.size)
    }

    @Test
    fun aPhoneThatIsntSetUpUploadsNothingAndSaysWhy() {
        val target = FakeTarget()
        val app = connectedApp(target, setUp = false)
        compose.setContent { BackupEditor(app) }

        compose.onNodeWithText("Back up now").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Nothing backed up yet", substring = true).assertExists() }
        assertEquals(0, target.files.size)
    }

    @Test
    fun withoutAConnectedTargetItDoesNotClaimSuccess() {
        val app = connectedApp(FakeTarget())
        app.disconnectBackups()                     // the screen still thinks Drive is connected; the app has no target
        compose.setContent { BackupEditor(app) }

        compose.onNodeWithText("Back up now").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("✗ Google Drive isn't connected").assertExists() }
    }

    @Test
    fun aFailedBackupShowsTheReason() {
        val target = FakeTarget().apply { failUpload = true }
        val app = connectedApp(target)
        compose.setContent { BackupEditor(app) }

        compose.onNodeWithText("Back up now").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("✗ Drive is full", substring = true).assertExists() }
    }

    @Test
    fun restoreWithNoBackupSaysNoneFound() {
        val app = connectedApp(FakeTarget())
        compose.setContent { BackupEditor(app) }

        compose.onNodeWithText("Restore…").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("No backup found in Google Drive yet.").assertExists() }
    }

    private fun exp(id: String, shop: String) =
        io.github.buildinprogresstech.expenses.core.Expense(id, java.time.LocalDate.of(2026, 11, 20), shop, "Other", 5.0, source = "app", hasReceipt = true)

    @Test
    fun replaceRestoresTheBackupAndDropsLaterExpenses() {
        val target = FakeTarget()
        val app = connectedApp(target)
        kotlinx.coroutines.runBlocking {
            app.expenses.addRead(exp("kept-1", "Backed Up Shop"))
            app.backups.backUp()
            app.expenses.addRead(exp("later-1", "Added After Backup"))
        }
        compose.setContent { BackupEditor(app) }

        compose.onNodeWithText("Restore…").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Restore this backup?").assertExists() }
        compose.onNodeWithText("Replace").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("✓ Restored 1 expenses").assertExists() }

        val shops = kotlinx.coroutines.runBlocking { app.expenses.data.first() }.expenses.map { it.merchant }
        assertEquals(listOf("Backed Up Shop"), shops)
    }

    @Test
    fun cancelLeavesThePhoneAlone() {
        val target = FakeTarget()
        val app = connectedApp(target)
        kotlinx.coroutines.runBlocking {
            app.expenses.addRead(exp("kept-1", "Backed Up Shop"))
            app.backups.backUp()
            app.expenses.addRead(exp("later-1", "Added After Backup"))
        }
        compose.setContent { BackupEditor(app) }

        compose.onNodeWithText("Restore…").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Restore this backup?").assertExists() }
        compose.onNodeWithText("Cancel").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Restore this backup?").assertDoesNotExist() }

        assertEquals(2, kotlinx.coroutines.runBlocking { app.expenses.data.first() }.expenses.size)
    }

    @Test
    fun disconnectForgetsDriveAndOffersToConnectAgain() {
        val app = connectedApp(FakeTarget())
        compose.setContent { BackupEditor(app) }

        compose.onNodeWithText("Disconnect").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Connect Google Drive").assertExists() }
        assertEquals(false, app.driveConnected)
    }

    @Test
    fun aBackupThatNeedsANewSignInOffersReconnect() {
        val target = FakeTarget().apply { signInNeeded = true }
        val app = connectedApp(target)
        compose.setContent { BackupEditor(app) }

        compose.onNodeWithText("Back up now").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Reconnect").assertExists() }
        compose.onNodeWithText("Google needs you to sign in again", substring = true).assertExists()
    }

    @Test
    fun aFirstRunRestoreBringsTheDataBackButLeavesSetupOpenForTheKey() {
        val target = FakeTarget()
        val other = androidx.room.Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        kotlinx.coroutines.runBlocking {
            val repo = ExpenseRepo(other)
            repo.addRead(exp("old-1", "Old Phone Shop"))
            repo.markSetUp()
            BackupRunner(repo, { target }).backUp()
        }
        other.close()
        val app = connectedApp(target, setUp = false)
        var restored = false
        compose.setContent { BackupEditor(app, firstRun = true, onRestored = { restored = true }) }

        compose.onNodeWithText("Restore…").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Restore this backup?").assertExists() }
        compose.onNodeWithText("Replace").performSemanticsAction(SemanticsActions.OnClick)
        eventually { assertEquals(true, restored) }

        assertEquals(listOf("Old Phone Shop"), kotlinx.coroutines.runBlocking { app.expenses.data.first() }.expenses.map { it.merchant })
        assertEquals(false, app.setUp.value == true)     // setup stays open until the Gemini key step is done
    }

    @Test
    fun aPickedFileReplacesAWaitingDriveRestore() {
        val target = FakeTarget()
        val app = connectedApp(target)
        kotlinx.coroutines.runBlocking {
            app.expenses.addRead(exp("kept-1", "Backed Up Shop"))
            app.backups.backUp()
        }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides pickerReturning(Uri.parse("content://test.backupfile/seed"))) {
                BackupEditor(app)
            }
        }

        compose.onNodeWithText("Restore…").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Restore this backup?").assertExists() }
        compose.onNodeWithTag("backup-restore-file").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Restore this file?").assertExists() }
        compose.onNodeWithText("12 expenses", substring = true).assertExists()
        compose.onNodeWithText("Replace").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("✓ Restored 12 expenses from ${TestBackupProvider.NAME}").assertExists() }
    }

    @Test
    fun aDriveRestoreReplacesAWaitingFile() {
        val target = FakeTarget()
        val app = connectedApp(target)
        kotlinx.coroutines.runBlocking {
            app.expenses.addRead(exp("kept-1", "Backed Up Shop"))
            app.backups.backUp()
        }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides pickerReturning(Uri.parse("content://test.backupfile/seed"))) {
                BackupEditor(app)
            }
        }

        compose.onNodeWithTag("backup-restore-file").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Restore this file?").assertExists() }
        compose.onNodeWithText("Restore…").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("Restore this backup?").assertExists() }
        compose.onNodeWithText("Replace").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("✓ Restored 1 expenses").assertExists() }

        val shops = kotlinx.coroutines.runBlocking { app.expenses.data.first() }.expenses.map { it.merchant }
        assertEquals(listOf("Backed Up Shop"), shops)
    }
}
