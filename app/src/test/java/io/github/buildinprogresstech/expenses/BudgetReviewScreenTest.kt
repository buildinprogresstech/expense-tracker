package io.github.buildinprogresstech.expenses

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.LineEdit
import io.github.buildinprogresstech.expenses.core.LineKind
import io.github.buildinprogresstech.expenses.core.REVIEW_MONTHS
import io.github.buildinprogresstech.expenses.core.fullMonthsBefore
import io.github.buildinprogresstech.expenses.core.linesOf
import io.github.buildinprogresstech.expenses.core.Expense as CoreExpense
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Budget review cards on the real Budget plan screen backed by the app. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BudgetReviewScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun app(): ExpenseApp = ApplicationProvider.getApplicationContext<ExpenseApp>()

    @Before
    fun setUp() = runBlocking {
        val app = app()
        app.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().clear().commit()
        app.loadReviewPhone()
        app.finishSetup()
        app.saveReviewThreshold(15)
    }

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

    private fun hasText(text: String) =
        runCatching { compose.onNodeWithText(text, substring = true).fetchSemanticsNode(); true }.getOrDefault(false)

    private fun hasTag(tag: String) =
        runCatching { compose.onNodeWithTag(tag).fetchSemanticsNode(); true }.getOrDefault(false)

    private fun missingTag(tag: String): Boolean =
        runCatching { compose.onNodeWithTag(tag).fetchSemanticsNode(); false }.getOrDefault(true)

    private fun seedOverBudgetDining(app: ExpenseApp, plainDiningBudget: Boolean = true) = runBlocking {
        val months = fullMonthsBefore(LocalDate.now(), REVIEW_MONTHS)
        val dining = listOf(640.0, 655.0, 612.0)
        val transport = listOf(92.0, 98.0, 95.0)
        months.forEachIndexed { i, month ->
            app.expenses.addRead(CoreExpense("review-dining-$i", month.atDay(10), "Corner Bistro", "Dining", dining[i], source = "app"))
            app.expenses.addRead(CoreExpense("review-transport-$i", month.atDay(12), "City Bus", "Transport", transport[i], source = "app"))
        }
        app.expenses.addRead(
            CoreExpense("review-older", months.first().atDay(1).minusDays(5), "Corner Market", "Groceries", 40.0, source = "app"),
        )
        val budgets = if (plainDiningBudget) mapOf("Dining" to "500", "Transport" to "200") else mapOf("Transport" to "200")
        app.saveBudgetPlans(budgets, emptyMap())
        Unit
    }

    @Test
    fun setOnLinedDiningWritesAdjustmentLineAndSuggestedBudget() {
        val app = app()
        seedOverBudgetDining(app, plainDiningBudget = false)
        runBlocking {
            app.editLines(LineEdit.Split("Dining", listOf("d-rest", "d-take", "d-coffee")))
            // Restaurants 500, Takeout 0, Coffee 0 -> Dining's derived budget is $500.00 a month.
            app.saveBudgetPlans(emptyMap(), emptyMap(), mapOf("d-rest" to "500"), emptyMap())
        }
        assertEquals(500.0, data(app).budgets["Dining"] ?: 0.0, 0.0)

        compose.setContent { ExpenseTheme { BudgetPlanScreen(app, onBack = {}) } }

        compose.waitUntil(10_000) { hasTag("review-set-Dining") }
        compose.onNodeWithTag("review-set-Dining").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) { hasText("✓ Dining set to $640.00") }

        eventually {
            val d = data(app)
            // 640.0 is the suggestion shown on the card ("✓ Dining set to $640.00"); Restaurants 500 + Adjustment 140 = 640.
            assertEquals(640.0, d.budgets["Dining"] ?: 0.0, 0.0)
            val adjustment = linesOf("Dining", d.budgetLines).single { it.kind == LineKind.ADJUSTMENT }
            assertEquals(140.0, adjustment.amount, 0.0)
        }
    }

    @Test
    fun setRaisesDiningToSuggestionAndLowersTransport() {
        val app = app()
        seedOverBudgetDining(app)
        compose.setContent { ExpenseTheme { BudgetPlanScreen(app, onBack = {}) } }

        compose.waitUntil(10_000) { hasText("Raising it to") && hasTag("review-set-Dining") }
        compose.onNodeWithTag("review-set-Dining").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) { hasText("✓ Dining set to $640.00") }

        eventually {
            assertEquals(640.0, data(app).budgets["Dining"])
            assertEquals(100.0, data(app).budgets["Transport"])
        }
    }

    @Test
    fun keepHidesTheCardAndRecordsItOnThePhone() {
        val app = app()
        seedOverBudgetDining(app)
        compose.setContent { ExpenseTheme { BudgetPlanScreen(app, onBack = {}) } }

        compose.waitUntil(10_000) { hasTag("review-keep-Dining") }
        compose.onNodeWithTag("review-keep-Dining").performSemanticsAction(SemanticsActions.OnClick)

        compose.waitUntil(10_000) { missingTag("review-keep-Dining") }
        assertTrue(app.reviewPhone.value.hidden.containsKey("dining"))
    }

    @Test
    fun turningTheThresholdOffRemovesTheCards() {
        val app = app()
        seedOverBudgetDining(app)
        compose.setContent { ExpenseTheme { BudgetPlanScreen(app, onBack = {}) } }

        compose.waitUntil(10_000) { hasTag("review-set-Dining") }
        runBlocking { app.saveReviewThreshold(null) }

        compose.waitUntil(10_000) { missingTag("review-set-Dining") }
    }
}
