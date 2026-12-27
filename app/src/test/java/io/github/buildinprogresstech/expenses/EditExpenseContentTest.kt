package io.github.buildinprogresstech.expenses

import io.github.buildinprogresstech.expenses.core.ExpenseForm
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the add/edit screen shows for each state, and which callback each control fires. No app, no database. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class EditExpenseContentTest {
    @get:Rule val compose = createComposeRule()

    private val fired = mutableListOf<String>()
    private val changes = mutableListOf<ExpenseForm>()
    private val actions = EditExpenseActions(
        onChange = { changes += it }, onSave = { fired += "save" }, onCancel = { fired += "cancel" }, onDelete = { fired += "delete" },
    )
    private val today = LocalDate.of(2026, 11, 28)
    private val editing = EditExpenseUi(
        form = ExpenseForm("14.75", false, "Corner Cafe", "Dining", "2026-11-26", "Card", "Latte"),
        adding = false, currency = "CAD", home = "CAD", foreign = false, counted = 14.75, fxSource = "",
        categories = listOf("Groceries", "Dining", "Other"), today = today,
    )

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun show(ui: EditExpenseUi) = compose.setContent { Column(Modifier.height(900.dp)) { EditExpenseContent(ui, actions) } }

    @Test
    fun typingInDescriptionChangesOnlyTheDescription() {
        show(editing)

        compose.onNodeWithText("Latte").performTextInput("Big ")

        assertEquals(listOf(editing.form.copy(description = "Big Latte")), changes)
    }

    @Test
    fun saveAndCancelFire() {
        show(editing)

        compose.onNodeWithText("Save").assertIsEnabled().tap()
        compose.onNodeWithContentDescription("Cancel").assertIsEnabled().tap()

        assertEquals(listOf("save", "cancel"), fired)
    }

    @Test
    fun deleteFiresForAnExistingRow() {
        show(editing)

        compose.onNodeWithText("Edit expense").assertIsDisplayed()
        compose.onNodeWithText("🗑  Delete expense").performScrollTo().assertIsEnabled().tap()

        assertEquals(listOf("delete"), fired)
    }

    @Test
    fun busyShowsSavingAndTurnsEverythingOff() {
        show(editing.copy(busy = true))

        compose.onNodeWithText("Saving…").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Cancel").assertIsNotEnabled()
        compose.onNodeWithText("🗑  Delete expense").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun addingHasItsTitleAndNoDelete() {
        show(editing.copy(adding = true))

        compose.onNodeWithText("Add an expense").assertIsDisplayed()
        compose.onNodeWithText("Saved on this phone.").assertExists()
        compose.onNodeWithText("🗑  Delete expense").assertDoesNotExist()
    }

    @Test
    fun aSplitPartShowsTheNoteAndNoDelete() {
        show(editing.copy(isSplitPart = true))

        compose.onNodeWithText("This row is part of a split receipt.", substring = true).assertExists()
        compose.onNodeWithText("🗑  Delete expense").assertDoesNotExist()
    }

    @Test
    fun theErrorShows() {
        show(editing.copy(error = "Enter the amount, e.g. 45.20"))

        compose.onNodeWithText("Enter the amount, e.g. 45.20").assertIsDisplayed()
    }

    @Test
    fun theErrorIsSeenWithoutScrollingTheForm() {
        compose.setContent { Column(Modifier.height(300.dp)) { EditExpenseContent(editing.copy(error = "Enter the amount, e.g. 45.20"), actions) } }

        compose.onNodeWithText("Enter the amount, e.g. 45.20").assertIsDisplayed()
    }

    @Test
    fun aForeignRowAsksForTheHomeAmount() {
        show(editing.copy(currency = "JPY", foreign = true, counted = 13.80, fxSource = "fetched"))

        compose.onNodeWithText("Amount (JPY)").assertExists()
        compose.onNodeWithText("Home amount (CAD)").assertExists()
    }

    @Test
    fun todayChipIsSelectedOnlyForTodaysDate() {
        show(editing.copy(form = editing.form.copy(date = "2026-11-28")))

        compose.onNodeWithText("Today").assertIsSelected()
        compose.onNodeWithText("Yesterday").assertIsNotSelected()
        compose.onNodeWithText("Yesterday").tap()
        assertEquals(listOf(editing.form.copy(date = "2026-11-27")), changes)
    }

    @Test
    fun tappingACategoryChipPicksIt() {
        show(editing)

        compose.onNodeWithText("Groceries", substring = true).tap()

        assertEquals(listOf(editing.form.copy(category = "Groceries")), changes)
    }

    @Test
    fun theRefundSwitchTurnsRefundOn() {
        show(editing)

        compose.onNode(isToggleable()).assertIsOff().tap()

        assertEquals(listOf(editing.form.copy(refund = true)), changes)
    }

    @Test
    fun typingTheHomeAmountChangesOnlyIt() {
        show(editing.copy(currency = "JPY", foreign = true, counted = 13.80, fxSource = "fetched"))

        compose.onNodeWithText("Home amount (CAD)").performTextInput("14.57")

        assertEquals(listOf(editing.form.copy(homeText = "14.57")), changes)
    }
}
