package io.github.buildinprogresstech.expenses

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.material3.Text
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.CategoryStyle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The category editor without the app: which callback each tap fires, and what each state shows. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class CategoryEditorContentTest {
    @get:Rule val compose = createComposeRule()

    private val fired = mutableListOf<String>()
    private val actions = CategoryEditorActions(
        onAdd = { fired += "add:$it" }, onMove = { c, d -> fired += "move:$c:$d" }, onRemove = { fired += "remove:$it" },
        onPickEmoji = { c, e -> fired += "emoji:$c:$e" }, onSaveHint = { c, h -> fired += "hint:$c:$h" },
        onExpand = { fired += "expand:$it" }, onOpenPicker = { fired += "picker:$it" },
    )
    private val state = CategoryEditorState(
        categories = listOf("Groceries", "Baby", "Other"),
        styles = mapOf("baby" to CategoryStyle("👶", "diapers")),
    )

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun show(s: CategoryEditorState) = compose.setContent { CategoryEditorContent(s, actions) }

    @Test
    fun rowsShowTheirEmojiAndTappingOneOpensItsPicker() {
        show(state)
        compose.onNodeWithText("👶").assertIsDisplayed()
        compose.onNodeWithText("🛒").assertIsDisplayed()   // built-in default
        compose.onNodeWithText("hint: diapers").assertIsDisplayed()
        compose.onNodeWithTag("emoji-Baby").tap()
        assertEquals(listOf("picker:Baby"), fired)
    }

    @Test
    fun theOpenPickerPicksAnEmojiOrTheDefault() {
        show(state.copy(pickerFor = "Baby"))
        compose.onNodeWithTag("pick-🍼").tap()
        compose.onNodeWithTag("emoji-default").tap()
        assertEquals(listOf("emoji:Baby:🍼", "emoji:Baby:"), fired)
    }

    @Test
    fun anExpandedRowSavesAndClearsItsHint() {
        show(state.copy(expanded = "Baby"))
        compose.onNodeWithTag("hint-Baby").performTextReplacement("diapers, formula")
        compose.onNodeWithText("Save hint").tap()
        compose.onNodeWithText("Clear").tap()
        assertEquals(listOf("hint:Baby:diapers, formula", "hint:Baby:"), fired)
    }

    @Test
    fun otherCantBeRemovedAndTheEndsCantMovePastTheList() {
        show(state)
        val removes = compose.onAllNodesWithText("✕")
        removes[2].assertIsNotEnabled()
        removes[1].tap()
        compose.onAllNodesWithText("↑")[0].assertIsNotEnabled()
        compose.onAllNodesWithText("↓")[2].assertIsNotEnabled()
        assertEquals(listOf("remove:Baby"), fired)
    }

    @Test
    fun addingFiresWithTheTypedName() {
        show(state)
        compose.onNodeWithText("Add").assertIsNotEnabled()
        compose.onNodeWithText("New category").performTextInput("Pets")
        compose.onNodeWithText("Add").tap()
        assertEquals(listOf("add:Pets"), fired)
    }

    @Test
    fun theUsersPickShowsEverywhereThroughTheCompositionLocal() {
        compose.setContent {
            CompositionLocalProvider(LocalCategoryStyles provides mapOf("groceries" to CategoryStyle("🍕"))) {
                Text(categoryEmoji("Groceries") + categoryEmoji("Baby"))
            }
        }
        compose.onNodeWithText("🍕🧾").assertIsDisplayed()
    }
}
