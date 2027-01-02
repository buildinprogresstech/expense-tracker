package io.github.buildinprogresstech.expenses

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.buildinprogresstech.expenses.core.BUDGET_SO_FAR
import io.github.buildinprogresstech.expenses.core.BudgetLine
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.LineKind
import io.github.buildinprogresstech.expenses.core.budgetText
import io.github.buildinprogresstech.expenses.core.money
import io.github.buildinprogresstech.expenses.core.parsePrice

/** The open category's slice of the Planner state shown in its edit sheet (ADR 0036). */
data class CategorySheetState(
    val category: String,
    val group: String,
    val groups: List<String>,
    val plan: BudgetPlan?,              // saved (derived for broken-down categories)
    val lines: List<BudgetLine>,        // linesOf(category, state.lines)
    val spending: String?,              // progressLine(...)
    val examples: List<String>,         // itemExamples[category].orEmpty()
    val currency: String,
    val status: String?,
    val busy: Boolean,
    val typed: String?,                 // plain amount draft; null = saved value
    val period: BudgetPeriod?,          // plain period draft; null = saved value
    val lineTyped: Map<String, String>, // by item id, this category's items only
    val linePeriods: Map<String, BudgetPeriod>,
) {
    /** True when a draft would change something, with today's changedTyped/changedPeriods/changedLineTyped/changedLinePeriods rules. */
    val dirty: Boolean
        get() {
            if (lines.isNotEmpty()) {
                val ordinaryIds = lines.filter { it.kind == LineKind.LINE }.associateBy { it.id }
                return lineTyped.keys.any { it in ordinaryIds } ||
                    linePeriods.any { (id, p) -> ordinaryIds[id]?.let { it.period != p } == true }
            }
            return typed != null ||
                (period != null && period != (plan?.period ?: BudgetPeriod.MONTHLY) &&
                    (plan != null || !typed.isNullOrBlank()))
        }
}

/** Callbacks for the category edit sheet; drafts pass null to go back to the saved value (ADR 0036). */
data class CategorySheetActions(
    val onTyped: (String?) -> Unit = {},
    val onPeriod: (BudgetPeriod?) -> Unit = {},
    val onLineTyped: (id: String, text: String?) -> Unit = { _, _ -> },
    val onLinePeriod: (id: String, period: BudgetPeriod?) -> Unit = { _, _ -> },
    val onSave: () -> Unit = {},
    val onMoveToGroup: (String) -> Unit = {},
    val onBreakDown: () -> Unit = {},
    val onAddItem: () -> Unit = {},
    val onBackToOneAmount: () -> Unit = {},
    val onRenameItem: (BudgetLine) -> Unit = {},
    val onMoveItem: (BudgetLine) -> Unit = {},
    val onReorderItem: (id: String, by: Int) -> Unit = { _, _ -> },
    val onRemoveItem: (id: String) -> Unit = {},
    val onRemoveAdjustment: () -> Unit = {},
)

/** The stateless body of a category's edit sheet: amount, breakdown items, group chip and Save (ADR 0036). */
@Composable
fun CategorySheetContent(state: CategorySheetState, actions: CategorySheetActions) {
    val c = state.category
    Column(
        Modifier.fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${categoryEmoji(c)} $c",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            var groupMenuOpen by remember { mutableStateOf(false) }
            Box {
                TextButton(
                    onClick = { groupMenuOpen = true },
                    modifier = Modifier.testTag("group-of-$c"),
                ) { Text("${state.group} ▾", fontSize = 13.sp) }
                DropdownMenu(expanded = groupMenuOpen, onDismissRequest = { groupMenuOpen = false }) {
                    state.groups.forEach { g ->
                        DropdownMenuItem(
                            text = { Text(g) },
                            onClick = { groupMenuOpen = false; actions.onMoveToGroup(g) },
                        )
                    }
                }
            }
        }

        state.spending?.let { Text(it, fontSize = 12.sp, color = Muted) }
        if (state.status != null) {
            Box(
                Modifier.testTag("sheet-status").semantics(mergeDescendants = true) {},
            ) { Status(state.status) }
        }

        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.lines.isEmpty()) {
                val savedPeriod = state.plan?.period ?: BudgetPeriod.MONTHLY
                val curPeriod = state.period ?: savedPeriod
                val savedText = budgetText(state.plan?.amount, state.currency)
                val shownText = state.typed ?: savedText
                Text("Budget", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PeriodToggle(
                        period = curPeriod,
                        onPick = { actions.onPeriod(if (it == savedPeriod) null else it) },
                        monthlyTag = "period-$c-monthly",
                        yearlyTag = "period-$c-yearly",
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        shownText,
                        { text -> actions.onTyped(if (text == savedText) null else text) },
                        placeholder = { Text("No budget", fontSize = 12.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.width(140.dp).testTag("budget-$c"),
                    )
                }
                if (curPeriod == BudgetPeriod.YEARLY) {
                    val yearly = parsePrice(shownText, state.currency)
                    if (yearly != null && yearly > 0) {
                        Text("≈ ${(yearly / 12).money()} a month", fontSize = 12.sp, color = Muted)
                    }
                }

                Text("Break it down · optional", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                val outline = MaterialTheme.colorScheme.outlineVariant
                Column(
                    Modifier.fillMaxWidth()
                        .drawBehind {
                            drawRoundRect(
                                color = outline,
                                cornerRadius = CornerRadius(12.dp.toPx()),
                                style = Stroke(
                                    width = 1.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
                                ),
                            )
                        }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val examples = state.examples
                    Text(
                        if (examples.size >= 2) {
                            "Plan $c as items, like ${examples[0]} and ${examples[1]}. The budget becomes their total."
                        } else {
                            "Plan $c as items, each with its own amount. The budget becomes their total."
                        },
                        fontSize = 13.sp,
                    )
                    if (state.plan != null && state.plan.amount > 0) {
                        Text(
                            "Your ${amountText(state.plan)} becomes the first item, \"$BUDGET_SO_FAR\".",
                            fontSize = 12.sp,
                            color = Muted,
                        )
                    }
                    TextButton(
                        onClick = actions.onBreakDown,
                        enabled = !state.dirty,
                        modifier = Modifier.testTag("split-$c"),
                    ) { Text("Break down $c") }
                    if (state.dirty) {
                        Text("Save your amount first, then break it down.", fontSize = 12.sp, color = Muted)
                    }
                }
            } else {
                Text(
                    "Budget · ${state.plan?.let { amountText(it) } ?: "No budget"}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text("$c is made of these items:", fontSize = 13.sp)
                val ordinary = state.lines.filter { it.kind == LineKind.LINE }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    Box(
                        Modifier.width(2.dp).fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primaryContainer),
                    )
                    Column(
                        Modifier.weight(1f).padding(start = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.lines.forEachIndexed { pos, line ->
                            key(line.id) {
                                if (line.kind == LineKind.ADJUSTMENT) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                            .background(Amber.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                                            .padding(start = 8.dp),
                                    ) {
                                        Text("Adjustment · from the review", fontSize = 13.sp, modifier = Modifier.weight(1f))
                                        Column(horizontalAlignment = Alignment.End) {
                                            val suffix = if (line.period == BudgetPeriod.YEARLY) " a year" else ""
                                            Text(line.amount.money().replace("-", "−") + suffix, fontSize = 14.sp)
                                            if (line.period == BudgetPeriod.YEARLY) {
                                                Text(
                                                    "≈ ${(line.amount / 12).money().replace("-", "−")} a month",
                                                    fontSize = 12.sp,
                                                    color = Muted,
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = actions.onRemoveAdjustment,
                                            modifier = Modifier.testTag("remove-adjustment-$c"),
                                        ) { Text("✕") }
                                    }
                                } else {
                                    val ordinaryIndex = ordinary.indexOfFirst { it.id == line.id }
                                    val linePeriod = state.linePeriods[line.id] ?: line.period
                                    val savedLineText = budgetText(line.amount, state.currency)
                                    val shownLineText = state.lineTyped[line.id] ?: savedLineText
                                    val lineHasDraft = state.lineTyped.containsKey(line.id) ||
                                        (state.linePeriods[line.id]?.let { it != line.period } == true)
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        var lineMenuOpen by remember { mutableStateOf(false) }
                                        Box {
                                            TextButton(
                                                onClick = { lineMenuOpen = true },
                                                modifier = Modifier.testTag("line-menu-$c-$pos"),
                                            ) {
                                                Text(line.name, fontSize = 14.sp)
                                                Spacer(Modifier.width(4.dp))
                                                Text("⋮", fontSize = 14.sp)
                                            }
                                            DropdownMenu(expanded = lineMenuOpen, onDismissRequest = { lineMenuOpen = false }) {
                                                DropdownMenuItem(
                                                    text = { Text("Rename") },
                                                    onClick = { lineMenuOpen = false; actions.onRenameItem(line) },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(if (lineHasDraft) "Move to… (save first)" else "Move to…") },
                                                    enabled = !lineHasDraft,
                                                    onClick = { lineMenuOpen = false; actions.onMoveItem(line) },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Move up") },
                                                    enabled = ordinaryIndex > 0,
                                                    onClick = { lineMenuOpen = false; actions.onReorderItem(line.id, -1) },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Move down") },
                                                    enabled = ordinaryIndex in 0 until ordinary.lastIndex,
                                                    onClick = { lineMenuOpen = false; actions.onReorderItem(line.id, 1) },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Remove") },
                                                    onClick = { lineMenuOpen = false; actions.onRemoveItem(line.id) },
                                                )
                                            }
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            PeriodToggle(
                                                period = linePeriod,
                                                onPick = { p -> actions.onLinePeriod(line.id, if (p == line.period) null else p) },
                                                monthlyTag = "line-period-$c-$pos-monthly",
                                                yearlyTag = "line-period-$c-$pos-yearly",
                                                modifier = Modifier.weight(1f),
                                            )
                                            OutlinedTextField(
                                                shownLineText,
                                                { text -> actions.onLineTyped(line.id, if (text == savedLineText) null else text) },
                                                placeholder = { Text("0", fontSize = 12.sp) },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                modifier = Modifier.width(110.dp).testTag("line-$c-$pos"),
                                            )
                                        }
                                        if (linePeriod == BudgetPeriod.YEARLY) {
                                            val yearly = parsePrice(shownLineText, state.currency)
                                            if (yearly != null && yearly > 0) {
                                                Text("≈ ${(yearly / 12).money()} a month", fontSize = 12.sp, color = Muted)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (ordinary.any { it.name == BUDGET_SO_FAR }) {
                    Text("Fill in the items, then lower or remove \"$BUDGET_SO_FAR\".", fontSize = 12.sp, color = Muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = actions.onAddItem,
                        modifier = Modifier.testTag("add-line-$c"),
                    ) { Text("＋ Add an item") }
                    TextButton(
                        onClick = actions.onBackToOneAmount,
                        modifier = Modifier.testTag("unsplit-$c"),
                    ) { Text("Back to one amount") }
                }
            }
        }

        Button(
            onClick = actions.onSave,
            enabled = state.dirty && !state.busy,
            colors = ButtonDefaults.buttonColors(containerColor = Indigo),
            modifier = Modifier.fillMaxWidth().testTag("sheet-save"),
        ) { Text("Save") }
    }
}

/** [CategorySheetContent] in a bottom sheet that asks before dropping unsaved changes (ADR 0036). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CategorySheet(state: CategorySheetState, actions: CategorySheetActions, onClose: () -> Unit) {
    var askDiscard by remember { mutableStateOf(false) }
    // Read through State: the sheet keeps the first lambdas it gets.
    val dirty by rememberUpdatedState(state.dirty)
    val busy by rememberUpdatedState(state.busy)
    val close by rememberUpdatedState(onClose)
    var shownSheet by remember { mutableStateOf<SheetState?>(null) }

    // One stable instance: it's a rememberSaveable key of the sheet state, so a new lambda would reset the sheet.
    val confirm = remember {
        { target: SheetValue ->
            val allowed = target != SheetValue.Hidden || !dirty
            // Not while still opening: the opening animation can ask about Hidden too.
            if (!allowed && !busy && shownSheet?.isVisible == true) askDiscard = true
            allowed
        }
    }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded), // no half-open stop
        confirmValueChange = confirm,
    )
    SideEffect { shownSheet = sheetState }

    ModalBottomSheet(
        onDismissRequest = { if (!dirty) close() else if (!busy) askDiscard = true },
        sheetState = sheetState,
        // Material's own Back leaves the sheet scaled down after a veto.
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !state.dirty),
    ) {
        val imeVisible = WindowInsets.isImeVisible
        // Inside the content, so it's registered with the sheet's window and not the activity's.
        // While the keyboard is open Back belongs to it; ours would otherwise win because it's registered later.
        BackHandler(enabled = state.dirty && !imeVisible) { if (!busy) askDiscard = true }
        // The sheet is its own window, so its tags need their own testTagsAsResourceId for Maestro.
        Column(Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }) {
            CategorySheetContent(state, actions)
        }
    }

    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            modifier = Modifier.semantics { testTagsAsResourceId = true }, // its own window
            title = { Text("Discard changes to ${state.category}?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        askDiscard = false
                        actions.onTyped(null)
                        actions.onPeriod(null)
                        state.lines.forEach {
                            actions.onLineTyped(it.id, null)
                            actions.onLinePeriod(it.id, null)
                        }
                        onClose()
                    },
                    modifier = Modifier.testTag("discard-confirm"),
                ) { Text("Discard", color = Red) }
            },
            dismissButton = {
                TextButton(onClick = { askDiscard = false }, modifier = Modifier.testTag("discard-keep")) { Text("Keep editing") }
            },
        )
    }
}

/** The Monthly/Yearly segmented toggle shared by the one-amount and item rows (ADR 0036). */
@Composable
private fun PeriodToggle(
    period: BudgetPeriod,
    onPick: (BudgetPeriod) -> Unit,
    monthlyTag: String,
    yearlyTag: String,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier) {
        SegmentedButton(
            selected = period == BudgetPeriod.MONTHLY,
            onClick = { onPick(BudgetPeriod.MONTHLY) },
            shape = SegmentedButtonDefaults.itemShape(0, 2),
            icon = {}, // no ✓: it leaves too little room for "Monthly"
            modifier = Modifier.testTag(monthlyTag),
        ) { Text("Monthly", fontSize = 12.sp, maxLines = 1, softWrap = false) }
        SegmentedButton(
            selected = period == BudgetPeriod.YEARLY,
            onClick = { onPick(BudgetPeriod.YEARLY) },
            shape = SegmentedButtonDefaults.itemShape(1, 2),
            icon = {}, // no ✓: it leaves too little room for "Monthly"
            modifier = Modifier.testTag(yearlyTag),
        ) { Text("Yearly", fontSize = 12.sp, maxLines = 1, softWrap = false) }
    }
}
