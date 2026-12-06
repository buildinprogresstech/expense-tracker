package io.github.buildinprogresstech.expenses

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Budgets section of Settings, driven through the real screen. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BudgetEditorTest {
    @get:Rule val compose = createComposeRule()

    private fun app(): ExpenseApp = ApplicationProvider.getApplicationContext<ExpenseApp>().also { runBlocking { it.finishSetup() } }

    private fun budgets(app: ExpenseApp) = runBlocking { app.expenses.data.first().budgets }

    /** The work runs on real IO threads, so wait in real time, letting the screen redraw between looks. */
    private fun eventually(check: () -> Unit) {
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            compose.waitForIdle()
            if (runCatching(check).isSuccess) return
            if (System.currentTimeMillis() > end) throw AssertionError("Timed out waiting for the screen")
            Thread.sleep(50)
        }
    }

    private fun save() = compose.onNodeWithText("Save budgets").performSemanticsAction(SemanticsActions.OnClick)

    @Test
    fun anAmountIsTypedAndSaved() {
        val app = app()
        compose.setContent { BudgetEditor(app) }

        compose.onNodeWithText("Save budgets").assertIsNotEnabled()
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithText("Save budgets").assertIsEnabled()
        save()

        eventually { compose.onNodeWithText("✓ Saved").assertExists() }
        assertEquals(mapOf("Groceries" to 400.0), budgets(app))
        eventually { compose.onNodeWithText("Save budgets").assertIsNotEnabled() }
        compose.onNodeWithText("Total: $400.00 a month").assertExists()
    }

    @Test
    fun aRefusedAmountShowsTheReasonAndSavesNothing() {
        val app = app()
        compose.setContent { BudgetEditor(app) }

        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithTag("budget-Dining").performTextInput("abc")
        save()

        eventually { compose.onNodeWithText("⚠ Dining: not a number").assertExists() }
        assertEquals(emptyMap<String, Double>(), budgets(app))
    }
}
