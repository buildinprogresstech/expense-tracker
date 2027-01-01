package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import io.github.buildinprogresstech.expenses.core.ExpenseForm
import io.github.buildinprogresstech.expenses.core.FX_MANUAL
import io.github.buildinprogresstech.expenses.core.FormCheck
import io.github.buildinprogresstech.expenses.core.SaveRequest
import io.github.buildinprogresstech.expenses.core.checkExpenseForm
import io.github.buildinprogresstech.expenses.core.untilTomorrow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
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
                    if (counted == null) "Waiting for an exchange rate: not in the totals yet (Settings → Currency & rates)"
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
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
}

/** What the add/edit screen shows. [today] is passed in so the Today/Yesterday chips draw the same every time. */
data class EditExpenseUi(
    val form: ExpenseForm,
    val adding: Boolean,
    val currency: String,
    val home: String,
    val foreign: Boolean,
    val counted: Double?,
    val fxSource: String,
    val categories: List<String>,
    val today: LocalDate,
    val busy: Boolean = false,
    val error: String? = null,
    val isSplitPart: Boolean = false,
)

class EditExpenseActions(
    val onChange: (ExpenseForm) -> Unit = {},
    val onSave: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onDelete: () -> Unit = {},
)

/** The editor itself: a top bar (✕, title, Save) over a scrolling form. Needs a bounded height; the window host adds the insets. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun EditExpenseContent(ui: EditExpenseUi, on: EditExpenseActions) {
    val f = ui.form
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = on.onCancel, enabled = !ui.busy, modifier = Modifier.semantics { contentDescription = "Cancel" }) { Text("✕", fontSize = 20.sp) }
            Text(if (ui.adding) "Add an expense" else "Edit expense", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = on.onSave, enabled = !ui.busy) { Text(if (ui.busy) "Saving…" else "Save") }
        }
        // Outside the scrolling form, so a failed Save is seen whatever the form is scrolled to and with the keyboard up.
        ui.error?.let { Text(it, color = Red, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(f.amount, { on.onChange(f.copy(amount = it)) }, label = { Text("Amount (${ui.currency})") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            if (ui.foreign) HomeAmountField(
                home = ui.home, value = f.homeText, onChange = { on.onChange(f.copy(homeText = it)) },
                counted = ui.counted, fxSource = ui.fxSource,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = f.refund, onCheckedChange = { on.onChange(f.copy(refund = it)) })
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text("Refund / return", fontSize = 14.sp)
            }
            OutlinedTextField(f.merchant, { on.onChange(f.copy(merchant = it)) }, label = { Text("Merchant") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Category", style = MaterialTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ui.categories.forEach { c ->
                    FilterChip(selected = f.category == c, onClick = { on.onChange(f.copy(category = c)) }, label = { Text(categoryEmoji(c) + " " + c) })
                }
            }
            OutlinedTextField(f.date, { on.onChange(f.copy(date = it)) }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val today = ui.today.toString()
                val yesterday = ui.today.minusDays(1).toString()
                FilterChip(selected = f.date == today, onClick = { on.onChange(f.copy(date = today)) }, label = { Text("Today") })
                FilterChip(selected = f.date == yesterday, onClick = { on.onChange(f.copy(date = yesterday)) }, label = { Text("Yesterday") })
            }
            OutlinedTextField(f.payment, { on.onChange(f.copy(payment = it)) }, label = { Text("Payment method (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            // A fixed height range: the field doesn't grow with every line, longer text scrolls inside it.
            // Keep the whole box above the keyboard while typing, not only the cursor line.
            val descriptionRequester = remember { BringIntoViewRequester() }
            var descriptionFocused by remember { mutableStateOf(false) }
            // Only once the keyboard has stopped moving: isImeVisible turns true before imePadding has shrunk the form,
            // so bringing it into view then left the box half under the keyboard until the first keystroke.
            val ime = WindowInsets.ime
            val imeTarget = WindowInsets.imeAnimationTarget
            val density = LocalDensity.current
            LaunchedEffect(descriptionFocused, f.description) {
                if (!descriptionFocused) return@LaunchedEffect
                snapshotFlow { ime.getBottom(density).takeIf { it == imeTarget.getBottom(density) } }
                    .filterNotNull()
                    .distinctUntilChanged()
                    .collect {
                        withFrameNanos {}   // let the form be laid out at its new height first
                        descriptionRequester.bringIntoView()
                    }
            }
            OutlinedTextField(f.description, { on.onChange(f.copy(description = it)) }, label = { Text("Description (optional)") },
                minLines = 2, maxLines = 5,
                modifier = Modifier.fillMaxWidth().bringIntoViewRequester(descriptionRequester).onFocusChanged { descriptionFocused = it.isFocused })
            Text(
                if (ui.adding) "Saved on this phone."
                else "The change is saved on this phone.",
                fontSize = 12.sp, color = Muted,
            )
            if (!ui.adding) {
                HorizontalDivider(Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                if (ui.isSplitPart) Text(
                    "This row is part of a split receipt. To remove it, open the receipt's Items & split and move these items back.",
                    fontSize = 12.sp, color = Muted,
                )
                else OutlinedButton(
                    onClick = on.onDelete, enabled = !ui.busy, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Red),
                ) { Text("🗑  Delete expense") }
            }
        }
    }
}

/**
 * Add (existing = null) or edit an expense. Amount is typed as a positive number; "Refund / return" stores it
 * negative, so it's deducted from the category, like the receipt ingest does for return receipts.
 */
@Composable
fun EditExpenseDialog(
    app: ExpenseApp,
    existing: Expense?,
    onDone: (String?) -> Unit,
    saveRow: suspend (SaveRequest) -> String = app::save,
    deleteRow: suspend (String) -> String = app::delete,
) {
    val data by app.data.collectAsStateWithLifecycle()
    val home = app.settings.value.currency
    val scope = rememberCoroutineScope()
    // Read again at midnight and whenever the app comes back, so Today and Yesterday stay right if the editor stays open.
    var today by remember { mutableStateOf(LocalDate.now()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { today = LocalDate.now() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(untilTomorrow(ZonedDateTime.now()).toMillis() + 1_000)
            today = LocalDate.now()
        }
    }
    // Saved with the screen, so a half-typed edit survives the activity being recreated or the app being killed in the background.
    var form by rememberSaveable(stateSaver = ExpenseFormSaver) {
        mutableStateOf(
            ExpenseForm(
                amount = existing?.let { String.format(Locale.US, "%.2f", kotlin.math.abs(it.amount)) } ?: "",
                refund = (existing?.amount ?: 0.0) < 0,
                merchant = existing?.merchant ?: "",
                category = existing?.category ?: "",
                date = (existing?.date ?: today).toString(),
                payment = existing?.payment ?: "",
                description = existing?.description ?: "",
                // A foreign expense can take the amount from the card statement; blank keeps what it counts as now.
                homeText = existing?.takeIf { it.fxSource == FX_MANUAL }?.homeAmount?.let { String.format(Locale.US, "%.2f", kotlin.math.abs(it)) } ?: "",
            )
        )
    }
    val foreign = existing != null && !existing.currency.equals(home, ignoreCase = true)
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val clientId = rememberSaveable { java.util.UUID.randomUUID().toString() }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // A receipt split by item has extra '<File ID>~<category>' rows; deleting the receipt deletes them too.
    val splitParts = existing?.takeIf { !it.isSplitPart }?.let { e -> data.expenses.filter { it.fileId.startsWith(e.fileId + "~") } } ?: emptyList()

    fun delete() {
        val e = existing ?: return
        confirmDelete = false
        busy = true
        error = null
        scope.launch {
            runCatching { deleteRow(e.fileId) }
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
        val req = when (val check = checkExpenseForm(form, existing?.fileId, clientId, foreign)) {
            is FormCheck.Invalid -> { error = check.message; return }
            is FormCheck.Ok -> check.request
        }
        error = null
        busy = true
        scope.launch {
            runCatching { saveRow(req) }
                .onSuccess { onDone(it) }
                .onFailure { error = it.message; busy = false }
        }
    }

    val ui = EditExpenseUi(
        form = form, adding = existing == null, currency = existing?.currency ?: home, home = home, foreign = foreign,
        counted = existing?.spend(home), fxSource = existing?.fxSource ?: "", categories = data.categories, today = today,
        busy = busy, error = error, isSplitPart = existing?.isSplitPart == true,
    )
    // Full screen, not a centred dialog: nothing re-centres when the keyboard or the description changes height.
    Dialog(onDismissRequest = { if (!busy) onDone(null) }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // The dialog is its own window with a fixed light surface: dark status and navigation icons, in light and dark mode.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            if (window != null) WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = true
                isAppearanceLightNavigationBars = true
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                EditExpenseContent(
                    ui,
                    EditExpenseActions(
                        onChange = { form = it },
                        onSave = { submit() },
                        onCancel = { onDone(null) },
                        onDelete = { confirmDelete = true },
                    ),
                )
            }
        }
    }
}


/** Keeps a typed [ExpenseForm] in the saved instance state (it's in :core, so it isn't Parcelable). */
internal val ExpenseFormSaver = listSaver<ExpenseForm, Any>(
    save = { listOf(it.amount, it.refund, it.merchant, it.category, it.date, it.payment, it.description, it.homeText) },
    restore = {
        ExpenseForm(it[0] as String, it[1] as Boolean, it[2] as String, it[3] as String, it[4] as String, it[5] as String, it[6] as String, it[7] as String)
    },
)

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
