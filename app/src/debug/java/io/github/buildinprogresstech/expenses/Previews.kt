package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import android.content.res.Configuration
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.ReviewChoice
import io.github.buildinprogresstech.expenses.core.ThemeMode

/**
 * One composable per screen piece, shared by the @Previews below and the screenshot test (ScreenshotTest.kt),
 * so what Android Studio shows is what the PNGs show. [tall] holds the lined Budget plan pages, captured in a
 * 4000dp-tall window.
 */
object Gallery {
    val items: List<Pair<String, @Composable () -> Unit>> = listOf(
        "summary" to { SummaryCard(SampleData.month, 482.2, 600.0, 390.0, 7) },
        "pie" to { CategoryPie(SampleData.spend) {} },
        "budgets" to { BudgetBars(SampleData.spend) {} },
        "trend" to { TrendChart(SampleData.data, listOf(SampleData.month.minusMonths(2), SampleData.month.minusMonths(1), SampleData.month), SampleData.month, "CAD") {} },
        "expense-rows" to { Column { SampleData.expenses.forEach { ExpenseRow(it, "CAD") {} } } },
        "expense-rows-foreign" to { Column { SampleData.expenses.filter { it.currency != "CAD" }.forEach { ExpenseRow(it, "CAD") {} } } },
        "home-amount-field" to { Column { HomeAmountField("CAD", "", {}, 13.80, "fetched"); HomeAmountField("CAD", "14.57", {}, 14.57, "manual"); HomeAmountField("CAD", "", {}, null, "") } },
        "fx-waiting-note" to { WaitingNote(1) {} },
        "status-reading" to { StatusPill(SampleData.queue) {} },
        "status-failed" to { StatusPill(QueueState(failed = 1)) {} },
        "region-listed" to { RegionContent(AppSettings(), null, {}) {} },
        "region-other" to { RegionContent(SampleData.named, null, {}) {} },
        "fx-default" to { FxContent(AppSettings(), listOf("JPY", "VND"), 2, null, {}) {} },
        "fx-typed" to { FxContent(AppSettings(fxAuto = false, fxManual = mapOf("VND" to 0.000054)), listOf("JPY", "VND"), 0, null, {}) {} },
        "region-error" to { RegionContent(SampleData.named, "⚠ The reduced rate can't be more than the full rate", {}) {} },
        "backups-not-connected" to { Column { BackupEditorContent(BackupUi(connected = false), BackupActions()) } },
        "backups-connected" to { Column { BackupEditorContent(BackupUi(connected = true, last = "Last backup: Nov 20, 2026 09:00"), BackupActions()) } },
        "backups-busy" to { Column { BackupEditorContent(BackupUi(connected = true, busy = true, status = "Backing up…"), BackupActions()) } },
        "backups-sign-in-needed" to { Column { BackupEditorContent(BackupUi(connected = true, signInNeeded = true), BackupActions()) } },
        "backups-file-saved" to { Column { BackupEditorContent(BackupUi(connected = false, fileStatus = "✓ Saved sumslip-backup-2027-01-01.json.gz (142 expenses)", fileSaved = true), BackupActions()) } },
        "backups-file-refused" to { Column { BackupEditorContent(BackupUi(connected = true, last = "Last backup: Nov 20, 2026 09:00", fileStatus = "✗ This isn't a backup file from this app. Nothing was changed."), BackupActions()) } },
        "backups-first-run" to { Column { BackupEditorContent(BackupUi(connected = false, firstRun = true), BackupActions()) } },
        "category-editor" to { Column { CategoryEditorContent(SampleData.categoryEditor, CategoryEditorActions()) } },
        "category-editor-hint" to { Column { CategoryEditorContent(SampleData.categoryEditorExpanded, CategoryEditorActions()) } },
        "category-editor-refused" to { Column { CategoryEditorContent(SampleData.categoryEditorRefused, CategoryEditorActions()) } },
        "emoji-grid" to { EmojiGrid("👶", "Baby") {} },
        "model-picker" to { Column { ModelPickerContent(ModelPickerUi("gemini-3.5-flash", SampleData.models), {}) } },
        "model-picker-offline" to { Column { ModelPickerContent(ModelPickerUi("gemini-3.1-flash-lite", loadFailed = true), {}) } },
        "gemini-usage" to { Column { GeminiUsageContent(SampleData.usage) {} } },
        "gemini-usage-daily-limit" to { Column { GeminiUsageContent(SampleData.usageDailyLimit) {} } },
        "edit-expense" to { Column(Modifier.height(720.dp)) { EditExpenseContent(SampleData.editExpense, EditExpenseActions()) } },
        "edit-expense-foreign" to { Column(Modifier.height(720.dp)) { EditExpenseContent(SampleData.editExpenseForeign, EditExpenseActions()) } },
        "add-expense-error" to { Column(Modifier.height(720.dp)) { EditExpenseContent(SampleData.addExpenseError, EditExpenseActions()) } },
        "gemini-key-empty" to { Column { GeminiKeyContent(SampleData.keyEmpty, GeminiKeyActions()) } },
        "gemini-key-saved" to { Column { GeminiKeyContent(SampleData.keySaved, GeminiKeyActions()) } },
        "gemini-key-refused" to { Column { GeminiKeyContent(SampleData.keyRefused, GeminiKeyActions()) } },
        "theme-picker" to { Column { ThemeContent(ThemeMode.SYSTEM) {} } },
        "theme-picker-dark" to { Dark { Column { ThemeContent(ThemeMode.DARK) {} } } },
        "about" to { Column { AboutContent(AboutUi("1.2.3 (1203)", "Installed from GitHub or another source", true), AboutActions()) } },
        "about-play" to { Column { AboutContent(AboutUi("1.2.3 (1203)", "Installed from Google Play", false), AboutActions()) } },
        "about-no-email" to { Column { AboutContent(AboutUi("1.2.3 (1203)", "Installed from Google Play", false, "No email app found. Write to support@buildinprogress.ca"), AboutActions()) } },
        "about-dark" to { Dark { Column { AboutContent(AboutUi("1.2.3 (1203)", "Installed from GitHub or another source", true), AboutActions()) } } },
        "settings-list" to { SettingsListContent(SampleData.settingsSummary, {}, {}) },
        "settings-list-dark" to { Dark { SettingsListContent(SampleData.settingsSummary, {}, {}) } },
        "summary-dark" to { Dark { SummaryCard(SampleData.month, 482.2, 600.0, 390.0, 7) } },
        "budgets-dark" to { Dark { BudgetBars(SampleData.spend) {} } },
        "budget-plan" to { Column(Modifier.height(1400.dp)) { BudgetPlanContent(SampleData.budgetPlan, BudgetPlanActions()) } },
        "budget-plan-below-target" to { Column(Modifier.height(1400.dp)) { BudgetPlanContent(SampleData.budgetPlanBelowTarget, BudgetPlanActions()) } },
        "budget-plan-refused" to { Column(Modifier.height(1400.dp)) { BudgetPlanContent(SampleData.budgetPlanRefused, BudgetPlanActions()) } },
        "budgets-grouped" to { GroupedBudgetBars(SampleData.groupTotals, SampleData.spend) {} },
        "summary-income" to { SummaryCard(SampleData.month, 482.2, 600.0, 390.0, 7, income = 5200.0) },
        "budget-plan-dark" to { Dark { Column(Modifier.height(1400.dp)) { BudgetPlanContent(SampleData.budgetPlan, BudgetPlanActions()) } } },
        "budgets-grouped-dark" to { Dark { GroupedBudgetBars(SampleData.groupTotals, SampleData.spend) {} } },
        "expense-rows-dark" to { Dark { Column { SampleData.expenses.forEach { ExpenseRow(it, "CAD") {} } } } },
        "edit-expense-dark" to { Dark { Column(Modifier.height(720.dp)) { EditExpenseContent(SampleData.editExpense, EditExpenseActions()) } } },
        "setup-welcome" to { SetupContent(0, false, {}, {}, {}, SetupSlot("Gemini API key field"), SetupSlot("Restore backup"), SetupSlot("Region"), SetupSlot("Currency"), SetupSlot("Categories")) },
        "setup-categories" to { SetupContent(2, false, {}, {}, {}, SetupSlot("Gemini API key field"), SetupSlot("Restore backup"), SetupSlot("Region"), SetupSlot("Currency"), SetupSlot("Categories")) },
        "setup-restored" to { SetupContent(0, true, {}, {}, {}, SetupSlot("Gemini API key field"), SetupSlot("Restore backup"), SetupSlot("Region"), SetupSlot("Currency"), SetupSlot("Categories")) },
        "plan-nudge" to { PlanNudgeCard({}, {}) },
        "review-nudge" to { ReviewNudgeCard(listOf("Dining"), false, {}, {}) },
        "budget-review-card" to { Column { BudgetReviewCard(SampleData.reviewItems.first(), 197.0, 2353.0, listOf("Sep", "Oct", "Nov"), {}, {}) } },
        "budget-review-card-short" to { Column { BudgetReviewCard(SampleData.reviewItems.first(), 50.0, 2353.0, listOf("Sep", "Oct", "Nov"), {}, {}, initialChoice = ReviewChoice.OnlyRaise) } },
        "budget-review-card-no-income" to { Column { BudgetReviewCard(SampleData.reviewItems.first(), null, 2353.0, listOf("Sep", "Oct", "Nov"), {}, {}) } },
        "budget-plan-review" to { Column(Modifier.height(1800.dp)) { BudgetPlanContent(SampleData.budgetPlanReview, BudgetPlanActions()) } },
        "review-threshold" to { Column { ReviewThresholdContent(15) {} } },
        "budget-review-card-dark" to { Dark { Column { BudgetReviewCard(SampleData.reviewItems.first(), 197.0, 2353.0, listOf("Sep", "Oct", "Nov"), {}, {}) } } },
        "add-line-dialog" to { AddLineForm("Utilities", false, { _, _ -> null }, { _, _, _ -> }, {}) },
        "bottom-bar-home" to { AppBottomBar(MainTab.HOME, {}, {}) },
        "bottom-bar-planner" to { AppBottomBar(MainTab.PLANNER, {}, {}) },
        "bottom-bar-dark" to { Dark { AppBottomBar(MainTab.PLANNER, {}, {}) } },
        "add-sheet" to { AddSheetContent({}, {}, {}) },
        "add-sheet-dark" to { Dark { AddSheetContent({}, {}, {}) } },
        "budget-plan-threshold" to { Column { ReviewThresholdContent(null) {} } },
        "category-sheet" to { Column(Modifier.height(560.dp)) { CategorySheetContent(SampleData.categorySheetPlain, CategorySheetActions()) } },
        "category-sheet-items" to { Column(Modifier.height(720.dp)) { CategorySheetContent(SampleData.categorySheetItems, CategorySheetActions()) } },
        "category-sheet-refused" to { Column(Modifier.height(560.dp)) { CategorySheetContent(SampleData.categorySheetRefused, CategorySheetActions()) } },
        "category-sheet-dark" to { Dark { Column(Modifier.height(720.dp)) { CategorySheetContent(SampleData.categorySheetItems, CategorySheetActions()) } } },
        "income-dialog" to { IncomeForm("5200.00", "CAD", false, {}, {}, {}) },
    )

    /** The lined Budget plan pages, too tall for the regular Gallery window. */
    val tall: List<Pair<String, @Composable () -> Unit>> = listOf(
        "budget-plan-lines" to { Column(Modifier.height(3900.dp)) { BudgetPlanContent(SampleData.budgetPlanLines, BudgetPlanActions()) } },
        "budget-plan-unassigned" to { Column(Modifier.height(3900.dp)) { BudgetPlanContent(SampleData.budgetPlanUnassigned, BudgetPlanActions()) } },
        "budget-plan-lines-dark" to { Dark { Column(Modifier.height(3900.dp)) { BudgetPlanContent(SampleData.budgetPlanLines, BudgetPlanActions()) } } },
    )

    /** Stands in for an editor that needs the app: a labelled box of about the right size. */
    private fun SetupSlot(label: String): @Composable () -> Unit = {
        androidx.compose.material3.Text(label, color = androidx.compose.ui.graphics.Color.Gray, modifier = Modifier.padding(vertical = 24.dp))
    }
}

/** The piece in the dark colours, on its own dark surface (the screenshot test frames every item in the light theme). */
@Composable
private fun Dark(content: @Composable () -> Unit) = ExpenseTheme(dark = true) { Surface { Column(Modifier.padding(16.dp)) { content() } } }

@Composable
private fun Framed(content: @Composable () -> Unit) = ExpenseTheme { Surface { Column(Modifier.padding(16.dp)) { content() } } }

@Preview(name = "Summary", showBackground = true) @Composable fun SummaryPreview() = Framed(Gallery.items[0].second)
@Preview(name = "Pie", showBackground = true) @Composable fun PiePreview() = Framed(Gallery.items[1].second)
@Preview(name = "Budgets", showBackground = true) @Composable fun BudgetsPreview() = Framed(Gallery.items[2].second)
@Preview(name = "Trend", showBackground = true) @Composable fun TrendPreview() = Framed(Gallery.items[3].second)
@Preview(name = "Expense rows", showBackground = true) @Composable fun RowsPreview() = Framed(Gallery.items[4].second)
@Preview(name = "Status: reading", showBackground = true) @Composable fun StatusPreview() = Framed(Gallery.items[5].second)
@Preview(name = "Exchange rates", showBackground = true) @Composable fun FxPreview() = Framed(Gallery.items.first { it.first == "fx-default" }.second)
@Preview(name = "Region: other", showBackground = true) @Composable fun RegionOtherPreview() = Framed(Gallery.items[8].second)
@Preview(name = "Region: error", showBackground = true) @Composable fun RegionErrorPreview() = Framed(Gallery.items[9].second)
@Preview(name = "Gemini key: empty", showBackground = true) @Composable fun GeminiKeyEmptyPreview() = Framed(Gallery.items.first { it.first == "gemini-key-empty" }.second)
@Preview(name = "Gemini key: saved", showBackground = true) @Composable fun GeminiKeySavedPreview() = Framed(Gallery.items.first { it.first == "gemini-key-saved" }.second)
@Preview(name = "Gemini key: refused", showBackground = true) @Composable fun GeminiKeyRefusedPreview() = Framed(Gallery.items.first { it.first == "gemini-key-refused" }.second)
@Preview(name = "Edit expense", showBackground = true) @Composable fun EditExpensePreview() = Framed(Gallery.items.first { it.first == "edit-expense" }.second)
@Preview(name = "Theme picker", showBackground = true) @Composable fun ThemePickerPreview() = Framed(Gallery.items.first { it.first == "theme-picker" }.second)
@Preview(name = "Settings list", showBackground = true) @Composable fun SettingsListPreview() = Framed(Gallery.items.first { it.first == "settings-list" }.second)
@Preview(name = "About", showBackground = true) @Composable fun AboutPreview() = Framed(Gallery.items.first { it.first == "about" }.second)
@Preview(name = "About: Google Play", showBackground = true) @Composable fun AboutPlayPreview() = Framed(Gallery.items.first { it.first == "about-play" }.second)
@Preview(name = "About: no email app", showBackground = true) @Composable fun AboutNoEmailPreview() = Framed(Gallery.items.first { it.first == "about-no-email" }.second)
@Preview(name = "About: dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES) @Composable fun AboutDarkPreview() = Framed(Gallery.items.first { it.first == "about-dark" }.second)
@Preview(name = "Summary: dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES) @Composable fun SummaryDarkPreview() = Framed(Gallery.items.first { it.first == "summary-dark" }.second)
@Preview(name = "Budget plan", showBackground = true) @Composable fun BudgetPlanPreview() = Framed(Gallery.items.first { it.first == "budget-plan" }.second)
@Preview(name = "Budget plan: below target", showBackground = true) @Composable fun BudgetPlanBelowTargetPreview() = Framed(Gallery.items.first { it.first == "budget-plan-below-target" }.second)
@Preview(name = "Budget plan: refused", showBackground = true) @Composable fun BudgetPlanRefusedPreview() = Framed(Gallery.items.first { it.first == "budget-plan-refused" }.second)
@Preview(name = "Budgets: grouped", showBackground = true) @Composable fun BudgetsGroupedPreview() = Framed(Gallery.items.first { it.first == "budgets-grouped" }.second)
@Preview(name = "Summary: with income", showBackground = true) @Composable fun SummaryIncomePreview() = Framed(Gallery.items.first { it.first == "summary-income" }.second)
@Preview(name = "Budget plan: dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES) @Composable fun BudgetPlanDarkPreview() = Framed(Gallery.items.first { it.first == "budget-plan-dark" }.second)
@Preview(name = "Budgets: grouped dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES) @Composable fun BudgetsGroupedDarkPreview() = Framed(Gallery.items.first { it.first == "budgets-grouped-dark" }.second)
@Preview(name = "Plan nudge", showBackground = true) @Composable fun PlanNudgePreview() = Framed(Gallery.items.first { it.first == "plan-nudge" }.second)
@Preview(name = "Review nudge", showBackground = true) @Composable fun ReviewNudgePreview() = Framed(Gallery.items.first { it.first == "review-nudge" }.second)
@Preview(name = "Budget review card", showBackground = true) @Composable fun BudgetReviewCardPreview() = Framed(Gallery.items.first { it.first == "budget-review-card" }.second)
@Preview(name = "Budget review card: short", showBackground = true) @Composable fun BudgetReviewCardShortPreview() = Framed(Gallery.items.first { it.first == "budget-review-card-short" }.second)
@Preview(name = "Budget review card: no income", showBackground = true) @Composable fun BudgetReviewCardNoIncomePreview() = Framed(Gallery.items.first { it.first == "budget-review-card-no-income" }.second)
@Preview(name = "Budget plan: review", showBackground = true) @Composable fun BudgetPlanReviewPreview() = Framed(Gallery.items.first { it.first == "budget-plan-review" }.second)
@Preview(name = "Review threshold", showBackground = true) @Composable fun ReviewThresholdPreview() = Framed(Gallery.items.first { it.first == "review-threshold" }.second)
@Preview(name = "Budget review card: dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES) @Composable fun BudgetReviewCardDarkPreview() = Framed(Gallery.items.first { it.first == "budget-review-card-dark" }.second)
@Preview(name = "Budget plan: lines", showBackground = true, heightDp = 4000) @Composable fun BudgetPlanLinesPreview() = Framed(Gallery.tall.first { it.first == "budget-plan-lines" }.second)
@Preview(name = "Budget plan: unassigned lines", showBackground = true, heightDp = 4000) @Composable fun BudgetPlanUnassignedPreview() = Framed(Gallery.tall.first { it.first == "budget-plan-unassigned" }.second)
@Preview(name = "Budget plan: lines dark", showBackground = true, heightDp = 4000, uiMode = Configuration.UI_MODE_NIGHT_YES) @Composable fun BudgetPlanLinesDarkPreview() = Framed(Gallery.tall.first { it.first == "budget-plan-lines-dark" }.second)
@Preview(name = "Add line dialog", showBackground = true) @Composable fun AddLineDialogPreview() = Framed(Gallery.items.first { it.first == "add-line-dialog" }.second)
@Preview(name = "Bottom bar: Home", showBackground = true) @Composable fun BottomBarHomePreview() = Framed(Gallery.items.first { it.first == "bottom-bar-home" }.second)
@Preview(name = "Bottom bar: Planner (dark)", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES) @Composable fun BottomBarPlannerDarkPreview() = Framed(Gallery.items.first { it.first == "bottom-bar-planner" }.second)
@Preview(name = "Add sheet", showBackground = true) @Composable fun AddSheetPreview() = Framed(Gallery.items.first { it.first == "add-sheet" }.second)
@Preview(name = "Category sheet", showBackground = true) @Composable fun CategorySheetPreview() = Framed(Gallery.items.first { it.first == "category-sheet" }.second)
@Preview(name = "Category sheet: items", showBackground = true) @Composable fun CategorySheetItemsPreview() = Framed(Gallery.items.first { it.first == "category-sheet-items" }.second)
@Preview(name = "Category sheet: refused", showBackground = true) @Composable fun CategorySheetRefusedPreview() = Framed(Gallery.items.first { it.first == "category-sheet-refused" }.second)
@Preview(name = "Category sheet: dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES) @Composable fun CategorySheetDarkPreview() = Framed(Gallery.items.first { it.first == "category-sheet-dark" }.second)
@Preview(name = "Income dialog", showBackground = true) @Composable fun IncomeDialogPreview() = Framed(Gallery.items.first { it.first == "income-dialog" }.second)
