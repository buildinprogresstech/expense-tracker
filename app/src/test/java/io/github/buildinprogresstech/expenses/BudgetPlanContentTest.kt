package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.GroupEdit
import io.github.buildinprogresstech.expenses.core.StarterCategory
import io.github.buildinprogresstech.expenses.core.categoryGroups
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Budget plan page without the app: callbacks, tags, dialogs and summary lines. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BudgetPlanContentTest {
    @get:Rule val compose = createComposeRule()

    private val groups = listOf("Needs", "Wants", "Savings")
    private val categories = listOf("Groceries", "Dining", "Insurance", "Other")

    private fun baseState(
        plans: Map<String, BudgetPlan> = emptyMap(),
        income: Double? = null,
        groups: List<String> = this.groups,
        categories: List<String> = this.categories,
        starters: List<StarterCategory> = emptyList(),
    ) = BudgetPlanState(
        categories = categories,
        groups = groups,
        categoryGroups = categoryGroups(categories, emptyMap(), groups),
        plans = plans,
        income = income,
        currency = "CAD",
        starters = starters,
    )

    private fun show(state: BudgetPlanState, actions: BudgetPlanActions = BudgetPlanActions()) {
        compose.setContent { Box(Modifier.height(3000.dp)) { BudgetPlanContent(state, actions) } }
    }

    private fun clickText(text: String) = compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)

    @Test
    fun saveBudgetsIsDisabledUntilAnAmountChanges() {
        show(baseState())
        compose.onNodeWithText("Save budgets").assertIsNotEnabled()
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithText("Save budgets").assertIsEnabled()
    }

    @Test
    fun periodToggleWithoutAmountChangeIsOnlyAChangeWhenItDiffersFromSaved() {
        show(baseState(plans = mapOf("Groceries" to BudgetPlan(300.0))))
        compose.onNodeWithTag("period-Groceries-yearly").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Save budgets").assertIsEnabled()
        compose.onNodeWithTag("period-Groceries-monthly").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Save budgets").assertIsNotEnabled()
    }

    @Test
    fun typingGroceries400SavesOnlyThatFieldAndNoPeriods() {
        var got: Pair<Map<String, String>, Map<String, BudgetPeriod>>? = null
        show(baseState(), BudgetPlanActions(onSaveBudgets = { t, p -> got = t to p }))
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithText("Save budgets").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(mapOf("Groceries" to "400") to emptyMap<String, BudgetPeriod>(), got)
    }

    @Test
    fun yearlyInsuranceShowsMonthlyEquivalentAndSavesAmountAndPeriod() {
        var got: Pair<Map<String, String>, Map<String, BudgetPeriod>>? = null
        show(baseState(), BudgetPlanActions(onSaveBudgets = { t, p -> got = t to p }))
        compose.onNodeWithTag("period-Insurance-yearly").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("budget-Insurance").performTextInput("2400")
        compose.onNodeWithText("≈ $200.00 a month").assertExists()
        compose.onNodeWithText("Save budgets").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(
            mapOf("Insurance" to "2400") to mapOf("Insurance" to BudgetPeriod.YEARLY),
            got,
        )
    }

    @Test
    fun removeDialogMovesCategoriesToFirstOtherGroupByDefault() {
        val edits = mutableListOf<GroupEdit>()
        show(baseState(), BudgetPlanActions(onGroupEdit = { edits += it }))
        compose.onNodeWithTag("group-menu-Wants").performSemanticsAction(SemanticsActions.OnClick)
        clickText("Remove")
        compose.onNodeWithText("Remove Wants?").assertExists()
        compose.onNodeWithText("Its 2 categories move to:").assertExists()
        clickText("Remove")
        assertEquals(listOf(GroupEdit.Remove("Wants", "Needs")), edits)
    }

    @Test
    fun removeMenuItemIsDisabledWhenOnlyOneGroupIsLeft() {
        show(baseState(groups = listOf("Needs")))
        compose.onNodeWithTag("group-menu-Needs").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Remove").assertIsNotEnabled()
    }

    @Test
    fun belowTargetShowsTheFivePercentHint() {
        show(baseState(plans = mapOf("Groceries" to BudgetPlan(880.0)), income = 900.0))
        compose.onNodeWithText("Aim to keep at least 5% for saving.").assertExists()
        compose.onNodeWithText("Left to save $20.00 (2%)").assertExists()
    }

    @Test
    fun noIncomeShowsTheIncomePrompt() {
        show(baseState(plans = mapOf("Groceries" to BudgetPlan(880.0)), income = null))
        compose.onNodeWithText("Add your income to see what's left to save.").assertExists()
    }

    @Test
    fun overIncomeShowsTheOverWarning() {
        show(baseState(plans = mapOf("Groceries" to BudgetPlan(4120.0)), income = 4000.0))
        compose.onNodeWithText("Planned $120.00 more than your income.").assertExists()
    }

    @Test
    fun tickingAStarterEnablesAddSelectedAndPassesIt() {
        var got: List<String>? = null
        val starters = listOf(
            StarterCategory("Housing", "🏠", "Needs", "Rent and housing"),
            StarterCategory("Pets", "🐾", "Needs", "Food and vet"),
        )
        show(baseState(starters = starters), BudgetPlanActions(onAddStarters = { got = it }))
        compose.onNodeWithText("Add selected (0)").assertIsNotEnabled()
        compose.onNodeWithText("🏠 Housing · Needs").performScrollTo().performClick()
        compose.onNodeWithText("Add selected (1)").assertIsEnabled()
        clickText("Add selected (1)")
        assertEquals(listOf("Housing"), got)
    }
}
