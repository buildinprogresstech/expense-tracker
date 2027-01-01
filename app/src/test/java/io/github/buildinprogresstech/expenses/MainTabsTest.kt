package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The bottom bar tabs and Add sheet: tab switching, per-tab saved state, Add callback and sheet rows. No app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class MainTabsTest {
    @get:Rule val compose = createComposeRule()

    private var adds = 0

    @Composable
    private fun Counter(name: String) {
        var n by rememberSaveable { mutableIntStateOf(0) }
        Text(
            text = "$name $n",
            modifier = Modifier.testTag("count-$name").clickable { n++ },
        )
    }

    private fun showTabs() = compose.setContent {
        var tab by remember { mutableStateOf(MainTab.HOME) }
        val states = rememberSaveableStateHolder()
        MainTabsContent(
            tab = tab,
            onSelect = { tab = it },
            onAdd = { adds++ },
            states = states,
            home = { Counter("home") },
            planner = { Counter("planner") },
        )
    }

    @Test
    fun tabsSwitchContent() {
        showTabs()

        compose.onNodeWithText("home 0").assertIsDisplayed()
        compose.onNodeWithTag("tab-planner").performClick()
        compose.onNodeWithText("planner 0").assertIsDisplayed()
        compose.onNodeWithText("home 0").assertDoesNotExist()
        compose.onNodeWithTag("tab-home").performClick()
        compose.onNodeWithText("home 0").assertIsDisplayed()
    }

    @Test
    fun eachTabKeepsItsState() {
        showTabs()

        repeat(2) { compose.onNodeWithTag("count-home").performClick() }
        compose.onNodeWithText("home 2").assertIsDisplayed()

        compose.onNodeWithTag("tab-planner").performClick()
        compose.onNodeWithTag("count-planner").performClick()
        compose.onNodeWithText("planner 1").assertIsDisplayed()

        compose.onNodeWithTag("tab-home").performClick()
        compose.onNodeWithText("home 2").assertIsDisplayed()

        compose.onNodeWithTag("tab-planner").performClick()
        compose.onNodeWithText("planner 1").assertIsDisplayed()
    }

    @Test
    fun addCallsOnAdd() {
        showTabs()

        compose.onNodeWithTag("tab-add").performClick()
        assertEquals(1, adds)
        compose.onNodeWithText("home 0").assertIsDisplayed()
        compose.onNodeWithTag("tab-home").assertIsSelected()
    }

    @Test
    fun selectedTabIsMarked() {
        showTabs()

        compose.onNodeWithTag("tab-home").assertIsSelected()
        compose.onNodeWithTag("tab-planner").assertIsNotSelected()
    }

    @Test
    fun addSheetRowsCallTheirActions() {
        val calls = mutableListOf<String>()
        compose.setContent {
            AddSheetContent(
                onScan = { calls += "scan" },
                onPick = { calls += "pick" },
                onType = { calls += "type" },
            )
        }

        compose.onNodeWithText("Add an expense").assertIsDisplayed()
        compose.onNodeWithText("Scan a receipt").assertIsDisplayed()
        compose.onNodeWithText("Choose a photo or PDF").assertIsDisplayed()
        compose.onNodeWithText("Type it in").assertIsDisplayed()

        compose.onNodeWithTag("add-scan").performClick()
        compose.onNodeWithTag("add-pick").performClick()
        compose.onNodeWithTag("add-type").performClick()
        assertEquals(listOf("scan", "pick", "type"), calls)
    }
}
