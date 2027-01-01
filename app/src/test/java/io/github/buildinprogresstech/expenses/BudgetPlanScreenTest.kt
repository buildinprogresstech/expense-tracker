package io.github.buildinprogresstech.expenses

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

/** The Budget plan page driven through the real app. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BudgetPlanScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun app(): ExpenseApp = ApplicationProvider.getApplicationContext<ExpenseApp>().also { runBlocking { it.finishSetup() } }

    private fun data(app: ExpenseApp) = runBlocking { app.expenses.data.first() }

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
        compose.setContent { ExpenseTheme { BudgetPlanScreen(app) } }

        compose.onNodeWithText("Save budgets").assertIsNotEnabled()
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithText("Save budgets").assertIsEnabled()
        save()

        eventually { compose.onNodeWithText("✓ Saved").assertExists() }
        assertEquals(mapOf("Groceries" to 400.0), data(app).budgets)
        eventually { compose.onNodeWithText("Save budgets").assertIsNotEnabled() }
        compose.onNodeWithText("Total: $400.00 a month").assertExists()
    }

    @Test
    fun aRefusedAmountShowsTheReasonAndSavesNothing() {
        val app = app()
        compose.setContent { ExpenseTheme { BudgetPlanScreen(app) } }

        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithTag("budget-Dining").performTextInput("abc")
        save()

        eventually { compose.onNodeWithText("⚠ Dining: not a number").assertExists() }
        assertEquals(emptyMap<String, Double>(), data(app).budgets)
    }

    @Test
    fun splitUtilitiesLineAmountSavedShowsTotalAndNoOtherBudgets() {
        val app = app()
        compose.setContent { ExpenseTheme { BudgetPlanScreen(app) } }

        compose.onNodeWithTag("split-Utilities").performSemanticsAction(SemanticsActions.OnClick)
        eventually { compose.onNodeWithText("✓ Split Utilities into lines").assertExists() }
        eventually { compose.onNodeWithTag("line-Utilities-0").assertExists() }

        compose.onNodeWithTag("line-Utilities-0").performTextInput("120")
        compose.onNodeWithText("Save budgets").assertIsEnabled()
        save()

        eventually { compose.onNodeWithText("✓ Saved").assertExists() }
        assertEquals(mapOf("Utilities" to 120.0), data(app).budgets)
        eventually { compose.onNodeWithText("Total: $120.00 a month").assertExists() }
    }

    @Test
    fun incomeIsSaved() {
        val app = app()
        compose.setContent { ExpenseTheme { BudgetPlanScreen(app) } }

        compose.onNodeWithTag("income").performTextInput("5200")
        compose.onNodeWithText("Save income").assertIsEnabled()
        compose.onNodeWithText("Save income").performSemanticsAction(SemanticsActions.OnClick)

        eventually { compose.onNodeWithText("✓ Saved").assertExists() }
        assertEquals(5200.0, data(app).income)
        eventually { compose.onNodeWithText("Income $5,200.00").assertExists() }
    }

    @Test
    fun thresholdIsSavedFromThePlanner() {
        val app = app()
        compose.setContent { ExpenseTheme { BudgetPlanScreen(app) } }

        compose.onNodeWithTag("review-threshold").performScrollTo().performClick()
        compose.onNodeWithTag("review-threshold-off").performClick()

        eventually { assertEquals(null, data(app).reviewThreshold) }
    }
}
