package io.github.buildinprogresstech.expenses

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.GeminiModelInfo
import io.github.buildinprogresstech.expenses.core.UsageRow
import io.github.buildinprogresstech.expenses.core.summarizeUsage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

/** What the model picker and the usage block show, and what they send back. Made-up data only. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class GeminiSettingsUiTest {
    @get:Rule val compose = createComposeRule()

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    private val models = listOf(GeminiModelInfo("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite"), GeminiModelInfo("gemini-3.1-flash-lite", "Gemini 3.1 Flash-Lite"))

    @Test
    fun theSavedModelShowsAndPickingAnotherSendsItsId() {
        val picked = mutableListOf<String>()
        compose.setContent { ModelPickerContent(ModelPickerUi("gemini-3.5-flash-lite", models)) { picked += it } }

        compose.onNodeWithText("Gemini 3.5 Flash-Lite (gemini-3.5-flash-lite) · recommended  ▾").assertIsDisplayed().tap()
        compose.onNodeWithText("Gemini 3.1 Flash-Lite (gemini-3.1-flash-lite)").tap()
        assertEquals(listOf("gemini-3.1-flash-lite"), picked)
    }

    @Test
    fun aSavedModelGeminiNoLongerListsIsFlagged() {
        compose.setContent { ModelPickerContent(ModelPickerUi("gemini-2.0-flash", models)) {} }
        compose.onNodeWithText("gemini-2.0-flash · ⚠ not offered any more  ▾").assertIsDisplayed()
    }

    @Test
    fun withoutTheListTheSavedAndTheRecommendedModelsAreStillThere() {
        val picked = mutableListOf<String>()
        compose.setContent { ModelPickerContent(ModelPickerUi("gemini-3.1-flash-lite", loadFailed = true)) { picked += it } }
        compose.onNodeWithText("Couldn't load the list of models; showing the saved one and the recommended one.").assertIsDisplayed()
        compose.onNodeWithText("gemini-3.1-flash-lite  ▾").tap()
        compose.onNodeWithText("gemini-3.5-flash-lite · recommended").tap()
        assertEquals(listOf("gemini-3.5-flash-lite"), picked)
    }

    private val now = Instant.parse("2026-12-13T20:00:00Z")

    @Test
    fun usageShowsTodayAndTheMonthAndOpensTheLimitsPage() {
        var opened = 0
        val rows = listOf(
            UsageRow(LocalDate.of(2026, 12, 13), "gemini-3.5-flash", 6, 0, 9_200, 1_400),
            UsageRow(LocalDate.of(2026, 12, 2), "gemini-3.5-flash", 14, 0, 21_000, 3_300),
        )
        compose.setContent { GeminiUsageContent(GeminiUsageUi(summarizeUsage(rows, now), "00:00")) { opened++ } }

        compose.onNodeWithText("gemini-3.5-flash · 6 requests · 9,200 input tokens · 1,400 output tokens").assertIsDisplayed()
        compose.onNodeWithText("gemini-3.5-flash · 20 requests · 30,200 input tokens · 4,700 output tokens").assertIsDisplayed()
        compose.onNodeWithText("See your limits in AI Studio").tap()
        assertEquals(1, opened)
    }

    @Test
    fun aDailyLimitIsShownWithItsNumberAndTheResetTime() {
        val rows = listOf(UsageRow(LocalDate.of(2026, 12, 13), "gemini-3.5-flash", 21, 1, 32_000, 4_800, dailyLimitHit = true, dailyLimit = 20))
        compose.setContent { GeminiUsageContent(GeminiUsageUi(summarizeUsage(rows, now), "03:00")) {} }
        compose.onNodeWithText("⚠ Daily limit reached for gemini-3.5-flash (20 requests a day). Receipts will be read after 03:00, or choose another model.").assertIsDisplayed()
    }

    @Test
    fun noUseSaysSo() {
        compose.setContent { GeminiUsageContent(GeminiUsageUi(summarizeUsage(emptyList(), now), "00:00")) {} }
        compose.onNodeWithText("Nothing sent to Gemini yet this month.").assertIsDisplayed()
    }
}
