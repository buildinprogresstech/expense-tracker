package io.github.buildinprogresstech.expenses

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The About section: the version it shows, what each button reports, and the no-email fallback. No app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class AboutContentTest {
    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val on = AboutActions({ calls += "feedback" }, { calls += "guide" }, { calls += "privacy" })
    private val ui = AboutUi("Sumslip 9.8.7 (987)", "Installed from Google Play")

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    @Test
    fun showsTheVersionAndWhereItWasInstalledFrom() {
        compose.setContent { AboutContent(ui, on) }

        compose.onNodeWithTag("about-version").assertTextEquals("Sumslip 9.8.7 (987)")
        compose.onNodeWithTag("about-source").assertTextEquals("Installed from Google Play")
    }

    @Test
    fun eachButtonCallsItsCallback() {
        compose.setContent { AboutContent(ui, on) }

        compose.onNodeWithTag("about-feedback").tap()
        compose.onNodeWithTag("about-guide").tap()
        compose.onNodeWithTag("about-privacy").tap()
        assertEquals(listOf("feedback", "guide", "privacy"), calls)
    }

    @Test
    fun theFallbackShowsTheAddressOnlyWhenThereIsNoEmailApp() {
        val state = androidx.compose.runtime.mutableStateOf(ui)
        compose.setContent { AboutContent(state.value, on) }
        compose.onNodeWithTag("about-no-email").assertDoesNotExist()

        state.value = ui.copy(noEmailApp = true)
        compose.onNodeWithTag("about-no-email").assertIsDisplayed().assertTextContains("support@buildinprogress.ca", substring = true)
    }
}
