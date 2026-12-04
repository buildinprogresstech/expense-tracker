package io.github.buildinprogresstech.expenses

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/** One row of the Expenses sheet. amount is signed: a refund/return is negative and lowers its category's spend. */
data class Expense(
    val date: LocalDate,
    val merchant: String,
    val category: String,
    val amount: Double,
    val currency: String,
    val payment: String,
    val description: String,
    val fileId: String,
    val source: String,      // app, drive, slack, manual, none
    val hasReceipt: Boolean,
) {
    val month: YearMonth get() = YearMonth.from(date)
    val editable get() = fileId.isNotBlank()
    /** A split receipt's extra rows have File ID '<receipt's File ID>~<category>'; this is the receipt's own. */
    val baseFileId get() = fileId.substringBefore('~')
    val isSplitPart get() = '~' in fileId
    /** Receipts (app or Drive) can be split item by item; refunds can't. */
    val splittable get() = hasReceipt && fileId.isNotBlank() && amount > 0
}

data class ExpenseData(
    val expenses: List<Expense> = emptyList(),
    val budgets: Map<String, Double> = emptyMap(),
    val categories: List<String> = DEFAULT_CATEGORIES,
)

val DEFAULT_CATEGORIES = listOf("Groceries", "Dining", "Transport", "Utilities", "Shopping", "Home Improvement", "Travel", "Health", "Entertainment", "Other")

/**
 * The expense history from GET /webhook/expense-data, cached in files/expenses.json so the dashboard
 * opens instantly and works offline. All stats are worked out on the phone.
 */
class ExpenseRepo(context: Context, private val api: Api) {
    private val file = File(context.filesDir, "expenses.json")
    @Volatile var data: ExpenseData = runCatching { parse(file.readText()) }.getOrDefault(ExpenseData()); private set

    val ageMs: Long get() = if (file.exists()) System.currentTimeMillis() - file.lastModified() else Long.MAX_VALUE

    suspend fun refresh(): ExpenseData = withContext(Dispatchers.IO) {
        val text = api.data()
        val parsed = parse(text)
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(file)
        data = parsed
        parsed
    }

    companion object {
        fun parse(text: String): ExpenseData {
            val o = json.parseToJsonElement(text).jsonObject
            val fields = o["fields"]!!.jsonArray.map { it.jsonPrimitive.content }
            fun idx(n: String) = fields.indexOf(n)
            val iDate = idx("date"); val iMerchant = idx("merchant"); val iCat = idx("category"); val iAmount = idx("amount")
            val iCur = idx("currency"); val iPay = idx("payment"); val iDesc = idx("description"); val iFile = idx("fileId")
            val iSrc = idx("source"); val iRec = idx("hasReceipt")
            val list = o["expenses"]!!.jsonArray.mapNotNull { row ->
                val a = row as? JsonArray ?: return@mapNotNull null
                fun s(i: Int) = if (i < 0 || i >= a.size) "" else a[i].jsonPrimitive.contentOrNull ?: ""
                val date = runCatching { LocalDate.parse(s(iDate)) }.getOrNull() ?: return@mapNotNull null
                val amount = a.getOrNull(iAmount)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                Expense(date, s(iMerchant), s(iCat).ifBlank { "Other" }, amount, s(iCur).ifBlank { "CAD" }, s(iPay), s(iDesc),
                    s(iFile), s(iSrc), s(iRec) == "1")
            }
            val budgets = (o["budgets"] as? JsonObject)?.mapNotNull { (k, v) -> v.jsonPrimitive.doubleOrNull?.let { k to it } }?.toMap() ?: emptyMap()
            val cats = (o["categories"] as? JsonArray)?.map { it.jsonPrimitive.content }?.ifEmpty { null } ?: DEFAULT_CATEGORIES
            return ExpenseData(list, budgets, cats)
        }
    }
}

/** Spend per category in one month, with its budget (0 = none). */
data class CategorySpend(val category: String, val spent: Double, val budget: Double) {
    val pct: Double get() = if (budget > 0) spent / budget else 0.0
}

fun monthSpend(data: ExpenseData, month: YearMonth): List<CategorySpend> {
    val byCat = data.expenses.filter { it.month == month }.groupBy { it.category }.mapValues { (_, l) -> l.sumOf { it.amount } }
    val cats = (data.budgets.keys + byCat.keys).distinct()
    return cats.map { CategorySpend(it, byCat[it] ?: 0.0, data.budgets[it] ?: 0.0) }
        .filter { it.budget > 0 || it.spent != 0.0 }
        .sortedByDescending { it.spent }
}

fun Double.money(): String {
    val s = String.format(java.util.Locale.CANADA, "%,.2f", kotlin.math.abs(this))
    return (if (this < 0) "-$" else "$") + s
}

fun Double.moneyShort(): String {
    val a = kotlin.math.abs(this)
    val s = if (a >= 1000) String.format(java.util.Locale.CANADA, "%.1fk", a / 1000) else String.format(java.util.Locale.CANADA, "%.0f", a)
    return (if (this < 0) "-$" else "$") + s
}
