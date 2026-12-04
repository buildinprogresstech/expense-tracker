package io.github.buildinprogresstech.expenses

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** First-run setup, driven through the real screen on Robolectric. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SetupScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun setupWalksThroughThreeStepsAndOffersRestore() {
        val app = ApplicationProvider.getApplicationContext<ExpenseApp>()
        compose.setContent { SetupScreen(app) }

        compose.onNodeWithText("Step 1 of 3").assertIsDisplayed()
        compose.onNodeWithText("Welcome").assertIsDisplayed()
        compose.onNodeWithText("Connect Google Drive").assertExists()

        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Step 2 of 3").assertIsDisplayed()
        compose.onNodeWithText("Tax and currency").assertIsDisplayed()

        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Step 3 of 3").assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed()

        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Step 2 of 3").assertIsDisplayed()
    }
}
