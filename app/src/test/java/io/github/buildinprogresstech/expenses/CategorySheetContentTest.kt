package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.ADJUSTMENT_NAME
import io.github.buildinprogresstech.expenses.core.BUDGET_SO_FAR
import io.github.buildinprogresstech.expenses.core.BudgetLine
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.LineKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The stateless category sheet body: buttons, hints, drafts and status. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class CategorySheetContentTest {
    @get:Rule val compose = createComposeRule()

    private val groups = listOf("Needs", "Wants", "Savings")

    private fun plainSheet(
        plan: BudgetPlan? = BudgetPlan(80.0),
        typed: String? = null,
        period: BudgetPeriod? = null,
        busy: Boolean = false,
        status: String? = null,
        examples: List<String> = listOf("Gas", "Transit"),
    ) = CategorySheetState(
        category = "Transport",
        group = "Needs",
        groups = groups,
        plan = plan,
        lines = emptyList(),
        spending = "Spent $64.00 in Nov · $16.00 left",
        examples = examples,
        currency = "CAD",
        status = status,
        busy = busy,
        typed = typed,
        period = period,
        lineTyped = emptyMap(),
        linePeriods = emptyMap(),
    )

    private fun show(state: CategorySheetState, actions: CategorySheetActions = CategorySheetActions()) {
        compose.setContent {
            Box(Modifier.height(760.dp)) { CategorySheetContent(state, actions) }
        }
    }

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    @Test
    fun breakDownButtonCallsOnBreakDownWhenThereAreNoChanges() {
        var called = 0
        show(plainSheet(), CategorySheetActions(onBreakDown = { called++ }))

        compose.onNodeWithTag("split-Transport").assertTextEquals("Break down Transport")
        compose.onNodeWithTag("split-Transport").assertIsEnabled().tap()
        compose.onNodeWithText("Save your amount first, then break it down.").assertDoesNotExist()

        assertEquals(1, called)
    }

    @Test
    fun breakDownButtonIsDisabledWithTypedChangesAndShowsTheHint() {
        var called = 0
        var state by mutableStateOf(plainSheet(typed = "90"))
        compose.setContent {
            Box(Modifier.height(760.dp)) {
                CategorySheetContent(state, CategorySheetActions(onBreakDown = { called++ }))
            }
        }

        compose.onNodeWithTag("split-Transport").assertIsNotEnabled()
        compose.onNodeWithText("Save your amount first, then break it down.").assertExists()
        assertEquals(0, called)

        // A period change on a saved budget is also unsaved changes, so Break down waits for it too.
        state = plainSheet(period = BudgetPeriod.YEARLY)
        compose.onNodeWithTag("split-Transport").assertIsNotEnabled()
        compose.onNodeWithText("Save your amount first, then break it down.").assertExists()
    }

    @Test
    fun breakDownBoxShowsExamplesOrFallbackAndFirstItemNote() {
        var state by mutableStateOf(plainSheet(examples = listOf("Gas", "Transit")))
        compose.setContent {
            Box(Modifier.height(760.dp)) { CategorySheetContent(state, CategorySheetActions()) }
        }

        compose.onNodeWithText("Plan Transport as items, like Gas and Transit. The budget becomes their total.").assertExists()
        compose.onNodeWithText("Your $80.00 a month becomes the first item, \"$BUDGET_SO_FAR\".").assertExists()
        compose.onNodeWithText("Spent $64.00 in Nov · $16.00 left").assertExists()

        state = plainSheet(examples = emptyList(), plan = null)
        compose.onNodeWithText("Plan Transport as items, each with its own amount. The budget becomes their total.").assertExists()
        compose.onNodeWithText("becomes the first item", substring = true).assertDoesNotExist()

        // Fewer than two examples uses the fallback too.
        state = plainSheet(examples = listOf("Gas"), plan = BudgetPlan(80.0))
        compose.onNodeWithText("Plan Transport as items, each with its own amount. The budget becomes their total.").assertExists()
        compose.onNodeWithText("Your $80.00 a month becomes the first item, \"$BUDGET_SO_FAR\".").assertExists()
    }

    @Test
    fun sheetSaveIsDisabledWithNoChangesEnabledWithChangesAndDisabledWhileBusy() {
        var saves = 0
        var state by mutableStateOf(plainSheet())
        compose.setContent {
            Box(Modifier.height(760.dp)) {
                CategorySheetContent(state, CategorySheetActions(onSave = { saves++ }))
            }
        }
        compose.onNodeWithTag("sheet-save").assertTextEquals("Save")
        compose.onNodeWithTag("sheet-save").assertIsNotEnabled()

        state = plainSheet(typed = "90")
        compose.onNodeWithTag("sheet-save").assertIsEnabled().tap()
        assertEquals(1, saves)

        state = plainSheet(period = BudgetPeriod.YEARLY)
        compose.onNodeWithTag("sheet-save").assertIsEnabled()

        state = plainSheet(typed = "90", busy = true)
        compose.onNodeWithTag("sheet-save").assertIsNotEnabled()
    }

    private fun assertStatusText(text: String) {
        compose.onNode(
            hasText(text) and hasAnyAncestor(hasTestTag("sheet-status")),
            useUnmergedTree = true,
        ).assertExists()
    }

    @Test
    fun statusShowsInSheetStatusAndIsAbsentWhenNull() {
        var state by mutableStateOf(plainSheet(status = "⚠ Transport: not a number"))
        compose.setContent {
            Box(Modifier.height(760.dp)) { CategorySheetContent(state, CategorySheetActions()) }
        }
        compose.onNodeWithTag("sheet-status").assertExists()
        assertStatusText("⚠ Transport: not a number")

        state = plainSheet(status = "✓ Added Gas")
        assertStatusText("✓ Added Gas")

        state = plainSheet(status = null)
        compose.onNodeWithTag("sheet-status").assertDoesNotExist()
    }

    @Test
    fun groupChipListsGroupsAndPickingWantsCallsOnMoveToGroup() {
        val moved = mutableListOf<String>()
        show(plainSheet(), CategorySheetActions(onMoveToGroup = { moved += it }))

        compose.onNodeWithTag("group-of-Transport").assertTextEquals("Needs ▾").tap()
        compose.onNodeWithText("Wants").assertExists().tap()

        assertEquals(listOf("Wants"), moved)
    }

    private fun groceryItems() = listOf(
        BudgetLine("g-0", "Groceries", "Weekly shop", 600.0, BudgetPeriod.MONTHLY, LineKind.LINE, 0),
        BudgetLine("g-1", "Groceries", "Bulk shop", 100.0, BudgetPeriod.MONTHLY, LineKind.LINE, 1),
        BudgetLine("g-2", "Groceries", ADJUSTMENT_NAME, -50.0, BudgetPeriod.MONTHLY, LineKind.ADJUSTMENT, 2),
    )

    private fun itemsSheet(lines: List<BudgetLine> = groceryItems()) = CategorySheetState(
        category = "Groceries",
        group = "Needs",
        groups = groups,
        plan = BudgetPlan(650.0),
        lines = lines,
        spending = "Spent $702.00 in Nov · $52.00 over",
        examples = emptyList(),
        currency = "CAD",
        status = null,
        busy = false,
        typed = null,
        period = null,
        lineTyped = emptyMap(),
        linePeriods = emptyMap(),
    )

    @Test
    fun brokenDownShowsMadeOfTextAndAddAndBackButtonsCallCallbacks() {
        var added = 0
        var unsplit = 0
        show(itemsSheet(), CategorySheetActions(onAddItem = { added++ }, onBackToOneAmount = { unsplit++ }))

        compose.onNodeWithText("Groceries is made of these items:").assertExists()
        compose.onNodeWithText("Weekly shop").assertExists()
        compose.onNodeWithText("Budget · $650.00 a month").assertExists()
        compose.onNodeWithTag("budget-Groceries").assertDoesNotExist()
        compose.onNodeWithText("Fill in the items, then lower or remove \"$BUDGET_SO_FAR\".").assertDoesNotExist()

        compose.onNodeWithTag("add-line-Groceries").performScrollTo().assertTextEquals("＋ Add an item").tap()
        compose.onNodeWithTag("unsplit-Groceries").performScrollTo().assertTextEquals("Back to one amount").tap()

        assertEquals(1, added)
        assertEquals(1, unsplit)
    }

    @Test
    fun brokenDownShowsBudgetSoFarHintWhenPresent() {
        val lines = listOf(
            BudgetLine("g-0", "Groceries", BUDGET_SO_FAR, 650.0, BudgetPeriod.MONTHLY, LineKind.LINE, 0),
        )
        show(itemsSheet(lines))
        compose.onNodeWithText("Fill in the items, then lower or remove \"$BUDGET_SO_FAR\".").assertExists()
    }

    @Test
    fun itemFieldAndPeriodCallbacksCarryTheItemId() {
        val typedById = mutableListOf<Pair<String, String?>>()
        val periodById = mutableListOf<Pair<String, BudgetPeriod?>>()
        var removedAdjustment = 0
        show(
            itemsSheet(),
            CategorySheetActions(
                onLineTyped = { id, text -> typedById += id to text },
                onLinePeriod = { id, p -> periodById += id to p },
                onRemoveAdjustment = { removedAdjustment++ },
            ),
        )

        compose.onNodeWithTag("line-Groceries-0").performScrollTo().performTextReplacement("610")
        assertEquals(listOf("g-0" to "610"), typedById)

        compose.onNodeWithTag("line-period-Groceries-0-yearly").performScrollTo().tap()
        assertEquals(listOf("g-0" to BudgetPeriod.YEARLY), periodById)

        compose.onNodeWithTag("remove-adjustment-Groceries").performScrollTo().tap()
        assertEquals(1, removedAdjustment)
    }

    @Test
    fun moveToMenuItemIsEnabledWithNoDraft() {
        show(itemsSheet())

        compose.onNodeWithTag("line-menu-Groceries-0").performScrollTo().tap()
        compose.onNodeWithText("Move to…").assertIsEnabled()
        compose.onNodeWithText("Move to… (save first)").assertDoesNotExist()
    }

    @Test
    fun moveToMenuItemIsDisabledWithSaveFirstOnlyForTheItemWithADraft() {
        var state by mutableStateOf(itemsSheet().copy(lineTyped = mapOf("g-0" to "610")))
        compose.setContent {
            Box(Modifier.height(760.dp)) { CategorySheetContent(state, CategorySheetActions()) }
        }

        // Typed amount draft on item 0 disables its Move to…; item 1's stays enabled.
        compose.onNodeWithTag("line-menu-Groceries-0").performScrollTo().tap()
        compose.onNodeWithText("Move to… (save first)").assertIsNotEnabled()
        compose.onNodeWithText("Move to…").assertDoesNotExist()
        compose.onNodeWithText("Rename").tap() // close the menu (Rename itself stays enabled)

        compose.onNodeWithTag("line-menu-Groceries-1").performScrollTo().tap()
        compose.onNodeWithText("Move to…").assertIsEnabled()
        compose.onNodeWithText("Move to… (save first)").assertDoesNotExist()
        compose.onNodeWithText("Rename").tap()

        // Period draft on item 0 disables it too.
        state = itemsSheet().copy(linePeriods = mapOf("g-0" to BudgetPeriod.YEARLY))
        compose.onNodeWithTag("line-menu-Groceries-0").performScrollTo().tap()
        compose.onNodeWithText("Move to… (save first)").assertIsNotEnabled()
        compose.onNodeWithText("Move to…").assertDoesNotExist()
        compose.onNodeWithText("Rename").tap()

        // A period draft matching the saved period is not an unsaved change.
        state = itemsSheet().copy(linePeriods = mapOf("g-0" to BudgetPeriod.MONTHLY))
        compose.onNodeWithTag("line-menu-Groceries-0").performScrollTo().tap()
        compose.onNodeWithText("Move to…").assertIsEnabled()
    }

    @Test
    fun itemPeriodReturningToSavedPassesNullToDropDraft() {
        val periodCalls = mutableListOf<Pair<String, BudgetPeriod?>>()
        show(
            itemsSheet().copy(linePeriods = mapOf("g-0" to BudgetPeriod.YEARLY)),
            CategorySheetActions(onLinePeriod = { id, p -> periodCalls += id to p }),
        )
        compose.onNodeWithTag("line-period-Groceries-0-yearly").assertIsSelected()
        compose.onNodeWithTag("line-period-Groceries-0-monthly").performScrollTo().tap()
        assertEquals(listOf("g-0" to null), periodCalls)
    }
}
