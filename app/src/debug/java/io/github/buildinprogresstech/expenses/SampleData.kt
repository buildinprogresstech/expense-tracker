package io.github.buildinprogresstech.expenses

import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.TaxRegions
import java.time.LocalDate
import java.time.YearMonth

/** Made-up data for previews and screenshots (debug builds only; rule 5: synthetic only). */
object SampleData {
    val month: YearMonth = YearMonth.of(2026, 11)

    private fun e(id: String, day: Int, merchant: String, category: String, amount: Double, currency: String = "CAD", receipt: Boolean = false) =
        Expense(LocalDate.of(2026, 11, day), merchant, category, amount, currency, "Card", "", id, "app", receipt)

    val expenses: List<Expense> = listOf(
        e("s1", 28, "Maple Market", "Groceries", 84.19, receipt = true),
        e("s2", 26, "Corner Cafe", "Dining", 14.75),
        e("s3", 24, "Metro Transit", "Transport", 3.35),
        e("s4", 20, "Northern Hardware", "Home Improvement", 126.40, receipt = true),
        e("s5", 17, "Harbour Hotel", "Travel", 212.00, "USD"),
        e("s6", 12, "Refund: Pet Store", "Shopping", -18.50),
        e("s7", 5, "Cinema 9", "Entertainment", 31.00),
    )

    val data = ExpenseData(
        expenses = expenses + Expense(LocalDate.of(2026, 10, 14), "Maple Market", "Groceries", 301.55, "CAD", "Card", "", "o1", "app", false) +
            Expense(LocalDate.of(2026, 9, 9), "Corner Cafe", "Dining", 120.00, "CAD", "Card", "", "o2", "app", false),
        budgets = mapOf("Groceries" to 400.0, "Dining" to 100.0, "Transport" to 80.0, "Home Improvement" to 150.0),
    )

    val spend: List<CategorySpend> = monthSpend(data, month)

    val queue = QueueState(pending = 2)
    val named = AppSettings(TaxRegions.CUSTOM, 0.1025, 0.0, "USD", customRegionName = "Washington, USA")
}
