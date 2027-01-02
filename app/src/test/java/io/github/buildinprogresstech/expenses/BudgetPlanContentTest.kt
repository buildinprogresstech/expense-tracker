package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.ADJUSTMENT_NAME
import io.github.buildinprogresstech.expenses.core.BudgetLine
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.GroupEdit
import io.github.buildinprogresstech.expenses.core.LineEdit
import io.github.buildinprogresstech.expenses.core.LineKind
import io.github.buildinprogresstech.expenses.core.OverBudget
import io.github.buildinprogresstech.expenses.core.ReviewChoice
import io.github.buildinprogresstech.expenses.core.ReviewItem
import io.github.buildinprogresstech.expenses.core.Slack
import io.github.buildinprogresstech.expenses.core.StarterCategory
import io.github.buildinprogresstech.expenses.core.categoryGroups
import io.github.buildinprogresstech.expenses.core.defaultCategoryEmoji
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.YearMonth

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
    fun typedDraftsSurviveStateRestoration() {
        val restore = StateRestorationTester(compose)
        restore.setContent {
            Box(Modifier.height(3000.dp)) { BudgetPlanContent(baseState(), BudgetPlanActions()) }
        }
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithTag("income").performTextInput("5000")

        restore.emulateSavedInstanceStateRestore()

        compose.onNodeWithTag("budget-Groceries").assertTextEquals("400")
        val incomeText = compose.onNodeWithTag("income").fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("5000", incomeText)
        compose.onNodeWithText("Save budgets").assertIsEnabled()
    }

    @Test
    fun thresholdCardPicksAThreshold() {
        var picked: Int? = null
        show(baseState(), BudgetPlanActions(onPickThreshold = { picked = it }))

        compose.onNodeWithTag("review-threshold").performScrollTo().performClick()
        compose.onNodeWithTag("review-threshold-25").performClick()

        assertEquals(25, picked)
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
        show(baseState(), BudgetPlanActions(onSaveBudgets = { t, p, _, _ -> got = t to p }))
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithText("Save budgets").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(mapOf("Groceries" to "400") to emptyMap<String, BudgetPeriod>(), got)
    }

    @Test
    fun yearlyInsuranceShowsMonthlyEquivalentAndSavesAmountAndPeriod() {
        var got: Pair<Map<String, String>, Map<String, BudgetPeriod>>? = null
        show(baseState(), BudgetPlanActions(onSaveBudgets = { t, p, _, _ -> got = t to p }))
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

    private val reviewCategories = listOf("Groceries", "Dining", "Transport", "Savings", "Other")

    private fun reviewItem(): ReviewItem {
        val slack = Slack("Transport", 200.0, 95.0, 100.0)
        return ReviewItem(
            over = OverBudget(
                "Dining",
                BudgetPlan(500.0),
                listOf(YearMonth.of(2026, 9), YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
                listOf(640.0, 655.0, 612.0),
                typical = 640.0,
                suggested = 640.0,
            ),
            slacks = listOf(slack),
            savings = emptyList(),
            preselected = ReviewChoice.FromCategory(slack),
        )
    }

    @Test
    fun lastMonthHintShowsSpentInMonthLabel() {
        val state = baseState(plans = mapOf("Groceries" to BudgetPlan(400.0)), categories = reviewCategories)
            .copy(lastMonth = mapOf("Groceries" to 395.0), lastMonthLabel = "Nov")
        show(state)
        compose.onNodeWithText("spent $395.00 in Nov").performScrollTo().assertExists()
    }

    @Test
    fun paceLineIsShownWithIncomeAndPaceOverrun() {
        val plans = mapOf("Groceries" to BudgetPlan(300.0), "Dining" to BudgetPlan(500.0), "Transport" to BudgetPlan(200.0))
        val state = baseState(plans = plans, income = 3000.0, categories = reviewCategories)
            .copy(paceOverrun = 40.0, paceLabel = "Sep–Nov")
        show(state)
        compose.onNodeWithText("At Sep–Nov spending: $1,960.00 left (65%)").performScrollTo().assertExists()
    }

    @Test
    fun paceLineIsHiddenWithoutIncome() {
        val plans = mapOf("Groceries" to BudgetPlan(300.0), "Dining" to BudgetPlan(500.0), "Transport" to BudgetPlan(200.0))
        val state = baseState(plans = plans, income = null, categories = reviewCategories)
            .copy(paceOverrun = 40.0, paceLabel = "Sep–Nov")
        show(state)
        compose.onNodeWithText("Total planned $1,000.00 a month").performScrollTo().assertExists()
        compose.onNodeWithText("At Sep–Nov spending:", substring = true).assertDoesNotExist()
    }

    @Test
    fun reviewSetPassesItemAndItsChanges() {
        val item = reviewItem()
        var gotItem: ReviewItem? = null
        var gotChanges: Map<String, Double>? = null
        val plans = mapOf("Dining" to BudgetPlan(500.0), "Transport" to BudgetPlan(200.0))
        val state = baseState(plans = plans, income = 3000.0, categories = reviewCategories)
            .copy(review = listOf(item), reviewMonthLabels = listOf("Sep", "Oct", "Nov"))
        show(state, BudgetPlanActions(onReviewSet = { i, c -> gotItem = i; gotChanges = c }))

        compose.onNodeWithTag("review-set-Dining").performScrollTo().performClick()

        assertEquals(item, gotItem)
        assertEquals(mapOf("Dining" to 640.0, "Transport" to 100.0), gotChanges)
    }

    private fun utilityLines() = listOf(
        BudgetLine("u-0", "Utilities", "Hydro", 120.0, BudgetPeriod.MONTHLY, LineKind.LINE, 0),
        BudgetLine("u-1", "Utilities", "Heating", 90.0, BudgetPeriod.MONTHLY, LineKind.LINE, 1),
    )

    @Test
    fun plainCategoryShowsSplitIntoLinesAndTappingCallsSplitWithFiveIds() {
        val edits = mutableListOf<LineEdit>()
        show(baseState(categories = listOf("Utilities", "Other")), BudgetPlanActions(onLineEdit = { edits += it }))

        compose.onNodeWithTag("split-Utilities").assertTextEquals("Split into lines")
        compose.onNodeWithTag("split-Utilities").performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)

        val split = edits.single() as LineEdit.Split
        assertEquals("Utilities", split.category)
        assertEquals(5, split.ids.size)
        assertEquals(5, split.ids.toSet().size)
    }

    @Test
    fun linedCategoryShowsTotalAsTextAndNoPlainBudgetField() {
        val state = baseState(plans = mapOf("Utilities" to BudgetPlan(210.0)), categories = listOf("Utilities", "Other"))
            .copy(lines = utilityLines())
        show(state)

        // The group header also shows the group total; the category row shows the same derived total text.
        assertTrue(compose.onAllNodesWithText("$210.00 a month").fetchSemanticsNodes().size >= 2)
        compose.onNodeWithTag("budget-Utilities").assertDoesNotExist()
    }

    @Test
    fun typingIntoLineFieldEnablesSaveWhichPassesLineTypedKeyedByLineId() {
        var plainTyped: Map<String, String>? = null
        var plainPeriods: Map<String, BudgetPeriod>? = null
        var lineTyped: Map<String, String>? = null
        var linePeriods: Map<String, BudgetPeriod>? = null
        val state = baseState(categories = listOf("Utilities", "Other")).copy(lines = utilityLines())
        show(
            state,
            BudgetPlanActions(onSaveBudgets = { t, p, lt, lp ->
                plainTyped = t; plainPeriods = p; lineTyped = lt; linePeriods = lp
            }),
        )

        compose.onNodeWithText("Save budgets").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("line-Utilities-0").performTextReplacement("150")
        compose.onNodeWithText("Save budgets").assertIsEnabled()
        compose.onNodeWithText("Save budgets").performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(emptyMap<String, String>(), plainTyped)
        assertEquals(emptyMap<String, BudgetPeriod>(), plainPeriods)
        assertEquals(mapOf("u-0" to "150"), lineTyped)
        assertEquals(emptyMap<String, BudgetPeriod>(), linePeriods)
    }

    @Test
    fun stalePlainAmountAfterSplitIsIgnoredBySave() {
        var state by mutableStateOf(
            baseState(plans = mapOf("Groceries" to BudgetPlan(400.0)), categories = listOf("Groceries", "Other")),
        )
        var saved: Pair<Map<String, String>, Map<String, String>>? = null
        compose.setContent {
            Box(Modifier.height(3000.dp)) {
                BudgetPlanContent(
                    state,
                    BudgetPlanActions(onSaveBudgets = { t, _, lt, _ -> saved = t to lt }),
                )
            }
        }

        compose.onNodeWithTag("budget-Groceries").performTextInput("450")
        compose.onNodeWithText("Save budgets").performScrollTo().assertIsEnabled()

        // As if Split ran: lines arrive without a save (same state.saves), so `typed` survives.
        state = state.copy(lines = groceryLines())
        compose.onNodeWithText("Save budgets").assertIsNotEnabled()

        compose.onNodeWithTag("line-Groceries-0").performTextReplacement("150")
        compose.onNodeWithText("Save budgets").assertIsEnabled()
        compose.onNodeWithText("Save budgets").performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(emptyMap<String, String>() to mapOf("g-0" to "150"), saved)
    }

    private fun groceryLines() = listOf(
        BudgetLine("g-0", "Groceries", "Food", 200.0, BudgetPeriod.MONTHLY, LineKind.LINE, 0),
        BudgetLine("g-1", "Groceries", "Household", 150.0, BudgetPeriod.MONTHLY, LineKind.LINE, 1),
    )

    @Test
    fun yearlyLineShowsItsMonthlyEquivalent() {
        val lines = listOf(
            BudgetLine("t-0", "Travel", "Big trip", 3200.0, BudgetPeriod.YEARLY, LineKind.LINE, 0),
            BudgetLine("t-1", "Travel", "Weekend trips", 80.0, BudgetPeriod.MONTHLY, LineKind.LINE, 1),
        )
        show(baseState(categories = listOf("Travel", "Other")).copy(lines = lines))

        compose.onNodeWithText("≈ $266.67 a month").assertExists()
    }

    @Test
    fun adjustmentRowCrossCallsRemoveAdjustment() {
        val lines = utilityLines() + BudgetLine(
            "adj-1", "Utilities", ADJUSTMENT_NAME, -20.0, BudgetPeriod.MONTHLY, LineKind.ADJUSTMENT, 2,
        )
        val edits = mutableListOf<LineEdit>()
        show(
            baseState(categories = listOf("Utilities", "Other")).copy(lines = lines),
            BudgetPlanActions(onLineEdit = { edits += it }),
        )

        compose.onNodeWithText("Adjustment · from the review").performScrollTo().assertExists()
        compose.onNodeWithTag("remove-adjustment-Utilities").performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf(LineEdit.RemoveAdjustment("Utilities")), edits)
    }

    @Test
    fun addLineDialogNeedsNameAndThenCallsAdd() {
        val edits = mutableListOf<LineEdit>()
        show(
            baseState(categories = listOf("Utilities", "Other")).copy(lines = utilityLines()),
            BudgetPlanActions(onLineEdit = { edits += it }),
        )

        compose.onNodeWithTag("add-line-Utilities").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Add a line to Utilities").assertExists()
        compose.onNodeWithText("Add").assertIsNotEnabled()
        compose.onNodeWithTag("new-line-name").performTextInput("Internet backup")
        compose.onNodeWithTag("new-line-amount").performTextInput("25")
        compose.onNodeWithText("Add").assertIsEnabled()
        clickText("Add")

        val add = edits.single() as LineEdit.Add
        assertEquals("Utilities", add.category)
        assertEquals("Internet backup", add.name)
        assertEquals("25", add.amountText)
        assertEquals(BudgetPeriod.MONTHLY, add.period)
    }

    @Test
    fun lineMenuMoveToOtherCallsMoveTo() {
        val edits = mutableListOf<LineEdit>()
        show(
            baseState(categories = listOf("Utilities", "Groceries", "Other")).copy(lines = utilityLines()),
            BudgetPlanActions(onLineEdit = { edits += it }),
        )

        compose.onNodeWithTag("line-menu-Utilities-0").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        clickText("Move to…")
        compose.onNodeWithText("Move Hydro to").assertExists()
        compose.onNodeWithText("Other").performClick()
        clickText("Move")

        val move = edits.single() as LineEdit.MoveTo
        assertEquals("u-0", move.id)
        assertEquals("Other", move.category)
        assertTrue(move.splitId.isNotBlank())
    }

    @Test
    fun useOneAmountDialogConfirmCallsUseOneAmount() {
        val edits = mutableListOf<LineEdit>()
        show(
            baseState(categories = listOf("Utilities", "Other")).copy(lines = utilityLines()),
            BudgetPlanActions(onLineEdit = { edits += it }),
        )

        compose.onNodeWithTag("unsplit-Utilities").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Use one amount for Utilities?").assertExists()
        val matches = compose.onAllNodesWithText("Use one amount")
        matches[matches.fetchSemanticsNodes().lastIndex].performClick()

        assertEquals(listOf(LineEdit.UseOneAmount("Utilities")), edits)
    }

    @Test
    fun unassignedCardShowsRemovedHealthWithEmojiAndButtonsCallAssignAndDelete() {
        val edits = mutableListOf<LineEdit>()
        val unassigned = listOf(
            BudgetLine("h-0", "", "Prescriptions", 40.0, BudgetPeriod.MONTHLY, LineKind.LINE, 0, removedFrom = "Health"),
            BudgetLine("h-1", "", "Dental", 30.0, BudgetPeriod.MONTHLY, LineKind.LINE, 1, removedFrom = "Health"),
        )
        show(
            baseState(categories = listOf("Utilities", "Other")).copy(lines = unassigned),
            BudgetPlanActions(onLineEdit = { edits += it }),
        )

        val emoji = defaultCategoryEmoji("Health") // categoryEmoji("Health") with default styles = 💊
        assertEquals("💊", emoji)
        compose.onNodeWithText("You removed $emoji Health.", substring = true).performScrollTo().assertExists()

        compose.onNodeWithTag("assign-Health").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Move Health's lines to").assertExists()
        compose.onNodeWithText("Other").performClick()
        clickText("Move")

        compose.onNodeWithTag("delete-unassigned-Health").performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(2, edits.size)
        val assign = edits[0] as LineEdit.AssignRemoved
        assertEquals("Health", assign.removedFrom)
        assertEquals("Other", assign.category)
        assertTrue(assign.splitId.isNotBlank())
        assertEquals(LineEdit.DeleteRemoved("Health"), edits[1])
    }

    @Test
    fun refusedAddKeepsTheDialogAndInput() {
        val edits = mutableListOf<LineEdit>()
        show(
            baseState(categories = listOf("Utilities", "Other")).copy(lines = utilityLines()),
            BudgetPlanActions(onLineEdit = { edits += it }),
        )

        compose.onNodeWithTag("add-line-Utilities").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("new-line-name").performTextInput("hydro")
        compose.onNodeWithTag("new-line-amount").performTextInput("12")
        clickText("Add")

        assertTrue(edits.isEmpty())
        val nameText = compose.onNodeWithTag("new-line-name").fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("hydro", nameText)
        compose.onNodeWithTag("new-line-problem").assertTextEquals("hydro is already an item in Utilities")

        compose.onNodeWithTag("new-line-name").performTextInput("2")
        compose.onNodeWithTag("new-line-problem").assertDoesNotExist()
        clickText("Add")

        val add = edits.single() as LineEdit.Add
        assertEquals("hydro2", add.name)
        assertEquals("12", add.amountText)
    }

    @Test
    fun addIsDisabledWhileBusy() {
        val edits = mutableListOf<LineEdit>()
        show(
            baseState(categories = listOf("Utilities", "Other")).copy(busy = true, lines = utilityLines()),
            BudgetPlanActions(onLineEdit = { edits += it }),
        )

        compose.onNodeWithTag("add-line-Utilities").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("new-line-name").performTextInput("Gas")
        compose.onNodeWithText("Add").assertIsNotEnabled()
        assertTrue(edits.isEmpty())
    }

    @Test
    fun refusedRenameKeepsTheDialogAndInput() {
        val edits = mutableListOf<LineEdit>()
        val lines = listOf(
            BudgetLine("u-0", "Utilities", "Hydro", 120.0, BudgetPeriod.MONTHLY, LineKind.LINE, 0),
            BudgetLine("u-1", "Utilities", "Water", 40.0, BudgetPeriod.MONTHLY, LineKind.LINE, 1),
        )
        show(
            baseState(categories = listOf("Utilities", "Other")).copy(lines = lines),
            BudgetPlanActions(onLineEdit = { edits += it }),
        )

        compose.onNodeWithTag("line-menu-Utilities-1").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        clickText("Rename")
        compose.onNodeWithTag("rename-line-input").performTextReplacement("Hydro")
        compose.onNodeWithText("Rename").performSemanticsAction(SemanticsActions.OnClick)

        assertTrue(edits.isEmpty())
        val renameText = compose.onNodeWithTag("rename-line-input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("Hydro", renameText)
        compose.onNodeWithTag("rename-line-problem").assertTextEquals("Hydro is already an item in Utilities")
    }

    @Test
    fun yearlyAdjustmentShowsAYearAndItsMonthlyAmount() {
        val lines = listOf(
            BudgetLine("t-0", "Travel", "Weekend trips", 80.0, BudgetPeriod.MONTHLY, LineKind.LINE, 0),
            BudgetLine("adj", "Travel", ADJUSTMENT_NAME, -100.0, BudgetPeriod.YEARLY, LineKind.ADJUSTMENT, 1),
        )
        show(baseState(categories = listOf("Travel", "Other")).copy(lines = lines))

        compose.onNodeWithText("−$100.00 a year").assertExists()
        compose.onNodeWithText("≈ −$8.33 a month").assertExists()
        // Both the group header and the Travel total show "$71.67 a month".
        assertTrue(compose.onAllNodesWithText("$71.67 a month").fetchSemanticsNodes().isNotEmpty())
    }
}
