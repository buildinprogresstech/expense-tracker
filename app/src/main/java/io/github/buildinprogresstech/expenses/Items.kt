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
import androidx.compose.material3.MaterialTheme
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
import io.github.buildinprogresstech.expenses.core.SplitItem
import io.github.buildinprogresstech.expenses.core.SplitResult
import io.github.buildinprogresstech.expenses.core.Tax
import io.github.buildinprogresstech.expenses.core.TaxRegion
import io.github.buildinprogresstech.expenses.core.computeShareSplit
import io.github.buildinprogresstech.expenses.core.computeSplit
import io.github.buildinprogresstech.expenses.core.formatMoney
import io.github.buildinprogresstech.expenses.core.fractionDigits
import io.github.buildinprogresstech.expenses.core.parsePrice
import java.util.Locale
import kotlin.math.abs

/** One line of a receipt. tax = null: the receipt doesn't say, so the user has to answer before saving. */
data class ReceiptItem(val name: String, val readName: String, val price: Double, val tax: Tax?, val category: String) {
    fun toCore() = SplitItem(name = name.trim(), price = price, tax = tax, category = category, readName = readName)
}

/** A receipt's items as stored on the phone (read by Gemini, then edited in the split screen) and its current split. */
data class ReceiptItems(
    val fileId: String,
    val merchant: String,
    val date: String,
    val category: String,                  // the receipt's own category: whatever isn't split off stays here
    val total: Double,                     // sum of the receipt's rows, never changed by a split
    val receiptSubtotal: Double?,
    val receiptTax: Double?,               // printed tax; shared over the taxed items. null = not read (13 % HST)
    val items: List<ReceiptItem>,
    val split: List<Pair<String, Double>>, // current split rows (category, amount)
    val currency: String,                  // the receipt's currency; every amount here is in it
    val home: String,                      // the home currency (from settings)
) {
    /** In another currency the home tax rates mean nothing: the paid total is shared by price instead. */
    val foreign: Boolean get() = !currency.equals(home, ignoreCase = true)
    fun money(x: Double): String = formatMoney(x, currency, home)
}


/** The split as the screen shows it, worked out by :core's computeSplit (the same maths saveSplit checks). */
fun splitMath(r: ReceiptItems, items: List<ReceiptItem>, region: TaxRegion): SplitResult =
    if (r.foreign) computeShareSplit(items.map { it.toCore() }, r.category, r.total, r.currency, r.home)
    else computeSplit(items.map { it.toCore() }, r.category, r.total, r.receiptTax, region)

private sealed interface ItemsState {
    data object Loading : ItemsState
    data class Error(val message: String) : ItemsState
    data class Ready(val data: ReceiptItems) : ItemsState
}

/** Full-screen popup: the receipt's items, each with an editable name and price, a category and HST / GST / no tax. */
@Composable
fun ItemsSplitDialog(app: ExpenseApp, expense: Expense, onDone: (String?) -> Unit) {
    val data by app.data.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val region = settings.region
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
                priceText.clear(); priceText.addAll(r.items.map { String.format(Locale.US, "%.${fractionDigits(r.currency)}f", it.price) })
                ItemsState.Ready(r)
            },
            { ItemsState.Error(it.message ?: "Couldn't load the items") },
        )
        refresh = false
    }

    Dialog(onDismissRequest = { if (!saving) onDone(null) }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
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
                        val math = splitMath(r, items, region)
                        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { HeaderNotes(r, math, region) }
                            itemsIndexed(items) { i, it ->
                                ItemCard(
                                    item = it, priceText = priceText.getOrElse(i) { "" }, amount = math.itemAmounts.getOrElse(i) { 0.0 }, fmt = r::money, shared = r.foreign,
                                    categories = data.categories, baseCategory = r.category, region = region,
                                    onChange = { new -> items[i] = new },
                                    onPrice = { t ->
                                        priceText[i] = t
                                        items[i] = items[i].copy(price = parsePrice(t, r.currency) ?: 0.0)
                                    },
                                )
                            }
                            item { Spacer(Modifier.height(4.dp)) }
                        }
                        SplitSummary(r, math, saving, saveError) {
                            saveError = null
                            saving = true
                            val toSave = items.toList()
                            scope.launch {
                                runCatching { app.saveSplit(r.fileId, toSave) }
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
            text = { Text("Gemini reads the items again and your names, prices, categories and any tax answers are reset here. The current split stays until you save.") },
            confirmButton = { TextButton(onClick = { confirmReread = false; refresh = true; reload++ }) { Text("Re-read") } },
            dismissButton = { TextButton(onClick = { confirmReread = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HeaderNotes(r: ReceiptItems, m: SplitResult, region: TaxRegion) {
    val rates = region.choices.filter { it != Tax.NONE }.joinToString(", ") { region.label(it) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Receipt total", fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(r.money(r.total), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        if (r.foreign) Text(
            "This receipt is in ${r.currency}, so ${r.home} tax rates don't apply. What you paid is shared over the items in proportion to their prices.",
            fontSize = 12.sp, color = Muted,
        ) else Text(
            if (m.scaledToReceipt) "Tax ${r.money(r.receiptTax!!)} is shared over the taxed items by their rate ($rates)."
            else if (r.receiptTax == 0.0) "No tax on the receipt. An item you mark as taxed gets that rate added."
            else "No tax line was read, so items get the plain rate: $rates.",
            fontSize = 12.sp, color = Muted,
        )
        if (m.scaleWarning && r.foreign) {
            Text("⚠ The items add up to ${r.money(r.total / m.scale)} but you paid ${r.money(r.total)}. Check that no price was misread.",
                fontSize = 12.sp, color = Amber)
        } else if (m.scaleWarning) {
            val expected = r.receiptTax!! / m.scale
            Text("⚠ Your tax answers add up to ${r.money(expected)} of tax, but the receipt shows ${r.money(r.receiptTax)}. Check which items are ${region.choiceList()}.",
                fontSize = 12.sp, color = Amber)
        }
        if (!r.foreign && abs(m.itemsTotal - r.total) > 0.05 && m.unknownTax == 0) {
            Text("⚠ The items add up to ${r.money(m.itemsTotal)}, not ${r.money(r.total)}. The difference stays in ${r.category}. Fix a price if one was misread.",
                fontSize = 12.sp, color = Amber)
        }
        Text("Pick another category for items that aren't ${r.category}. Everything else stays in ${r.category}.", fontSize = 12.sp, color = Muted)
    }
}

@Composable
private fun ItemCard(
    item: ReceiptItem, priceText: String, amount: Double, fmt: (Double) -> String, shared: Boolean, categories: List<String>, baseCategory: String, region: TaxRegion,
    onChange: (ReceiptItem) -> Unit, onPrice: (String) -> Unit,
) {
    // In a region without a reduced rate a stored GST answer is the one taxed choice.
    val answer = item.tax?.let { if (it in region.choices) it else Tax.HST }
    val moved = item.category != baseCategory
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(12.dp))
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
        if (!shared) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val ask = item.tax == null
            region.choices.forEach { t ->
                FilterChip(selected = answer == t, onClick = { onChange(item.copy(tax = t)) }, label = { Text(region.label(t), fontSize = 13.sp) },
                    border = if (ask) FilterChipDefaults.filterChipBorder(enabled = true, selected = false, borderColor = Amber, borderWidth = 2.dp) else null)
            }
        }
        Row {
            Text(if (!shared && item.tax == null) "Tax? The receipt doesn't say" else "", fontSize = 11.sp, color = Amber, modifier = Modifier.weight(1f))
            Text(if (!shared && answer != null && region.rate(answer) > 0) "${fmt(amount)} with ${region.shortName(answer)}" else if (shared) "${fmt(amount)} of what you paid" else fmt(amount), fontSize = 12.sp, color = Muted)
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
private fun SplitSummary(r: ReceiptItems, m: SplitResult, saving: Boolean, saveError: String?, onSave: () -> Unit) {
    val over = m.splitSum > r.total + 0.005
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SummaryLine("${categoryEmoji(r.category)} ${r.category} (stays)", r.money(m.remainder), if (m.remainder <= 0) Red else Color.Unspecified)
        m.others.forEach { (c, a) -> SummaryLine("${categoryEmoji(c)} $c", r.money(a), if (a <= 0) Red else Color.Unspecified) }
        HorizontalDivider(Modifier.padding(vertical = 3.dp), color = MaterialTheme.colorScheme.surfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Split off ${r.money(m.splitSum)} of ${r.money(r.total)}", fontSize = 13.sp, color = if (over) Red else Muted, modifier = Modifier.weight(1f))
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
private fun SummaryLine(label: String, amount: String, color: Color) {
    Row {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f), color = color)
        Text(amount, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

