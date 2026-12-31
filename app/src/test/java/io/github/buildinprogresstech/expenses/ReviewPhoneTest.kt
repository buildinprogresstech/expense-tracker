package io.github.buildinprogresstech.expenses

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.buildinprogresstech.expenses.core.Backup
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

/** Budget review phone-only preferences on the real ExpenseApp. All data is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ReviewPhoneTest {
    private lateinit var app: ExpenseApp
    private val prefs by lazy { app.getSharedPreferences("ui", Context.MODE_PRIVATE) }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        prefs.edit().clear().apply()
        app.loadReviewPhone()
    }

    @Test
    fun keepBudgetHidesCategoryForThreeMonths() {
        app.keepBudget("Dining", LocalDate.of(2026, 12, 10))
        assertEquals(mapOf("dining" to "2027-03-10"), app.reviewPhone.value.hidden)
        // SharedPreferences.apply() is synchronous for in-memory reads, also under Robolectric.
        assertEquals("2027-03-10", prefs.getString("review.keep.dining", null))
    }

    @Test
    fun reviewLaterStoresCurrentMonth() {
        app.reviewLater(LocalDate.of(2026, 12, 10))
        assertEquals(YearMonth.of(2026, 12), app.reviewPhone.value.laterMonth)
    }

    @Test
    fun dismissPlanNudgeSetsFlag() {
        app.dismissPlanNudge()
        assertTrue(app.reviewPhone.value.nudgeDismissed)
    }

    @Test
    fun expiredKeepEntryIsRemovedOnLoad() {
        prefs.edit().putString("review.keep.dining", "2026-12-10").putString("review.keep.groceries", "not-a-date").apply()
        app.loadReviewPhone(LocalDate.of(2026, 12, 10))
        assertTrue(app.reviewPhone.value.hidden.isEmpty())
        assertTrue(!prefs.contains("review.keep.dining"))
        assertTrue(!prefs.contains("review.keep.groceries"))
    }

    @Test
    fun restoreLeavesPhonePrefsUnchanged() = runBlocking {
        app.keepBudget("Dining", LocalDate.of(2026, 12, 10))
        app.reviewLater(LocalDate.of(2026, 12, 10))
        app.dismissPlanNudge()
        val before = app.reviewPhone.value

        val backup = Backup(
            createdAt = "2026-12-10T12:00:00Z",
            meta = mapOf("budget.reviewThreshold" to "off"),
        )
        app.expenses.restore(backup)

        assertEquals(before, app.reviewPhone.value)
        assertEquals("2027-03-10", prefs.getString("review.keep.dining", null))
        assertEquals("2026-12", prefs.getString("review.laterMonth", null))
        assertTrue(prefs.getBoolean("plan.nudgeDismissed", false))
    }
}
