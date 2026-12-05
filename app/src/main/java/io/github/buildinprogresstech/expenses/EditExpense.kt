package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import io.github.buildinprogresstech.expenses.core.FX_MANUAL
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.fxRateText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val LongDate = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.CANADA)

/** Everything about one expense, with View receipt and Edit. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseDetailSheet(e: Expense, home: String, onViewReceipt: () -> Unit, onEdit: () -> Unit, onSplit: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(categoryEmoji(e.category), fontSize = 30.sp)
                Spacer(Modifier.padding(horizontal = 6.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.merchant.ifBlank { "Unknown" }, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(e.date.format(LongDate), color = Muted, fontSize = 13.sp)
                }
                Text(e.amountText(home), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (e.amount < 0) Green else Indigo)
            }
            Spacer(Modifier.height(14.dp))
            Field("Category", e.category)
            if (e.amount < 0) Field("Type", "Refund / return (deducted from ${e.category})")
            Field("Currency", e.currency)
            if (!e.currency.equals(home, ignoreCase = true)) {
                val counted = e.spend(home)
                Field(
                    "Counts as",
                    if (counted == null) "Waiting for an exchange rate: not in the totals yet (Settings → Exchange rates)"
                    else counted.money() + when {
                        e.fxSource == FX_MANUAL -> " (the amount you typed)"
                        e.fxRate != null -> " (1 ${e.currency} = ${fxRateText(e.fxRate)} $home)"
                        else -> ""
                    },
                )
            }
            Field("Payment", e.payment.ifBlank { "—" })
            Field("Description", e.description.ifBlank { "—" })
            Field("Source", when (e.source) {
                "app" -> "📱 Scanned in this app"
                "drive" -> "📁 Receipt in Google Drive"
                "slack" -> "💬 @n8n add in Slack"
                "manual" -> "✍️ Added in this app (no receipt)"
                else -> "Older entry"
            })
            if (e.isSplitPart) Field("Split", "✂️ Part of a split receipt: these items were moved out of the receipt's own category")
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (e.hasReceipt) Button(onClick = onViewReceipt, colors = ButtonDefaults.buttonColors(containerColor = Indigo), modifier = Modifier.weight(1f)) { Text("🧾  View receipt") }
                OutlinedButton(onClick = onEdit, enabled = e.editable, modifier = Modifier.weight(1f)) { Text("✎  Edit") }
            }
            if (e.splittable) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onSplit, modifier = Modifier.fillMaxWidth()) { Text("✂️  Items & split by category") }
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label.uppercase(), fontSize = 11.sp, color = Indigo, fontWeight = FontWeight.Bold)
        Text(value, fontSize = 15.sp)
    }
    HorizontalDivider(color = androidx.compose.ui.graphics.Color(0xFFEDEDED))
}

/**
 * Add (existing = null) or edit an expense. Amount is typed as a positive number; "Refund / return" stores it
 * negative, so it's deducted from the category, like the receipt ingest does for return receipts.
 */
@Composable
fun EditExpenseDialog(app: ExpenseApp, existing: Expense?, onDone: (String?) -> Unit) {
    val data by app.data.collectAsStateWithLifecycle()
    val home = app.settings.value.currency
    val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf(existing?.let { String.format(Locale.US, "%.2f", kotlin.math.abs(it.amount)) } ?: "") }
    var refund by remember { mutableStateOf((existing?.amount ?: 0.0) < 0) }
    var merchant by remember { mutableStateOf(existing?.merchant ?: "") }
    var category by remember { mutableStateOf(existing?.category ?: "") }
    var date by remember { mutableStateOf((existing?.date ?: LocalDate.now()).toString()) }
    var payment by remember { mutableStateOf(existing?.payment ?: "") }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    // A foreign expense can take the amount from the card statement; blank keeps what it counts as now.
    val foreign = existing != null && !existing.currency.equals(home, ignoreCase = true)
    var homeText by remember { mutableStateOf(existing?.takeIf { it.fxSource == FX_MANUAL }?.homeAmount?.let { String.format(Locale.US, "%.2f", kotlin.math.abs(it)) } ?: "") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val clientId = remember { java.util.UUID.randomUUID().toString() }
    var confirmDelete by remember { mutableStateOf(false) }
    // A receipt split by item has extra '<File ID>~<category>' rows; deleting the receipt deletes them too.
    val splitParts = existing?.takeIf { !it.isSplitPart }?.let { e -> data.expenses.filter { it.fileId.startsWith(e.fileId + "~") } } ?: emptyList()

    fun delete() {
        val e = existing ?: return
        confirmDelete = false
        busy = true
        error = null
        scope.launch {
            runCatching { app.delete(e.fileId) }
                .onSuccess { onDone(it) }
                .onFailure { error = it.message; busy = false }
        }
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this expense?") },
            text = {
                Text(
                    "${existing.merchant.ifBlank { "Unknown" }} · ${existing.amountText(home)} · ${existing.date}\n\n" +
                        (if (splitParts.isNotEmpty()) "Its split rows go too: " +
                            splitParts.joinToString(", ") { it.category + " " + it.amountText(home) } + ".\n\n" else "") +
                        (if (existing.hasReceipt) "The receipt file isn't deleted. " else "") +
                        "This can't be undone in the app."
                )
            },
            confirmButton = { TextButton(onClick = { delete() }) { Text("Delete", color = Red) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }

    fun submit() {
        val a = amount.replace(',', '.').replace("$", "").trim().toDoubleOrNull()
        error = when {
            a == null || a <= 0 -> "Enter the amount, e.g. 45.20"
            merchant.isBlank() -> "Enter the merchant"
            category.isBlank() -> "Pick a category"
            runCatching { LocalDate.parse(date.trim()) }.isFailure -> "Date must be YYYY-MM-DD"
            else -> null
        }
        val typedHome = homeText.replace(',', '.').replace("$", "").trim().takeIf { foreign && it.isNotEmpty() }?.toDoubleOrNull()
        if (error == null && foreign && homeText.isNotBlank() && (typedHome == null || typedHome <= 0)) error = "Enter the amount from your statement, e.g. 14.57"
        if (error != null) return
        val req = SaveRequest(
            fileId = existing?.fileId,
            clientId = if (existing == null) clientId else null,
            date = date.trim(),
            merchant = merchant.trim(),
            category = category,
            amount = if (refund) -a!! else a!!,
            paymentMethod = payment.trim().ifBlank { if (existing == null) "Unknown" else "" },
            description = description.trim(),
            homeAmount = typedHome,
        )
        busy = true
        scope.launch {
            runCatching { app.save(req) }
                .onSuccess { onDone(it) }
                .onFailure { error = it.message; busy = false }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDone(null) },
        title = { Text(if (existing == null) "Add an expense" else "Edit expense") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount (${existing?.currency ?: home})") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                if (foreign && existing != null) HomeAmountField(
                    home = home, value = homeText, onChange = { homeText = it },
                    counted = existing.spend(home), fxSource = existing.fxSource,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = refund, onCheckedChange = { refund = it })
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("Refund / return", fontSize = 14.sp)
                }
                OutlinedTextField(merchant, { merchant = it }, label = { Text("Merchant") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Category", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    data.categories.forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = c }, label = { Text(categoryEmoji(c) + " " + c) })
                    }
                }
                OutlinedTextField(date, { date = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = date == LocalDate.now().toString(), onClick = { date = LocalDate.now().toString() }, label = { Text("Today") })
                    FilterChip(selected = date == LocalDate.now().minusDays(1).toString(), onClick = { date = LocalDate.now().minusDays(1).toString() }, label = { Text("Yesterday") })
                }
                OutlinedTextField(payment, { payment = it }, label = { Text("Payment method (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it }, label = { Text("Description (optional)") }, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = Red, fontSize = 13.sp) }
                Text(
                    if (existing == null) "Saved on this phone."
                    else "The change is saved on this phone.",
                    fontSize = 12.sp, color = Muted,
                )
                if (existing != null) {
                    HorizontalDivider(Modifier.padding(top = 4.dp), color = androidx.compose.ui.graphics.Color(0xFFEDEDED))
                    if (existing.isSplitPart) Text(
                        "This row is part of a split receipt. To remove it, open the receipt's Items & split and move these items back.",
                        fontSize = 12.sp, color = Muted,
                    )
                    else OutlinedButton(
                        onClick = { confirmDelete = true }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Red),
                    ) { Text("🗑  Delete expense") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { submit() }, enabled = !busy) { Text(if (busy) "Saving…" else "Save") } },
        dismissButton = { TextButton(onClick = { onDone(null) }, enabled = !busy) { Text("Cancel") } },
    )
}

/** The amount in the home currency as the card statement shows it. [counted] is what the expense counts as now. */
@Composable
fun HomeAmountField(home: String, value: String, onChange: (String) -> Unit, counted: Double?, fxSource: String) {
    OutlinedTextField(
        value, onChange, label = { Text("Home amount ($home)") }, singleLine = true,
        placeholder = { Text("from your statement") },
        supportingText = {
            Text(
                when {
                    fxSource == FX_MANUAL -> "Counts as the amount you typed. Changing the amount above clears it."
                    counted != null -> "Counts as about ${counted.money()} now. Type the statement amount to use that instead."
                    else -> "Waiting for an exchange rate. Type the statement amount to count it now."
                },
                fontSize = 11.sp,
            )
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
    )
}
