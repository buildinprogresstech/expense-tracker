package io.github.buildinprogresstech.expenses.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate

private val lenient = Json { ignoreUnknownKeys = true }

/** What the old backend held: every expense, the monthly budget per category, and the category list. */
data class LegacyData(
    val expenses: List<Expense>,
    val budgets: Map<String, Double>,
    val categories: List<String>,
)

/**
 * Parses the old backend's expense-data answer (also cached by the app as files/expenses.json):
 * {"fields":["date","merchant",...],"expenses":[[...],...],"budgets":{"Dining":200},"categories":[...]}.
 * Rows without a valid date or a numeric amount are dropped; a blank category is "Other", a blank currency
 * is [defaultCurrency]. hasReceipt is "1" when the row has a receipt file.
 *
 * Ported from the app's ExpenseRepo.parse.
 */
fun parseLegacyData(text: String, defaultCurrency: String = "CAD"): Result<LegacyData> = runCatching {
    val o = lenient.parseToJsonElement(text).jsonObject
    val fields = (o["fields"] as? JsonArray ?: error("No fields in the expense data"))
        .map { (it as? JsonPrimitive)?.contentOrNull ?: "" }
    val iDate = fields.indexOf("date"); val iMerchant = fields.indexOf("merchant"); val iCat = fields.indexOf("category")
    val iAmount = fields.indexOf("amount"); val iCur = fields.indexOf("currency"); val iPay = fields.indexOf("payment")
    val iDesc = fields.indexOf("description"); val iFile = fields.indexOf("fileId"); val iSrc = fields.indexOf("source")
    val iRec = fields.indexOf("hasReceipt")
    val rows = (o["expenses"] as? JsonArray ?: error("No expenses in the expense data")).mapNotNull { row ->
        val a = row as? JsonArray ?: return@mapNotNull null
        fun s(i: Int) = if (i < 0 || i >= a.size) "" else (a[i] as? JsonPrimitive)?.contentOrNull ?: ""
        val date = runCatching { LocalDate.parse(s(iDate)) }.getOrNull() ?: return@mapNotNull null
        val amount = (a.getOrNull(iAmount) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        Expense(
            fileId = s(iFile),
            date = date,
            merchant = s(iMerchant),
            category = s(iCat).ifBlank { "Other" },
            amount = amount,
            currency = s(iCur).ifBlank { defaultCurrency },
            paymentMethod = s(iPay),
            description = s(iDesc),
            source = s(iSrc),
            hasReceipt = s(iRec) == "1",
        )
    }
    val budgets = (o["budgets"] as? JsonObject)
        ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.doubleOrNull?.let { k to it } }?.toMap() ?: emptyMap()
    val categories = (o["categories"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        ?.ifEmpty { null } ?: DEFAULT_CATEGORIES
    LegacyData(rows, budgets, categories)
}

const val LEGACY_PREFIX = "legacy-"

/**
 * Makes imported rows storable, where every row needs its own fileId. Nothing is dropped, so the totals don't
 * change: a row with no fileId, or one whose fileId an earlier row already has, gets "legacy-<its position>".
 * Every other row keeps its fileId, so receipts and their split rows stay together.
 */
fun prepareImport(rows: List<Expense>): List<Expense> {
    val taken = rows.map { it.fileId.clean() }.filter { it.isNotEmpty() }.toMutableSet()
    val seen = HashSet<String>()
    return rows.mapIndexed { i, row ->
        val id = row.fileId.clean()
        if (id.isNotEmpty() && seen.add(id)) return@mapIndexed row.copy(fileId = id)
        var n = i
        while ("$LEGACY_PREFIX$n" in taken) n += rows.size
        val fresh = "$LEGACY_PREFIX$n"
        taken += fresh
        row.copy(fileId = fresh)
    }
}
