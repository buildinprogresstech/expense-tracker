package io.github.buildinprogresstech.expenses

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Settings list: rows show their summaries, tapping opens the page, and the summary texts match the settings. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SettingsListContentTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun rowsShowTheirSummaries() {
        compose.setContent {
            ExpenseTheme { SettingsListContent(SampleData.settingsSummary, {}, {}) }
        }

        for (page in SettingsPage.entries) {
            compose.onAllNodesWithText(page.title)[0].assertExists()
            compose.onAllNodesWithText(SampleData.settingsSummary.of(page))[0].assertExists()
        }
        compose.onAllNodesWithText("Key saved · gemini-3.5-flash-lite")[0].assertExists()
        compose.onAllNodesWithText("CAD · rates fetched automatically")[0].assertExists()
    }

    @Test
    fun tappingARowOpensItsPage() {
        val opened = mutableListOf<SettingsPage>()
        compose.setContent {
            ExpenseTheme { SettingsListContent(SampleData.settingsSummary, {}, { opened += it }) }
        }

        compose.onNodeWithTag("settings-currency").performScrollTo().performClick()
        compose.onNodeWithTag("settings-backups").performScrollTo().performClick()

        assertEquals(listOf(SettingsPage.CURRENCY, SettingsPage.BACKUPS), opened)
    }

    @Test
    fun settingsSummaryTexts() {
        assertEquals("No key yet: receipts wait for one", settingsSummary(AppSettings(), false, 9, true, ThemeMode.SYSTEM, "1", "UTC").gemini)
        assertEquals("Kept always", settingsSummary(AppSettings().copy(photoDays = 0), true, 9, true, ThemeMode.SYSTEM, "1", "UTC").photos)
        assertEquals(
            "Kept 1 day",
            settingsSummary(AppSettings().copy(photoDays = 1, autoPhotoCleanup = false), true, 9, true, ThemeMode.SYSTEM, "1", "UTC").photos,
        )
        assertEquals(
            "Kept 30 days",
            settingsSummary(AppSettings().copy(photoDays = 30, autoPhotoCleanup = false), true, 9, true, ThemeMode.SYSTEM, "1", "UTC").photos,
        )
        assertEquals("1 category", settingsSummary(AppSettings(), true, 1, true, ThemeMode.SYSTEM, "1", "UTC").categories)
        assertTrue(settingsSummary(SampleData.named, true, 9, true, ThemeMode.SYSTEM, "1", "UTC").taxRegion.startsWith("Washington, USA · "))
        assertEquals(
            "CAD · typed rates only",
            settingsSummary(AppSettings().copy(fxAuto = false), true, 9, true, ThemeMode.SYSTEM, "1", "UTC").currency,
        )
        assertEquals("Google Drive or a file", settingsSummary(AppSettings(), true, 9, false, ThemeMode.SYSTEM, "1", "UTC").backups)
        assertEquals("Sumslip", settingsSummary(AppSettings(), true, 9, true, ThemeMode.SYSTEM, "", "UTC").about)
    }
}
