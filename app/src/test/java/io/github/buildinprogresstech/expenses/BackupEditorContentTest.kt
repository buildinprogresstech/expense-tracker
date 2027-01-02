package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.BackupSummary
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the Backups section shows for each state, and which callback each button fires. No app, no Drive. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BackupEditorContentTest {
    @get:Rule val compose = createComposeRule()

    private val fired = mutableListOf<String>()
    private val actions = BackupActions(
        onConnect = { fired += "connect" }, onReconnect = { fired += "reconnect" }, onBackUp = { fired += "backUp" },
        onRestore = { fired += "restore" }, onDisconnect = { fired += "disconnect" },
        onSaveFile = { fired += "saveFile" }, onRestoreFile = { fired += "restoreFile" },
        onReplace = { fired += "replace" }, onCancelRestore = { fired += "cancel" },
    )

    /** Clicks by the semantics action: at the test window's size, a tap at a button's position can land on a neighbour. */
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun show(ui: BackupUi) = compose.setContent { Column { BackupEditorContent(ui, actions) } }

    @Test
    fun notConnectedOffersOnlyConnect() {
        show(BackupUi(connected = false))

        compose.onNodeWithText("Connect Google Drive").assertIsEnabled().tap()
        compose.onNodeWithText("Back up now").assertDoesNotExist()
        assertEquals(listOf("connect"), fired)
    }

    @Test
    fun connectedShowsTheLastBackupAndTheThreeActions() {
        show(BackupUi(connected = true, last = "Last backup: Nov 20, 2026 09:00"))

        compose.onNodeWithText("Last backup: Nov 20, 2026 09:00").assertIsDisplayed()
        compose.onNodeWithText("Back up now").tap()
        compose.onNodeWithText("Restore…").tap()
        compose.onNodeWithText("Disconnect").tap()
        assertEquals(listOf("backUp", "restore", "disconnect"), fired)
    }

    @Test
    fun whileBusyEveryButtonIsOff() {
        show(BackupUi(connected = true, busy = true, status = "Backing up…"))

        compose.onNodeWithText("Backing up…").assertIsDisplayed()
        compose.onNodeWithText("Back up now").assertIsNotEnabled()
        compose.onNodeWithText("Restore…").assertIsNotEnabled()
        compose.onNodeWithText("Disconnect").assertIsNotEnabled()
    }

    @Test
    fun aSignInProblemReplacesTheLastBackupWithReconnect() {
        show(BackupUi(connected = true, signInNeeded = true, last = "Last backup: Nov 20, 2026 09:00"))

        compose.onNodeWithText("Google needs you to sign in again", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Last backup: Nov 20, 2026 09:00").assertDoesNotExist()
        compose.onNodeWithText("Reconnect").tap()
        assertEquals(listOf("reconnect"), fired)
    }

    @Test
    fun theRestoreQuestionNamesTheBackupAndOffersReplaceOrCancel() {
        val summary = BackupSummary(Instant.parse("2026-11-20T14:00:00Z"), 12, LocalDate.of(2026, 11, 18), LocalDate.of(2026, 3, 2))
        show(BackupUi(connected = true, restore = summary))

        compose.onNodeWithText("Restore this backup?").assertIsDisplayed()
        compose.onNodeWithText("12 expenses, 2026-03-02 to 2026-11-18", substring = true).assertExists()
        compose.onNodeWithText("Cancel").tap()
        compose.onNodeWithText("Replace").tap()
        assertEquals(listOf("cancel", "replace"), fired)
    }

    @Test
    fun noQuestionIsAskedWithoutAPendingRestore() {
        show(BackupUi(connected = true))

        compose.onNodeWithText("Restore this backup?").assertDoesNotExist()
    }

    @Test
    fun notConnectedShowsDriveAndFileSectionsAndTheFileButtonsFireTheirCallbacks() {
        show(BackupUi(connected = false))

        compose.onNodeWithText("Google Drive").assertIsDisplayed()
        compose.onNodeWithText("Backup file").assertExists()
        compose.onNodeWithTag("backup-save-file").tap()
        compose.onNodeWithTag("backup-restore-file").tap()
        assertEquals(listOf("saveFile", "restoreFile"), fired)
    }

    @Test
    fun whileBusyBothFileButtonsAreOff() {
        show(BackupUi(connected = false, busy = true))

        compose.onNodeWithTag("backup-save-file").assertIsNotEnabled()
        compose.onNodeWithTag("backup-restore-file").assertIsNotEnabled()
    }

    @Test
    fun afterAFileWasSavedTheUnencryptedWarningShows() {
        show(BackupUi(connected = false, fileSaved = true))
        compose.onNodeWithText("This file isn't encrypted: keep it somewhere private.").assertExists()
    }

    @Test
    fun withoutASavedFileTheUnencryptedWarningDoesNotShow() {
        show(BackupUi(connected = false, fileSaved = false))
        compose.onNodeWithText("This file isn't encrypted: keep it somewhere private.").assertDoesNotExist()
    }

    @Test
    fun theFileRestoreQuestionNamesTheFile() {
        val summary = BackupSummary(Instant.parse("2026-11-20T14:00:00Z"), 12, LocalDate.of(2026, 11, 18), LocalDate.of(2026, 3, 2))
        show(BackupUi(connected = false, restore = summary, restoreFile = "sumslip-backup-2026-12-01.json.gz"))

        compose.onNodeWithText("Restore this file?").assertIsDisplayed()
        compose.onNodeWithText("Restore this backup?").assertDoesNotExist()
        compose.onNodeWithText("sumslip-backup-2026-12-01.json.gz", substring = true).assertExists()
    }

    @Test
    fun firstRunOffersFileRestoreButNoFileSaveOrFileSection() {
        show(BackupUi(connected = false, firstRun = true))

        compose.onNodeWithText("Restore from a file…").assertExists()
        compose.onNodeWithTag("backup-restore-file").assertExists()
        compose.onNodeWithText("Save to a file…").assertDoesNotExist()
        compose.onNodeWithTag("backup-save-file").assertDoesNotExist()
        compose.onNodeWithText("Backup file").assertDoesNotExist()
    }
}
