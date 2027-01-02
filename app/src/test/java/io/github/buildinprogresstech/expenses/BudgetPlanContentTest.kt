package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.ADJUSTMENT_NAME
import io.github.buildinprogresstech.expenses.core.BudgetLine
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.GroupEdit
import io.github.buildinprogresstech.expenses.core.LineEdit
import io.github.buildinprogresstech.expenses.core.LineKind
import io.github.buildinprogresstech.expenses.core.OverBudget
import io.github.buildinprogresstech.expenses.core.PlanProgress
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

/** The Budget plan page without the app: rows, category sheets, callbacks, dialogs and summary lines. Made-up data only. */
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

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun clickText(text: String) = compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)

    // Dialogs are separate windows composed after the sheet; pick the last match (topmost window) when a label
    // also appears in the sheet (for example "Back to one amount").
    private fun clickDialogNode(text: String) = clickLastDialogMatch(text)

    private fun clickDialogButton(text: String) = clickLastDialogMatch(text)

    private fun clickLastDialogMatch(text: String) {
        val matches = compose.onAllNodes(hasText(text) and hasAnyAncestor(isDialog()))
        val count = matches.fetchSemanticsNodes().size
        check(count > 0) { "No dialog node found with text '$text'" }
        matches[count - 1].tap()
        compose.waitForIdle()
    }

    private fun openRow(category: String) {
        compose.onNodeWithTag("plan-row-$category").performScrollTo().tap()
        compose.waitForIdle()
    }

    private fun pressBack() {
        // Let recomposition apply shouldDismissOnBackPress and enable BackHandler before Back, as for a person.
        compose.waitForIdle()
        Espresso.pressBackUnconditionally()
        compose.waitForIdle()
    }

    private fun dismissSheet() {
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
        compose.waitForIdle()
    }

    private fun assertRowHasText(category: String, text: String) {
        compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("plan-row-$category")), useUnmergedTree = true).assertExists()
    }

    private fun assertRowHasNoText(category: String, text: String) {
        compose.onAllNodes(hasText(text) and hasAnyAncestor(hasTestTag("plan-row-$category")), useUnmergedTree = true)
            .assertCountEquals(0)
    }

    private fun assertRowHasTag(category: String, tag: String) {
        compose.onNode(hasTestTag(tag) and hasAnyAncestor(hasTestTag("plan-row-$category")), useUnmergedTree = true).assertExists()
    }

    private fun assertRowHasNoTag(category: String, tag: String) {
        compose.onAllNodes(hasTestTag(tag) and hasAnyAncestor(hasTestTag("plan-row-$category")), useUnmergedTree = true)
            .assertCountEquals(0)
    }

    private fun fieldText(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    @Test
    fun sheetSaveIsDisabledUntilAnAmountChangesAndPageHasNoSaveBudgetsButton() {
        show(baseState())
        compose.onNodeWithText("Save budgets").assertDoesNotExist()

        openRow("Groceries")
        compose.onNodeWithTag("sheet-save").assertIsNotEnabled()
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithTag("sheet-save").assertIsEnabled()
        compose.onNodeWithText("Save budgets").assertDoesNotExist()
    }

    @Test
    fun typedDraftsSurviveStateRestoration() {
        val restore = StateRestorationTester(compose)
        restore.setContent {
            Box(Modifier.height(3000.dp)) { BudgetPlanContent(baseState(), BudgetPlanActions()) }
        }
        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")

        restore.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        compose.onNodeWithTag("sheet-save").assertExists()
        compose.onNodeWithTag("budget-Groceries").assertTextEquals("400")
        compose.onNodeWithTag("sheet-save").assertIsEnabled()
        // Composing a sheet that is already dirty must not open the discard dialog on its own.
        compose.onNodeWithText("Discard changes to Groceries?").assertDoesNotExist()

        pressBack()
        compose.onNodeWithTag("discard-confirm").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("sheet-save").assertDoesNotExist()

        compose.onNodeWithTag("edit-income").performScrollTo().tap()
        compose.waitForIdle()
        compose.onNodeWithTag("income").performTextInput("5000")

        restore.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        assertEquals("5000", fieldText("income"))
        compose.onNodeWithTag("income").assertExists()
        compose.onNodeWithTag("sheet-save").assertDoesNotExist()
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
        openRow("Groceries")

        compose.onNodeWithTag("period-Groceries-yearly").tap()
        compose.onNodeWithTag("sheet-save").assertIsEnabled()
        compose.onNodeWithTag("period-Groceries-monthly").tap()
        compose.onNodeWithTag("sheet-save").assertIsNotEnabled()
    }

    @Test
    fun typingGroceries400SavesOnlyThatFieldAndNoPeriods() {
        var typed: Map<String, String>? = null
        var periods: Map<String, BudgetPeriod>? = null
        var lineTyped: Map<String, String>? = null
        var linePeriods: Map<String, BudgetPeriod>? = null
        show(
            baseState(),
            BudgetPlanActions(onSaveBudgets = { t, p, lt, lp ->
                typed = t; periods = p; lineTyped = lt; linePeriods = lp
            }),
        )
        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithTag("sheet-save").tap()

        assertEquals(mapOf("Groceries" to "400"), typed)
        assertEquals(emptyMap<String, BudgetPeriod>(), periods)
        assertEquals(emptyMap<String, String>(), lineTyped)
        assertEquals(emptyMap<String, BudgetPeriod>(), linePeriods)
    }

    @Test
    fun aDraftForAnotherCategoryIsNeverSent() {
        var savedTyped: Map<String, String>? = null
        show(
            baseState(),
            BudgetPlanActions(onSaveBudgets = { t, _, _, _ -> savedTyped = t }),
        )
        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithTag("sheet-save").assertIsEnabled()

        // Switch to another row without discarding: Groceries' draft stays in memory, Dining's sheet opens.
        compose.onNodeWithTag("plan-row-Dining", useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("budget-Dining").performTextInput("250")
        compose.onNodeWithTag("sheet-save").tap()

        assertEquals(mapOf("Dining" to "250"), savedTyped)
    }

    @Test
    fun yearlyInsuranceShowsMonthlyEquivalentAndSavesAmountAndPeriod() {
        var got: Pair<Map<String, String>, Map<String, BudgetPeriod>>? = null
        show(baseState(), BudgetPlanActions(onSaveBudgets = { t, p, _, _ -> got = t to p }))
        openRow("Insurance")
        compose.onNodeWithTag("period-Insurance-yearly").tap()
        compose.onNodeWithTag("budget-Insurance").performTextInput("2400")
        compose.onNodeWithText("≈ $200.00 a month").assertExists()
        compose.onNodeWithTag("sheet-save").tap()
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
        clickDialogButton("Remove")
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
        compose.onNodeWithTag("edit-income").assertExists()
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
        assertRowHasText("Groceries", "Spent $395.00 in Nov")
        assertRowHasNoTag("Groceries", "bar-Groceries")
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

    @Test
    fun rowsShowBudgetAmountsAndSetABudgetPrompt() {
        val state = baseState(
            plans = mapOf(
                "Groceries" to BudgetPlan(650.0),
                "Insurance" to BudgetPlan(2400.0, BudgetPeriod.YEARLY),
            ),
        )
        show(state)

        assertRowHasText("Groceries", "$650.00 a month")
        assertRowHasText("Insurance", "$2,400.00 a year")
        assertRowHasText("Insurance", "≈ $200.00 a month")
        assertRowHasText("Dining", "Set a budget")
        assertRowHasText("Other", "Set a budget")
        assertRowHasText("Groceries", "$650.00 a month")
    }

    @Test
    fun barsShowSpentAgainstBudgetWithOverAndLeftText() {
        val dec = listOf(YearMonth.of(2026, 12))
        val state = baseState(
            plans = mapOf("Groceries" to BudgetPlan(650.0), "Transport" to BudgetPlan(80.0)),
            categories = listOf("Groceries", "Transport", "Other"),
        ).copy(
            progress = mapOf(
                "Groceries" to PlanProgress(dec, spent = 702.0, budget = 650.0, full = true),
                "Transport" to PlanProgress(dec, spent = 64.0, budget = 80.0, full = true),
            ),
        )
        show(state)

        assertRowHasTag("Groceries", "bar-Groceries")
        assertRowHasText("Groceries", "Dec $702.00")
        assertRowHasText("Groceries", "$52.00 over")
        assertRowHasNoText("Groceries", "$52.00 left")

        assertRowHasTag("Transport", "bar-Transport")
        assertRowHasText("Transport", "Dec $64.00")
        assertRowHasText("Transport", "$16.00 left")
        assertRowHasNoText("Transport", "$16.00 over")
    }

    @Test
    fun partialYearlyProgressShowsSpanAndMonthsWithoutABar() {
        val months = (7..12).map { YearMonth.of(2026, it) }
        val state = baseState(plans = mapOf("Insurance" to BudgetPlan(2400.0, BudgetPeriod.YEARLY)))
            .copy(progress = mapOf("Insurance" to PlanProgress(months, spent = 2310.0, budget = 2400.0, full = false)))
        show(state)

        assertRowHasNoTag("Insurance", "bar-Insurance")
        compose.onAllNodesWithTag("bar-Insurance", useUnmergedTree = true).assertCountEquals(0)
        assertRowHasText("Insurance", "Jul–Dec $2,310.00 · 6 of 12 months")
    }

    @Test
    fun noProgressWithLastMonthSpendingShowsSpentInMonth() {
        val state = baseState(categories = listOf("Shopping", "Groceries"))
            .copy(lastMonth = mapOf("Shopping" to 84.0), lastMonthLabel = "Dec")
        show(state)

        assertRowHasText("Shopping", "Spent $84.00 in Dec")
        assertRowHasText("Shopping", "Set a budget")
        assertRowHasNoTag("Shopping", "bar-Shopping")
    }

    @Test
    fun brokenDownRowShowsItemsAmountsAndAdjustmentAndNoInlineBudgetField() {
        val lines = listOf(
            BudgetLine("g-0", "Groceries", "Weekly shop", 600.0, BudgetPeriod.MONTHLY, LineKind.LINE, 0),
            BudgetLine("g-1", "Groceries", "Bulk shop", 100.0, BudgetPeriod.MONTHLY, LineKind.LINE, 1),
            BudgetLine("g-2", "Groceries", ADJUSTMENT_NAME, -50.0, BudgetPeriod.MONTHLY, LineKind.ADJUSTMENT, 2),
        )
        val state = baseState(plans = mapOf("Groceries" to BudgetPlan(650.0))).copy(lines = lines)
        show(state)

        assertRowHasText("Groceries", "Weekly shop")
        assertRowHasText("Groceries", "$600.00")
        assertRowHasText("Groceries", "Bulk shop")
        assertRowHasText("Groceries", "$100.00")
        assertRowHasText("Groceries", "Adjustment")
        assertRowHasText("Groceries", "−$50.00")
        compose.onNodeWithTag("budget-Groceries").assertDoesNotExist()
    }

    @Test
    fun budgetedCategoriesComeFirstInTheirGroupInStableOrder() {
        val cats = listOf("Groceries", "Dining", "Shopping", "Other")
        val state = baseState(
            plans = mapOf("Dining" to BudgetPlan(100.0)),
            categories = cats,
        ).copy(categoryGroups = cats.associateWith { "Needs" })
        show(state)

        // positionInRoot is not clipped to the viewport, unlike boundsInRoot for rows below the fold.
        val diningTop = compose.onNodeWithTag("plan-row-Dining", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        val groceriesTop = compose.onNodeWithTag("plan-row-Groceries", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        val shoppingTop = compose.onNodeWithTag("plan-row-Shopping", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y

        assertTrue("Dining ($diningTop) should be above Groceries ($groceriesTop)", diningTop < groceriesTop)
        assertTrue("Groceries ($groceriesTop) should be above Shopping ($shoppingTop)", groceriesTop < shoppingTop)
    }

    @Test
    fun tappingRowCallsOnClearStatusAndOpensItsSheetWithoutStaleStatus() {
        var state by mutableStateOf(baseState().copy(status = "⚠ old status"))
        var cleared = 0
        compose.setContent {
            Box(Modifier.height(3000.dp)) {
                BudgetPlanContent(
                    state,
                    BudgetPlanActions(onClearStatus = { cleared++; state = state.copy(status = null) }),
                )
            }
        }
        compose.onNodeWithText("⚠ old status").assertExists()

        openRow("Groceries")

        assertEquals(1, cleared)
        compose.onNodeWithTag("sheet-save").assertExists()
        compose.onNodeWithTag("budget-Groceries").assertExists()
        compose.onNodeWithTag("sheet-status").assertDoesNotExist()
    }

    private fun utilityLines() = listOf(
        BudgetLine("u-0", "Utilities", "Hydro", 120.0, BudgetPeriod.MONTHLY, LineKind.LINE, 0),
        BudgetLine("u-1", "Utilities", "Heating", 90.0, BudgetPeriod.MONTHLY, LineKind.LINE, 1),
    )

    @Test
    fun plainCategoryShowsBreakDownAndTappingCallsSplitWithFiveIds() {
        val edits = mutableListOf<LineEdit>()
        show(baseState(categories = listOf("Utilities", "Other")), BudgetPlanActions(onLineEdit = { edits += it }))

        openRow("Utilities")
        compose.onNodeWithTag("split-Utilities").assertTextEquals("Break down Utilities")
        compose.onNodeWithTag("split-Utilities").tap()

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

        assertRowHasText("Utilities", "$210.00 a month")
        compose.onNodeWithTag("budget-Utilities").assertDoesNotExist()

        openRow("Utilities")
        compose.onNodeWithText("Budget · $210.00 a month").assertExists()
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

        openRow("Utilities")
        compose.onNodeWithTag("sheet-save").assertIsNotEnabled()
        compose.onNodeWithTag("line-Utilities-0").performScrollTo().performTextReplacement("150")
        compose.onNodeWithTag("sheet-save").assertIsEnabled()
        compose.onNodeWithTag("sheet-save").tap()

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

        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").performTextReplacement("450")
        compose.onNodeWithTag("sheet-save").assertIsEnabled()

        // As if Split ran: lines arrive without a save (same state.saves), so `typed` survives.
        state = state.copy(lines = groceryLines())
        compose.waitForIdle()
        compose.onNodeWithTag("line-Groceries-0").assertExists()
        compose.onNodeWithTag("sheet-save").assertIsNotEnabled()

        compose.onNodeWithTag("line-Groceries-0").performTextReplacement("150")
        compose.onNodeWithTag("sheet-save").assertIsEnabled()
        compose.onNodeWithTag("sheet-save").tap()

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
        assertRowHasText("Travel", "Big trip")
        assertRowHasText("Travel", "$3,200.00 a year")

        openRow("Travel")
        compose.onNodeWithTag("line-period-Travel-0-yearly").assertIsSelected()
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

        openRow("Utilities")
        compose.onNodeWithText("Adjustment · from the review").performScrollTo().assertExists()
        compose.onNodeWithTag("remove-adjustment-Utilities").performScrollTo().tap()

        assertEquals(listOf(LineEdit.RemoveAdjustment("Utilities")), edits)
    }

    @Test
    fun addLineDialogNeedsNameAndThenCallsAdd() {
        val edits = mutableListOf<LineEdit>()
        show(
            baseState(categories = listOf("Utilities", "Other")).copy(lines = utilityLines()),
            BudgetPlanActions(onLineEdit = { edits += it }),
        )

        openRow("Utilities")
        compose.onNodeWithTag("add-line-Utilities").performScrollTo().tap()
        compose.onNodeWithText("Add an item to Utilities").assertExists()
        compose.onNode(hasText("Add") and hasAnyAncestor(isDialog())).assertIsNotEnabled()
        compose.onNodeWithTag("new-line-name").performTextInput("Internet backup")
        compose.onNodeWithTag("new-line-amount").performTextInput("25")
        compose.onNode(hasText("Add") and hasAnyAncestor(isDialog())).assertIsEnabled()
        clickDialogButton("Add")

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

        openRow("Utilities")
        compose.onNodeWithTag("line-menu-Utilities-0").performScrollTo().tap()
        clickText("Move to…")
        compose.onNodeWithText("Move Hydro to").assertExists()
        clickDialogNode("Other")
        clickDialogButton("Move")

        val move = edits.single() as LineEdit.MoveTo
        assertEquals("u-0", move.id)
        assertEquals("Other", move.category)
        assertTrue(move.splitId.isNotBlank())
    }

    @Test
    fun backToOneAmountDialogConfirmCallsUseOneAmount() {
        val edits = mutableListOf<LineEdit>()
        show(
            baseState(categories = listOf("Utilities", "Other")).copy(lines = utilityLines()),
            BudgetPlanActions(onLineEdit = { edits += it }),
        )

        openRow("Utilities")
        compose.onNodeWithTag("unsplit-Utilities").performScrollTo().tap()
        compose.onNodeWithText("Back to one amount for Utilities?").assertExists()
        compose.onNodeWithText("Its 2 items are deleted. The budget stays $210.00 a month.").assertExists()
        clickDialogButton("Back to one amount")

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
        compose.onNodeWithText("Its items aren't counted until you move them.", substring = true).assertExists()
        compose.onNodeWithText("Delete items").assertExists()

        compose.onNodeWithTag("assign-Health").performScrollTo().tap()
        compose.onNodeWithText("Move Health's items to").assertExists()
        clickDialogNode("Other")
        clickDialogButton("Move")

        compose.onNodeWithTag("delete-unassigned-Health").performScrollTo().tap()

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

        openRow("Utilities")
        compose.onNodeWithTag("add-line-Utilities").performScrollTo().tap()
        compose.onNodeWithTag("new-line-name").performTextInput("hydro")
        compose.onNodeWithTag("new-line-amount").performTextInput("12")
        clickDialogButton("Add")

        assertTrue(edits.isEmpty())
        assertEquals("hydro", fieldText("new-line-name"))
        compose.onNodeWithTag("new-line-problem").assertTextEquals("hydro is already an item in Utilities")

        compose.onNodeWithTag("new-line-name").performTextInput("2")
        compose.onNodeWithTag("new-line-problem").assertDoesNotExist()
        clickDialogButton("Add")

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

        openRow("Utilities")
        compose.onNodeWithTag("add-line-Utilities").performScrollTo().tap()
        compose.onNodeWithTag("new-line-name").performTextInput("Gas")
        compose.onNode(hasText("Add") and hasAnyAncestor(isDialog())).assertIsNotEnabled()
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

        openRow("Utilities")
        compose.onNodeWithTag("line-menu-Utilities-1").performScrollTo().tap()
        clickText("Rename")
        compose.onNodeWithText("Rename item").assertExists()
        compose.onNodeWithTag("rename-line-input").performTextReplacement("Hydro")
        clickDialogButton("Rename")

        assertTrue(edits.isEmpty())
        assertEquals("Hydro", fieldText("rename-line-input"))
        compose.onNodeWithTag("rename-line-problem").assertTextEquals("Hydro is already an item in Utilities")
    }

    @Test
    fun yearlyAdjustmentShowsAYearAndItsMonthlyAmount() {
        val lines = listOf(
            BudgetLine("t-0", "Travel", "Weekend trips", 80.0, BudgetPeriod.MONTHLY, LineKind.LINE, 0),
            BudgetLine("adj", "Travel", ADJUSTMENT_NAME, -100.0, BudgetPeriod.YEARLY, LineKind.ADJUSTMENT, 1),
        )
        show(baseState(plans = mapOf("Travel" to BudgetPlan(71.67)), categories = listOf("Travel", "Other")).copy(lines = lines))

        assertRowHasText("Travel", "−$100.00 a year")

        openRow("Travel")
        compose.onAllNodesWithText("−$100.00 a year", useUnmergedTree = true).assertCountEquals(2)
        compose.onNodeWithText("≈ −$8.33 a month").assertExists()
        compose.onNodeWithText("Budget · $71.67 a month").assertExists()
    }

    @Test
    fun sheetClosesWhenSavesChanges() {
        var state by mutableStateOf(baseState(plans = mapOf("Groceries" to BudgetPlan(300.0))))
        compose.setContent {
            Box(Modifier.height(3000.dp)) { BudgetPlanContent(state, BudgetPlanActions()) }
        }
        openRow("Groceries")
        compose.onNodeWithTag("sheet-save").assertExists()

        state = state.copy(saves = state.saves + 1, status = "✓ Saved")
        compose.waitForIdle()

        compose.onNodeWithTag("sheet-save").assertDoesNotExist()
        compose.onNodeWithText("✓ Saved").assertExists()
    }

    @Test
    fun sheetClosesWhenItsCategoryIsRemovedFromTheList() {
        var state by mutableStateOf(baseState())
        compose.setContent {
            Box(Modifier.height(3000.dp)) { BudgetPlanContent(state, BudgetPlanActions()) }
        }
        openRow("Groceries")
        compose.onNodeWithTag("sheet-save").assertExists()

        val remaining = state.categories - "Groceries"
        state = state.copy(categories = remaining, categoryGroups = state.categoryGroups - "Groceries")
        compose.waitForIdle()

        compose.onNodeWithTag("sheet-save").assertDoesNotExist()
    }

    @Test
    fun backWithUnsavedAmountAsksToDiscardAndKeepEditingKeepsTheDraft() {
        show(baseState())
        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")

        pressBack()

        compose.onNodeWithText("Discard changes to Groceries?").assertExists()
        compose.onNodeWithTag("sheet-save").assertExists()

        compose.onNodeWithTag("discard-keep").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Discard changes to Groceries?").assertDoesNotExist()
        compose.onNodeWithTag("sheet-save").assertExists()
        compose.onNodeWithTag("budget-Groceries").assertTextEquals("400")
        compose.onNodeWithTag("sheet-save").assertIsEnabled()
    }

    @Test
    fun discardClearsTheDraftAndClosesSoReopeningShowsTheSavedAmount() {
        show(baseState(plans = mapOf("Groceries" to BudgetPlan(300.0))))
        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").performTextReplacement("400")

        pressBack()
        compose.onNodeWithTag("discard-confirm").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("sheet-save").assertDoesNotExist()
        compose.onNodeWithText("Discard changes to Groceries?").assertDoesNotExist()

        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").assertTextEquals("300")
        compose.onNodeWithTag("sheet-save").assertIsNotEnabled()
    }

    @Test
    fun discardAlsoClearsTypedItemAmounts() {
        val state = baseState(categories = listOf("Utilities", "Other")).copy(lines = utilityLines())
        show(state)
        openRow("Utilities")
        compose.onNodeWithTag("line-Utilities-0").performScrollTo().performTextReplacement("175")
        compose.onNodeWithTag("sheet-save").assertIsEnabled()

        pressBack()
        compose.onNodeWithText("Discard changes to Utilities?").assertExists()
        compose.onNodeWithTag("discard-confirm").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("sheet-save").assertDoesNotExist()

        openRow("Utilities")
        compose.onNodeWithTag("line-Utilities-0").performScrollTo().assertTextEquals("120")
        compose.onNodeWithTag("sheet-save").assertIsNotEnabled()
    }

    @Test
    fun cleanBackClosesTheSheetWithoutADialog() {
        show(baseState(plans = mapOf("Groceries" to BudgetPlan(300.0))))
        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").assertTextEquals("300")

        pressBack()

        compose.onNodeWithTag("sheet-save").assertDoesNotExist()
        compose.onNodeWithText("Discard changes to Groceries?").assertDoesNotExist()
    }

    @Test
    fun dismissActionWhileDirtyShowsTheSameDialogWithoutClosingTheSheet() {
        show(baseState())
        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")

        dismissSheet()

        compose.onNodeWithText("Discard changes to Groceries?").assertExists()
        compose.onNodeWithTag("sheet-save").assertExists()
        compose.onNodeWithTag("budget-Groceries").assertTextEquals("400")

        compose.onNodeWithTag("discard-keep").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Discard changes to Groceries?").assertDoesNotExist()
        compose.onNodeWithTag("sheet-save").assertExists()
        compose.onNodeWithTag("budget-Groceries").assertTextEquals("400")
        compose.onNodeWithTag("sheet-save").assertIsEnabled()
    }

    @Test
    fun dismissActionWhenCleanClosesTheSheetWithoutADialog() {
        show(baseState())
        openRow("Groceries")

        dismissSheet()

        compose.onNodeWithTag("sheet-save").assertDoesNotExist()
        compose.onNodeWithText("Discard changes to Groceries?").assertDoesNotExist()
    }

    @Test
    fun dirtyAndBusyBackAndDismissDoNothing() {
        show(baseState().copy(busy = true))
        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").performTextInput("400")
        compose.onNodeWithTag("sheet-save").assertIsNotEnabled()

        pressBack()

        compose.onNodeWithText("Discard changes to Groceries?").assertDoesNotExist()
        compose.onNodeWithTag("sheet-save").assertExists()
        compose.onNodeWithTag("budget-Groceries").assertTextEquals("400")

        dismissSheet()

        compose.onNodeWithText("Discard changes to Groceries?").assertDoesNotExist()
        compose.onNodeWithTag("sheet-save").assertExists()
        compose.onNodeWithTag("budget-Groceries").assertTextEquals("400")
    }

    @Test
    fun periodPickedWithoutAnAmountOnABudgetlessCategoryClosesCleanlyAndReopensMonthly() {
        show(baseState())
        openRow("Groceries")
        compose.onNodeWithTag("period-Groceries-monthly").assertIsSelected()

        compose.onNodeWithTag("period-Groceries-yearly").tap()
        compose.onNodeWithTag("period-Groceries-yearly").assertIsSelected()
        compose.onNodeWithTag("period-Groceries-monthly").assertIsNotSelected()
        compose.onNodeWithTag("sheet-save").assertIsNotEnabled()

        pressBack()

        compose.onNodeWithTag("sheet-save").assertDoesNotExist()
        compose.onNodeWithText("Discard changes to Groceries?").assertDoesNotExist()

        openRow("Groceries")
        compose.onNodeWithTag("period-Groceries-monthly").assertIsSelected()
        compose.onNodeWithTag("period-Groceries-yearly").assertIsNotSelected()
    }

    @Test
    fun refusedSaveKeepsTheSheetOpenWithTheTypedValueAndShowsStatus() {
        var state by mutableStateOf(baseState(plans = mapOf("Groceries" to BudgetPlan(300.0))))
        val initialSaves = state.saves
        var sent: Map<String, String>? = null
        compose.setContent {
            Box(Modifier.height(3000.dp)) {
                BudgetPlanContent(
                    state,
                    BudgetPlanActions(onSaveBudgets = { t, _, _, _ -> sent = t }),
                )
            }
        }
        openRow("Groceries")
        compose.onNodeWithTag("budget-Groceries").performTextReplacement("abc")
        compose.onNodeWithTag("sheet-save").tap()
        assertEquals(mapOf("Groceries" to "abc"), sent)

        // A refused save: status changes, `saves` stays the same.
        state = state.copy(status = "⚠ Groceries: not a number")
        compose.waitForIdle()
        assertEquals(initialSaves, state.saves)

        compose.onNodeWithTag("sheet-save").assertExists()
        compose.onNodeWithTag("budget-Groceries").assertTextEquals("abc")
        compose.onNode(
            hasText("⚠ Groceries: not a number") and hasAnyAncestor(hasTestTag("sheet-status")),
            useUnmergedTree = true,
        ).assertExists()
    }

    @Test
    fun editIncomeOpensTheDialogFromSummaryAndFromButton() {
        show(baseState(income = 5200.0))
        compose.onNodeWithText("Income $5,200.00").assertExists()

        compose.onNodeWithTag("edit-income").performScrollTo().tap()
        compose.onNodeWithText("Monthly income").assertExists()
        assertEquals("5200", fieldText("income"))
        clickDialogButton("Cancel")
        compose.onNodeWithTag("income").assertDoesNotExist()

        compose.onNodeWithTag("plan-summary").performScrollTo().tap()
        compose.onNodeWithTag("income").assertExists()
        compose.onNodeWithText("Monthly take-home income").assertExists()
    }

    @Test
    fun invalidIncomeShowsProblemAndDoesNotCallOnSaveIncome() {
        val saved = mutableListOf<String>()
        show(baseState(income = 5200.0), BudgetPlanActions(onSaveIncome = { saved += it }))

        compose.onNodeWithTag("edit-income").performScrollTo().tap()
        compose.onNodeWithTag("income").performTextReplacement("abc")
        clickDialogButton("Save income")

        compose.onNodeWithTag("income-problem").assertExists()
        assertTrue(saved.isEmpty())
        assertEquals("abc", fieldText("income"))
    }

    @Test
    fun validIncomeCallsOnSaveIncomeAndClosesTheDialog() {
        val saved = mutableListOf<String>()
        show(baseState(income = 4000.0), BudgetPlanActions(onSaveIncome = { saved += it }))

        compose.onNodeWithTag("edit-income").performScrollTo().tap()
        compose.onNodeWithTag("income").performTextReplacement("5200")
        clickDialogButton("Save income")

        assertEquals(listOf("5200"), saved)
        compose.onNodeWithTag("income").assertDoesNotExist()
        compose.onNodeWithText("Monthly income").assertDoesNotExist()
    }

    @Test
    fun sheetSpendingLineMatchesTheCategorySummary() {
        val dec = listOf(YearMonth.of(2026, 12))
        val state = baseState(plans = mapOf("Groceries" to BudgetPlan(650.0))).copy(
            progress = mapOf("Groceries" to PlanProgress(dec, spent = 702.0, budget = 650.0, full = true)),
        )
        show(state)
        openRow("Groceries")
        compose.onNodeWithText("Spent $702.00 in Dec · $52.00 over").assertExists()
    }
}
