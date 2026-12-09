package io.github.buildinprogresstech.expenses

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
        onReplace = { fired += "replace" }, onCancelRestore = { fired += "cancel" },
    )

    /** Clicks by the semantics action: at the test window's size, a tap at a button's position can land on a neighbour. */
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun show(ui: BackupUi) = compose.setContent { BackupEditorContent(ui, actions) }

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
}
