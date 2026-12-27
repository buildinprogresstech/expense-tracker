package io.github.buildinprogresstech.expenses

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Appearance picker: which segment is selected and what each tap reports. No app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ThemeContentTest {
    @get:Rule val compose = createComposeRule()

    private val picked = mutableListOf<ThemeMode>()

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    @Test
    fun tappingEachSegmentReportsItsMode() {
        compose.setContent { ThemeContent(ThemeMode.SYSTEM) { picked += it } }

        compose.onNodeWithTag("theme-dark").tap()
        compose.onNodeWithTag("theme-light").tap()
        compose.onNodeWithTag("theme-system").tap()
        assertEquals(listOf(ThemeMode.DARK, ThemeMode.LIGHT, ThemeMode.SYSTEM), picked)
    }

    @Test
    fun theSelectedSegmentFollowsTheMode() {
        compose.setContent { ThemeContent(ThemeMode.DARK) {} }

        compose.onNodeWithTag("theme-dark").assertIsSelected()
        compose.onNodeWithTag("theme-light").assertIsNotSelected()
        compose.onNodeWithTag("theme-system").assertIsNotSelected()
    }
}
