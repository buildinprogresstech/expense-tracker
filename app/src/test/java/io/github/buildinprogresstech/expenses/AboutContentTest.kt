package io.github.buildinprogresstech.expenses

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.PRIVACY_URL
import io.github.buildinprogresstech.expenses.core.SOURCE_URL
import io.github.buildinprogresstech.expenses.core.SUPPORT_URL
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The About section: the Support row is there only when Google Play didn't install the app. No app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class AboutContentTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableListOf<String>()

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    @Test
    fun supportRowOpensTheSupportPage() {
        compose.setContent { AboutContent("1.2.3", true) { opened += it } }

        compose.onNodeWithText("Sumslip 1.2.3").assertIsDisplayed()
        compose.onNodeWithText("Support Sumslip ♥").tap()
        assertEquals(listOf(SUPPORT_URL), opened)
    }

    @Test
    fun noSupportTextAtAllWhenHidden() {
        compose.setContent { AboutContent("1.2.3", false) { opened += it } }

        compose.onNodeWithText("Source code on GitHub").assertIsDisplayed()
        compose.onNodeWithText("Support", substring = true).assertDoesNotExist()
        compose.onNodeWithText("support", substring = true).assertDoesNotExist()
    }

    @Test
    fun theLinksOpenSourceAndPrivacy() {
        compose.setContent { AboutContent("1.2.3", false) { opened += it } }

        compose.onNodeWithText("Source code on GitHub").tap()
        compose.onNodeWithText("Privacy").tap()
        assertEquals(listOf(SOURCE_URL, PRIVACY_URL), opened)
    }

    @Test
    fun aBlankVersionShowsJustTheName() {
        compose.setContent { AboutContent("", false) {} }

        compose.onNodeWithText("Sumslip", substring = false).assertIsDisplayed()
    }
}
