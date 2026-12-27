package io.github.buildinprogresstech.expenses

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the Gemini key editor shows for each state, and which callback each button fires. No app, no network. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class GeminiKeyContentTest {
    @get:Rule val compose = createComposeRule()

    // Made-up key for tests, not a real credential; split so secret scanners don't flag it.
    private val FAKE_KEY = "AIza" + "FAKE_TEST_KEY_NOT_REAL_000000000000"

    private val fired = mutableListOf<String>()
    private val actions = GeminiKeyActions(
        onSave = { fired += "save" }, onRemove = { fired += "remove" }, onPaste = { fired += "paste" }, onGetKey = { fired += "getKey" },
    )

    /** Clicks by the semantics action: at the test window's size, a tap at a button's position can land on a neighbour. */
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun show(ui: GeminiKeyUi) = compose.setContent { GeminiKeyContent(ui, actions) }

    @Test
    fun withNoKeyTheStepsAndTheGetButtonShow() {
        show(GeminiKeyUi())

        compose.onNodeWithText("It's free and needs no card.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Get a free key").tap()
        assertEquals(listOf("getKey"), fired)
    }

    @Test
    fun pasteFiresItsCallback() {
        show(GeminiKeyUi())

        compose.onNodeWithText("Paste").assertIsEnabled().tap()
        assertEquals(listOf("paste"), fired)
    }

    @Test
    fun withAKeySavedTheStepsAreHiddenAndRemoveShows() {
        show(GeminiKeyUi(key = FAKE_KEY, saved = FAKE_KEY))

        compose.onNodeWithText("It's free and needs no card.", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Get a free key").assertDoesNotExist()
        compose.onNodeWithText("Paste").assertExists()
        compose.onNodeWithText("Remove").tap()
        assertEquals(listOf("remove"), fired)
    }

    @Test
    fun saveKeyIsOffWithAnEmptyField() {
        show(GeminiKeyUi())

        compose.onNodeWithText("Save key").assertIsNotEnabled()
    }

    @Test
    fun whileBusyPasteAndSaveAreOff() {
        show(GeminiKeyUi(key = FAKE_KEY, busy = true, status = "Checking the key…"))

        compose.onNodeWithText("Checking the key…").assertIsDisplayed()
        compose.onNodeWithText("Save key").assertIsNotEnabled()
        compose.onNodeWithText("Paste").assertIsNotEnabled()
    }
}
