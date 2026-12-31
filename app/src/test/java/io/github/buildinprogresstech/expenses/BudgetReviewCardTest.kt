package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.OverBudget
import io.github.buildinprogresstech.expenses.core.ReviewChoice
import io.github.buildinprogresstech.expenses.core.ReviewItem
import io.github.buildinprogresstech.expenses.core.Slack
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.YearMonth

/** The review card without the app: sources, shortfall and total-budget lines, yearly amounts, Set and Keep. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BudgetReviewCardTest {
    @get:Rule val compose = createComposeRule()

    private val transportSlack = Slack("Transport", 200.0, 95.0, 100.0)

    private val diningItem = ReviewItem(
        over = OverBudget(
            "Dining",
            BudgetPlan(500.0),
            listOf(YearMonth.of(2026, 9), YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
            listOf(640.0, 655.0, 612.0),
            typical = 640.0,
            suggested = 640.0,
        ),
        slacks = listOf(transportSlack),
        savings = emptyList(),
        preselected = ReviewChoice.FromCategory(transportSlack),
    )

    private fun show(
        item: ReviewItem = diningItem,
        left: Double? = 197.0,
        totalPlanned: Double = 800.0,
        onSet: (Map<String, Double>) -> Unit = {},
        onKeep: (String) -> Unit = {},
    ) {
        compose.setContent {
            ExpenseTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    BudgetReviewCard(
                        item = item,
                        left = left,
                        totalPlanned = totalPlanned,
                        monthLabels = listOf("Sep", "Oct", "Nov"),
                        onSet = onSet,
                        onKeep = onKeep,
                    )
                }
            }
        }
    }

    @Test
    fun preselectedSourceShowsLeftToSave() {
        show(left = 197.0)
        compose.onNodeWithText("Left to save $197.00 → $157.00 a month").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun onlyRaiseWithTooLittleLeftShowsShortLine() {
        show(left = 100.0)
        compose.onNodeWithTag("review-only-Dining").performScrollTo().performClick()
        compose.onNodeWithText("Short $40.00 a month").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun setCallsOnSetWithOverAndSourceChanges() {
        var got: Map<String, Double>? = null
        show(left = 197.0, onSet = { got = it })
        compose.onNodeWithTag("review-set-Dining").performScrollTo().performClick()
        assertEquals(mapOf("Dining" to 640.0, "Transport" to 100.0), got)
    }

    @Test
    fun keepCallsOnKeepWithCategory() {
        var got: String? = null
        show(onKeep = { got = it })
        compose.onNodeWithTag("review-keep-Dining").performScrollTo().performClick()
        assertEquals("Dining", got)
    }

    @Test
    fun noIncomeShowsTotalBudgetAndIncomeHint() {
        show(left = null, totalPlanned = 800.0)
        compose.onNodeWithText("Total budget $800.00 → $840.00 a month").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Add your income below to see what's left to save.").assertIsDisplayed()
    }

    @Test
    fun yearlyItemShowsSetAmountPerYear() {
        val start = YearMonth.of(2025, 12)
        val yearly = ReviewItem(
            over = OverBudget(
                "Travel",
                BudgetPlan(3200.0, BudgetPeriod.YEARLY),
                List(12) { start.plusMonths(it.toLong()) },
                List(12) { 340.0 },
                typical = 4120.0,
                suggested = 4150.0,
            ),
            slacks = emptyList(),
            savings = emptyList(),
            preselected = ReviewChoice.OnlyRaise,
        )
        show(item = yearly)
        compose.onNodeWithText("Set $4,150.00 a year").performScrollTo().assertIsDisplayed()
    }
}
