package io.github.buildinprogresstech.expenses

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** First-run setup: the frame on plain state (no app), and once through the real screen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SetupScreenTest {
    @get:Rule val compose = createComposeRule()

    /** The frame with a marker in place of each editor, and the state the screen would keep. */
    private fun frame(startAt: Int = 0, restored: Boolean = false, onDone: () -> Unit = {}) {
        compose.setContent {
            var step by remember { mutableIntStateOf(startAt) }
            SetupContent(
                step, restored,
                onBack = { step-- }, onNext = { step++ }, onDone = onDone,
                geminiKey = { Text("[key editor]") },
                restore = { Text("[restore editor]") },
                region = { Text("[region editor]") },
                currency = { Text("[currency editor]") },
                categories = { Text("[category editor]") },
            )
        }
    }

    @Test
    fun theFrameWalksThroughThreeStepsShowingEachEditor() {
        frame()

        compose.onNodeWithText("Step 1 of 3").assertIsDisplayed()
        compose.onNodeWithText("Welcome").assertIsDisplayed()
        compose.onNodeWithText("[key editor]").assertExists()
        compose.onNodeWithText("[restore editor]").assertExists()
        compose.onNodeWithText("Back").assertDoesNotExist()

        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Step 2 of 3").assertIsDisplayed()
        compose.onNodeWithText("[region editor]").assertExists()
        compose.onNodeWithText("[currency editor]").assertExists()

        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Step 3 of 3").assertIsDisplayed()
        compose.onNodeWithText("[category editor]").assertExists()
        compose.onNodeWithText("Done").assertIsDisplayed()

        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Step 2 of 3").assertIsDisplayed()
    }

    @Test
    fun doneOnTheLastStepFinishesSetup() {
        var done = 0
        frame(startAt = 2, onDone = { done++ })

        compose.onNodeWithText("Done").performClick()
        assertEquals(1, done)
    }

    @Test
    fun afterARestoreOnlyTheKeyIsAskedForAndDoneFinishes() {
        var done = 0
        frame(restored = true, onDone = { done++ })

        compose.onNodeWithText("Backup restored").assertIsDisplayed()
        compose.onNodeWithText("[key editor]").assertExists()
        compose.onNodeWithText("[restore editor]").assertDoesNotExist()
        compose.onNodeWithText("Step 1 of 3").assertDoesNotExist()
        compose.onNodeWithText("Back").assertDoesNotExist()

        compose.onNodeWithText("Done").performClick()
        assertEquals(1, done)
    }

    @Test
    fun theRealScreenShowsTheWelcomeStepWithItsEditors() {
        val app = ApplicationProvider.getApplicationContext<ExpenseApp>()
        compose.setContent { SetupScreen(app) }

        compose.onNodeWithText("Step 1 of 3").assertIsDisplayed()
        compose.onNodeWithText("Connect Google Drive").assertExists()
        compose.onNodeWithText("Gemini API key").assertExists()

        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Step 2 of 3").assertIsDisplayed()
        compose.onNodeWithText("Tax and currency").assertIsDisplayed()
    }
}
