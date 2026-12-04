package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/** How an item is taxed in Ontario: full HST, GST only (baby items, kids' clothing, books), or none. */
enum class Tax(val key: String, val rate: Double, val label: String) {
    HST("hst", 0.13, "HST 13%"), GST("gst", 0.05, "GST 5%"), NONE("none", 0.0, "No tax");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

/** One line of a receipt. tax = null: the receipt doesn't say, so the user has to answer before saving. */
data class ReceiptItem(val name: String, val readName: String, val price: Double, val tax: Tax?, val category: String)

/** GET /webhook/expense-items: a receipt's items as read by Gemini (or as last saved), and its current split. */
data class ReceiptItems(
    val fileId: String,
    val merchant: String,
    val date: String,
    val category: String,                  // the receipt's own category: whatever isn't split off stays here
    val total: Double,                     // sum of the receipt's rows in the sheet, never changed by a split
    val receiptSubtotal: Double?,
    val receiptTax: Double?,               // printed tax; shared over the taxed items. null = not read (13 % HST)
    val items: List<ReceiptItem>,
    val split: List<Pair<String, Double>>, // current split rows (category, amount)
) {
    companion object {
        fun parse(o: JsonObject): ReceiptItems {
            fun s(k: String, src: JsonObject = o) = src[k]?.jsonPrimitive?.contentOrNull ?: ""
            fun d(k: String, src: JsonObject = o) = src[k]?.jsonPrimitive?.doubleOrNull   // JsonNull -> null
            val receipt = o["receipt"] as? JsonObject ?: JsonObject(emptyMap())
            val cat = s("category").ifBlank { "Other" }
            return ReceiptItems(
                fileId = s("fileId"), merchant = s("merchant"), date = s("date"), category = cat,
                total = d("total") ?: 0.0,
                receiptSubtotal = d("subtotal", receipt), receiptTax = d("tax", receipt),
                items = o["items"]?.jsonArray?.mapNotNull { e ->
                    val i = e as? JsonObject ?: return@mapNotNull null
                    val price = d("price", i) ?: return@mapNotNull null
                    val name = s("name", i)
                    ReceiptItem(name, s("readName", i).ifBlank { name }, price,
                        // 'tax' since 2026-12-03 (hst/gst/none); older cached items have taxed true/false.
                        Tax.of(i["tax"]?.jsonPrimitive?.contentOrNull)
                            ?: i["taxed"]?.jsonPrimitive?.booleanOrNull?.let { t -> if (t) Tax.HST else Tax.NONE },
                        s("category", i).ifBlank { cat })
                } ?: emptyList(),
                split = o["split"]?.jsonArray?.map { it.jsonObject }?.map { s("category", it) to (d("amount", it) ?: 0.0) } ?: emptyList(),
            )
        }
    }
}

private fun r2(x: Double) = round(x * 100) / 100.0

data class SplitMath(
    val scale: Double,                      // printed tax / tax the answers expect (1 = they match)
    val scaledToReceipt: Boolean,
    val itemAmount: List<Double>,           // each item with its tax share
    val others: List<Pair<String, Double>>, // categories split off, biggest first
    val splitSum: Double,
    val remainder: Double,                  // stays in the receipt's own category
    val itemsTotal: Double,                 // all items with tax; should be close to the receipt total
    val unknownTax: Int,
    val errors: List<String>,
)

/**
 * The split, worked out exactly like Check Split in n8n (split_check.js): each item gets its own rate (HST 13 %,
 * GST 5 %, none), scaled so the items' tax adds up to the tax printed on the receipt (plain rates when no tax was
 * read); each other category is rounded to the cent;
 * the receipt's own category keeps total minus the split, so the receipt total never changes.
 */
fun splitMath(r: ReceiptItems, items: List<ReceiptItem>): SplitMath {
    val expected = items.sumOf { it.price * (it.tax?.rate ?: 0.0) }
    val fromReceipt = (r.receiptTax ?: 0.0) > 0 && expected > 0
    val scale = if (fromReceipt) r.receiptTax!! / expected else 1.0
    val amounts = items.map { it.price * (1 + (it.tax?.rate ?: 0.0) * scale) }
    val byCat = LinkedHashMap<String, Double>()
    items.forEachIndexed { i, it -> byCat[it.category] = (byCat[it.category] ?: 0.0) + amounts[i] }
    val others = byCat.filterKeys { it != r.category }.map { (c, a) -> c to r2(a) }.sortedByDescending { it.second }
    val splitSum = r2(others.sumOf { it.second })
    val errors = mutableListOf<String>()
    val unknown = items.count { it.tax == null }
    if (items.any { it.name.isBlank() }) errors += "Every item needs a name"
    if (items.any { it.price == 0.0 }) errors += "An item has no price"
    if (unknown > 0) errors += "Pick HST, GST or no tax for ${if (unknown == 1) "1 item" else "$unknown items"}"
    others.filter { it.second <= 0 }.forEach { errors += "${it.first} would be ${it.second.money()}: move its discounts back with their items" }
    if (splitSum > r.total + 0.005) errors += "The split (${splitSum.money()}) is more than the receipt total (${r.total.money()})"
    else if (others.isNotEmpty() && splitSum >= r.total - 0.005) errors += "Nothing would be left in ${r.category}. If the whole receipt is another category, use ✎ Edit instead"
    return SplitMath(scale, fromReceipt, amounts.map { r2(it) }, others, splitSum, r2(r.total - splitSum), r2(amounts.sum()), unknown, errors)
}

private sealed interface ItemsState {
    data object Loading : ItemsState
    data class Error(val message: String) : ItemsState
    data class Ready(val data: ReceiptItems) : ItemsState
}

/** Full-screen popup: the receipt's items, each with an editable name and price, a category and HST / GST / no tax. */
@Composable
fun ItemsSplitDialog(app: ExpenseApp, expense: Expense, onDone: (String?) -> Unit) {
    val data by app.data.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<ItemsState>(ItemsState.Loading) }
    var reload by remember { mutableStateOf(0) }
    var refresh by remember { mutableStateOf(false) }
    val items = remember { mutableStateListOf<ReceiptItem>() }
    val priceText = remember { mutableStateListOf<String>() }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var confirmReread by remember { mutableStateOf(false) }

    LaunchedEffect(reload) {
        state = ItemsState.Loading
        state = runCatching { app.receiptItems(expense.baseFileId, refresh) }.fold(
            { r ->
                items.clear(); items.addAll(r.items)
                priceText.clear(); priceText.addAll(r.items.map { String.format(Locale.US, "%.2f", it.price) })
                ItemsState.Ready(r)
            },
            { ItemsState.Error(it.message ?: "Couldn't load the items") },
        )
        refresh = false
    }

    Dialog(onDismissRequest = { if (!saving) onDone(null) }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFFF5F6F9)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onDone(null) }, enabled = !saving) { Text("✕", fontSize = 20.sp) }
                    Column(Modifier.weight(1f)) {
                        Text("Items & split", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text("${expense.merchant} · ${expense.date}", fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (state is ItemsState.Ready) TextButton(onClick = { confirmReread = true }, enabled = !saving) { Text("↻ Re-read") }
                }
                when (val st = state) {
                    ItemsState.Loading -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = Indigo)
                        Spacer(Modifier.height(12.dp))
                        Text("Reading the items…", fontSize = 15.sp)
                        Text("The first time takes about 10 seconds", fontSize = 13.sp, color = Muted)
                    }
                    is ItemsState.Error -> Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("⚠ ${st.message}", color = Red, fontSize = 15.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { reload++ }, colors = ButtonDefaults.buttonColors(containerColor = Indigo)) { Text("Try again") }
                    }
                    is ItemsState.Ready -> {
                        val r = st.data
                        val math = splitMath(r, items)
                        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { HeaderNotes(r, math) }
                            itemsIndexed(items) { i, it ->
                                ItemCard(
                                    item = it, priceText = priceText.getOrElse(i) { "" }, amount = math.itemAmount.getOrElse(i) { 0.0 },
                                    categories = data.categories, baseCategory = r.category,
                                    onChange = { new -> items[i] = new },
                                    onPrice = { t ->
                                        priceText[i] = t
                                        items[i] = items[i].copy(price = t.replace(',', '.').replace("$", "").trim().toDoubleOrNull()?.let { p -> r2(p) } ?: 0.0)
                                    },
                                )
                            }
                            item { Spacer(Modifier.height(4.dp)) }
                        }
                        SplitSummary(r, math, saving, saveError) {
                            saveError = null
                            saving = true
                            val body = buildJsonObject {
                                put("fileId", r.fileId)
                                putJsonArray("items") {
                                    items.forEach { it ->
                                        addJsonObject {
                                            put("name", it.name.trim()); put("readName", it.readName); put("price", it.price)
                                            put("tax", it.tax?.key); put("category", it.category)
                                        }
                                    }
                                }
                            }
                            scope.launch {
                                runCatching { app.saveSplit(body) }
                                    .onSuccess { onDone(it) }
                                    .onFailure { saveError = it.message; saving = false }
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmReread) {
        AlertDialog(
            onDismissRequest = { confirmReread = false },
            title = { Text("Read the receipt again?") },
            text = { Text("Gemini reads the items again and your names, prices, tax answers and categories are reset here. The sheet keeps the current split until you save.") },
            confirmButton = { TextButton(onClick = { confirmReread = false; refresh = true; reload++ }) { Text("Re-read") } },
            dismissButton = { TextButton(onClick = { confirmReread = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HeaderNotes(r: ReceiptItems, m: SplitMath) {
    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Receipt total", fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(r.total.money(), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            if (m.scaledToReceipt) "Tax ${r.receiptTax!!.money()} is shared over the taxed items by their rate (HST 13 %, GST 5 %)."
            else if (r.receiptTax == 0.0) "No tax on the receipt. An item you mark HST or GST gets that rate added."
            else "No tax line was read, so items get the plain rate: HST 13 %, GST 5 %.",
            fontSize = 12.sp, color = Muted,
        )
        if (m.scaledToReceipt && m.unknownTax == 0 && abs(m.scale - 1) > 0.15) {
            val expected = r.receiptTax!! / m.scale
            Text("⚠ Your tax answers add up to ${expected.money()} of tax, but the receipt shows ${r.receiptTax.money()}. Check which items are HST, GST or no tax.",
                fontSize = 12.sp, color = Amber)
        }
        if (abs(m.itemsTotal - r.total) > 0.05 && m.unknownTax == 0) {
            Text("⚠ The items add up to ${m.itemsTotal.money()}, not ${r.total.money()}. The difference stays in ${r.category}. Fix a price if one was misread.",
                fontSize = 12.sp, color = Amber)
        }
        Text("Pick another category for items that aren't ${r.category}. Everything else stays in ${r.category}.", fontSize = 12.sp, color = Muted)
    }
}

@Composable
private fun ItemCard(
    item: ReceiptItem, priceText: String, amount: Double, categories: List<String>, baseCategory: String,
    onChange: (ReceiptItem) -> Unit, onPrice: (String) -> Unit,
) {
    val moved = item.category != baseCategory
    Column(
        Modifier.fillMaxWidth()
            .background(Color.White, RoundedCornerShape(12.dp))
            .then(if (moved) Modifier.border(2.dp, categoryColor(item.category), RoundedCornerShape(12.dp)) else Modifier)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(item.name, { onChange(item.copy(name = it.take(80))) }, label = { Text("Item") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(priceText, onPrice, label = { Text("Price") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(96.dp))
        }
        if (item.name.trim() != item.readName && item.readName.isNotBlank()) {
            Text("Read as: ${item.readName}", fontSize = 11.sp, color = Muted)
        }
        CategoryPicker(item.category, categories) { onChange(item.copy(category = it)) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val ask = item.tax == null
            Tax.entries.forEach { t ->
                FilterChip(selected = item.tax == t, onClick = { onChange(item.copy(tax = t)) }, label = { Text(t.label, fontSize = 13.sp) },
                    border = if (ask) FilterChipDefaults.filterChipBorder(enabled = true, selected = false, borderColor = Amber, borderWidth = 2.dp) else null)
            }
        }
        Row {
            Text(if (item.tax == null) "Tax? The receipt doesn't say" else "", fontSize = 11.sp, color = Amber, modifier = Modifier.weight(1f))
            Text(if ((item.tax?.rate ?: 0.0) > 0) "${amount.money()} with ${item.tax!!.name}" else amount.money(), fontSize = 12.sp, color = Muted)
        }
    }
}

@Composable
private fun CategoryPicker(current: String, categories: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Box(Modifier.size(10.dp).background(categoryColor(current), RoundedCornerShape(5.dp)))
            Spacer(Modifier.width(6.dp))
            Text("${categoryEmoji(current)} $current ▾", fontSize = 13.sp, maxLines = 1)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            categories.forEach { c ->
                DropdownMenuItem(text = { Text("${categoryEmoji(c)}  $c") }, onClick = { open = false; onPick(c) })
            }
        }
    }
}

@Composable
private fun SplitSummary(r: ReceiptItems, m: SplitMath, saving: Boolean, saveError: String?, onSave: () -> Unit) {
    val over = m.splitSum > r.total + 0.005
    Column(
        Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SummaryLine("${categoryEmoji(r.category)} ${r.category} (stays)", m.remainder, if (m.remainder <= 0) Red else Color.Unspecified)
        m.others.forEach { (c, a) -> SummaryLine("${categoryEmoji(c)} $c", a, if (a <= 0) Red else Color.Unspecified) }
        HorizontalDivider(Modifier.padding(vertical = 3.dp), color = Color(0xFFEDEDED))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Split off ${m.splitSum.money()} of ${r.total.money()}", fontSize = 13.sp, color = if (over) Red else Muted, modifier = Modifier.weight(1f))
            if (r.split.isNotEmpty() && m.others.isEmpty()) Text("removes the split", fontSize = 12.sp, color = Amber)
        }
        (m.errors + listOfNotNull(saveError)).distinct().forEach { Text("⚠ $it", fontSize = 13.sp, color = Red) }
        Button(
            onClick = onSave, enabled = !saving && m.errors.isEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = Indigo), modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        ) { Text(if (saving) "Saving…" else if (m.others.isEmpty()) "Save (no split)" else "Save split") }
    }
}

@Composable
private fun SummaryLine(label: String, amount: Double, color: Color) {
    Row {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f), color = color)
        Text(amount.money(), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

