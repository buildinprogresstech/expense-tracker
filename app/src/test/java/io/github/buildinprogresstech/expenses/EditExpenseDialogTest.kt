package io.github.buildinprogresstech.expenses

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.SaveRequest
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The editor's host: what Save, Back and Delete do around the stateless content. Saving and deleting are faked. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class EditExpenseDialogTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<ExpenseApp>()
    private val row = Expense(
        LocalDate.of(2026, 11, 26), "Corner Cafe", "Dining", 14.75, "CAD", "Card", "Latte", "manual-test-row-1", "manual", false,
    )
    private val done = mutableListOf<String?>()
    private val saved = mutableListOf<SaveRequest>()
    private val deleted = mutableListOf<String>()

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun show(save: suspend (SaveRequest) -> String = { saved += it; "Saved" }) = compose.setContent {
        EditExpenseDialog(app, row, { done += it }, saveRow = save, deleteRow = { deleted += it; "Deleted" })
    }

    @Test
    fun savingSendsTheTypedFormAndCloses() {
        show()
        compose.onNodeWithText("Corner Cafe").performTextReplacement("Corner Bakery")
        compose.onNodeWithText("Save").tap()
        compose.waitForIdle()

        assertEquals(listOf("Corner Bakery"), saved.map { it.merchant })
        assertEquals("manual-test-row-1", saved.single().fileId)
        assertEquals(listOf<String?>("Saved"), done)
    }

    @Test
    fun aFormProblemIsShownAndNothingIsSaved() {
        show()
        compose.onNodeWithText("14.75").performTextReplacement("")
        compose.onNodeWithText("Save").tap()

        compose.onNodeWithText("Enter the amount, e.g. 45.20").assertIsDisplayed()
        assertTrue(saved.isEmpty())
        assertTrue(done.isEmpty())
    }

    @Test
    fun aFailedSaveShowsWhyAndSaveWorksAgain() {
        show(save = { throw IllegalStateException("The database is busy") })
        compose.onNodeWithText("Save").tap()

        compose.onNodeWithText("The database is busy").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsEnabled()
        assertTrue(done.isEmpty())
    }

    @Test
    fun backDoesNothingWhileSavingAndClosesOtherwise() {
        val gate = CompletableDeferred<String>()
        show(save = { gate.await() })
        compose.onNodeWithText("Save").tap()
        compose.onNodeWithText("Saving…").assertIsDisplayed()

        Espresso.pressBackUnconditionally()
        compose.waitForIdle()
        assertTrue(done.isEmpty())

        gate.complete("Saved")
        compose.waitForIdle()
        assertEquals(listOf<String?>("Saved"), done)
    }

    @Test
    fun backClosesWithoutSaving() {
        show()
        Espresso.pressBackUnconditionally()
        compose.waitForIdle()

        assertEquals(listOf<String?>(null), done)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun deleteAsksFirst() {
        show()
        compose.onNodeWithText("🗑  Delete expense").performScrollTo().tap()
        compose.onNodeWithText("Delete this expense?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").tap()
        compose.waitForIdle()
        assertTrue(deleted.isEmpty())

        compose.onNodeWithText("🗑  Delete expense").performScrollTo().tap()
        compose.onNodeWithText("Delete").tap()
        compose.waitForIdle()
        assertEquals(listOf("manual-test-row-1"), deleted)
        assertEquals(listOf<String?>("Deleted"), done)
    }

    @Test
    fun aTypedEditSurvivesTheActivityBeingRecreated() {
        val restore = StateRestorationTester(compose)
        restore.setContent { EditExpenseDialog(app, row, { done += it }, saveRow = { saved += it; "Saved" }) }
        compose.onNodeWithText("Corner Cafe").performTextReplacement("Corner Bakery")

        restore.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Corner Bakery").assertIsDisplayed()
        compose.onNodeWithText("Save").tap()
        compose.waitForIdle()
        assertEquals(listOf("Corner Bakery"), saved.map { it.merchant })
    }
}
