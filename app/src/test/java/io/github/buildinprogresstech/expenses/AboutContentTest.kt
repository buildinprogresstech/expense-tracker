package io.github.buildinprogresstech.expenses

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.PRIVACY_URL
import io.github.buildinprogresstech.expenses.core.SOURCE_URL
import io.github.buildinprogresstech.expenses.core.SUPPORT_URL
import io.github.buildinprogresstech.expenses.core.TESTER_GUIDE_URL
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The About section: version, Send feedback, links, and the Support row only when Google Play didn't install the app. No app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class AboutContentTest {
    @get:Rule val compose = createComposeRule()

    private val opened = mutableListOf<String>()
    private var feedback = 0

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private fun show(showSupport: Boolean = false, status: String? = null) = compose.setContent {
        AboutContent(
            AboutUi("1.2.3 (1203)", "Installed from GitHub or another source", showSupport, status),
            AboutActions(onFeedback = { feedback++ }, onOpen = { opened += it }),
        )
    }

    @Test
    fun showsTheVersionAndSource() {
        show()

        compose.onNodeWithTag("about-version").assertTextEquals("Sumslip 1.2.3 (1203)")
        compose.onNodeWithText("Installed from GitHub or another source").assertIsDisplayed()
        compose.onNodeWithTag("about-status").assertDoesNotExist()
    }

    @Test
    fun sendFeedbackCallsItsCallback() {
        show()

        compose.onNodeWithTag("about-feedback").tap()
        assertEquals(1, feedback)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun theFallbackShowsTheAddress() {
        show(status = "No email app found. Write to support@buildinprogress.ca")

        compose.onNodeWithText("support@buildinprogress.ca", substring = true).assertIsDisplayed()
    }

    @Test
    fun supportRowOpensTheSupportPage() {
        show(showSupport = true)

        compose.onNodeWithText("Support Sumslip ♥").tap()
        assertEquals(listOf(SUPPORT_URL), opened)
    }

    @Test
    fun noSupportTextAtAllWhenHidden() {
        show(showSupport = false)

        compose.onNodeWithText("Source code on GitHub").assertIsDisplayed()
        compose.onNodeWithText("Support", substring = true).assertDoesNotExist()
        compose.onNodeWithText("support", substring = true).assertDoesNotExist()
    }

    @Test
    fun theLinksOpenGuideSourceAndPrivacy() {
        show()

        compose.onNodeWithTag("about-guide").tap()
        compose.onNodeWithText("Source code on GitHub").tap()
        compose.onNodeWithTag("about-privacy").tap()
        assertEquals(listOf(TESTER_GUIDE_URL, SOURCE_URL, PRIVACY_URL), opened)
        assertEquals(0, feedback)
    }

    @Test
    fun aBlankVersionShowsJustTheName() {
        compose.setContent { AboutContent(AboutUi("", "Installed from GitHub or another source", false), AboutActions()) }

        compose.onNodeWithTag("about-version").assertTextEquals("Sumslip")
    }
}
