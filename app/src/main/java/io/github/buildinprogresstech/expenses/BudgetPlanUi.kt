package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.buildinprogresstech.expenses.core.DEFAULT_REVIEW_THRESHOLD
import io.github.buildinprogresstech.expenses.core.BudgetLine
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.BudgetPlan
import io.github.buildinprogresstech.expenses.core.GroupEdit
import io.github.buildinprogresstech.expenses.core.LineEdit
import io.github.buildinprogresstech.expenses.core.LineKind
import io.github.buildinprogresstech.expenses.core.PlanProgress
import io.github.buildinprogresstech.expenses.core.REVIEW_MONTHS
import io.github.buildinprogresstech.expenses.core.YEARLY_REVIEW_MONTHS
import io.github.buildinprogresstech.expenses.core.ReviewItem
import io.github.buildinprogresstech.expenses.core.StarterCategory
import io.github.buildinprogresstech.expenses.core.addLineProblem
import io.github.buildinprogresstech.expenses.core.budgetReview
import io.github.buildinprogresstech.expenses.core.budgetSummary
import io.github.buildinprogresstech.expenses.core.budgetText
import io.github.buildinprogresstech.expenses.core.budgetedFirst
import io.github.buildinprogresstech.expenses.core.derivedPlan
import io.github.buildinprogresstech.expenses.core.fallbackGroup
import io.github.buildinprogresstech.expenses.core.fullMonthsBefore
import io.github.buildinprogresstech.expenses.core.hiddenCategories
import io.github.buildinprogresstech.expenses.core.keepUntil
import io.github.buildinprogresstech.expenses.core.lastMonthSpend
import io.github.buildinprogresstech.expenses.core.linesOf
import io.github.buildinprogresstech.expenses.core.money
import io.github.buildinprogresstech.expenses.core.missingStarters
import io.github.buildinprogresstech.expenses.core.paceOverrun
import io.github.buildinprogresstech.expenses.core.parseIncome
import io.github.buildinprogresstech.expenses.core.planProgress
import io.github.buildinprogresstech.expenses.core.renameLineProblem
import io.github.buildinprogresstech.expenses.core.starterLines
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

data class BudgetPlanState(
    val categories: List<String>,
    val groups: List<String>,
    val categoryGroups: Map<String, String>,
    val plans: Map<String, BudgetPlan>,
    val income: Double?,
    val currency: String,
    val starters: List<StarterCategory>,
    val status: String? = null,
    val busy: Boolean = false,
    val saves: Int = 0,
    val review: List<ReviewItem> = emptyList(),
    val reviewMonthLabels: List<String> = emptyList(),
    val lastMonth: Map<String, Double> = emptyMap(),
    val lastMonthLabel: String = "",
    val paceOverrun: Double = 0.0,
    val paceLabel: String = "",
    val lines: List<BudgetLine> = emptyList(),
    val reviewThreshold: Int? = DEFAULT_REVIEW_THRESHOLD,
    val progress: Map<String, PlanProgress> = emptyMap(),
    val itemExamples: Map<String, List<String>> = emptyMap(),
)

data class BudgetPlanActions(
    val onSaveIncome: (String) -> Unit = {},
    val onSaveBudgets: (
        Map<String, String>,
        Map<String, BudgetPeriod>,
        Map<String, String>,
        Map<String, BudgetPeriod>,
    ) -> Unit = { _, _, _, _ -> },
    val onLineEdit: (LineEdit) -> Unit = {},
    val onMoveCategory: (String, String) -> Unit = { _, _ -> },
    val onGroupEdit: (GroupEdit) -> Unit = {},
    val onAddStarters: (List<String>) -> Unit = {},
    val onReviewSet: (ReviewItem, Map<String, Double>) -> Unit = { _, _ -> },
    val onReviewKeep: (String) -> Unit = {},
    val onPickThreshold: (Int?) -> Unit = {},
    val onClearStatus: () -> Unit = {},
)

private val TextMapSaver = listSaver<Map<String, String>, String>(
    save = { m -> m.flatMap { (k, v) -> listOf(k, v) } },
    restore = { l -> l.chunked(2).associate { it[0] to it[1] } },
)
private val PeriodMapSaver = listSaver<Map<String, BudgetPeriod>, String>(
    save = { m -> m.flatMap { (k, v) -> listOf(k, v.name) } },
    restore = { l -> l.chunked(2).associate { it[0] to BudgetPeriod.valueOf(it[1]) } },
)

/** The Budget plan page without the app behind it, so it can be previewed and tested. */
@Composable
fun BudgetPlanContent(state: BudgetPlanState, actions: BudgetPlanActions) {
    fun savedPlan(c: String) = state.plans.entries.firstOrNull { it.key.equals(c, ignoreCase = true) }?.value
    fun savedPeriod(c: String) = savedPlan(c)?.period ?: BudgetPeriod.MONTHLY

    // Typed amounts and period picks are kept by category name until saved (state.saves bumps on a save);
    // they are saveable so a tab switch or recreation keeps them (ADR 0032, 0036).
    var typed by rememberSaveable(state.saves, stateSaver = TextMapSaver) { mutableStateOf(emptyMap<String, String>()) }
    var periods by rememberSaveable(state.saves, stateSaver = PeriodMapSaver) { mutableStateOf(emptyMap<String, BudgetPeriod>()) }
    val changedTyped = typed.filterKeys { it in state.categories && linesOf(it, state.lines).isEmpty() }
    // A period pick only counts for a category with a saved budget or a typed amount; otherwise there's nothing to save.
    val changedPeriods = periods.filter { (c, p) ->
        c in state.categories && linesOf(c, state.lines).isEmpty() &&
            p != savedPeriod(c) && (savedPlan(c) != null || !typed[c].isNullOrBlank())
    }
    var lineTyped by rememberSaveable(state.saves, stateSaver = TextMapSaver) { mutableStateOf(emptyMap<String, String>()) }
    var linePeriods by rememberSaveable(state.saves, stateSaver = PeriodMapSaver) { mutableStateOf(emptyMap<String, BudgetPeriod>()) }
    val ordinaryLines = state.lines.filter { it.kind == LineKind.LINE }
    val changedLineTyped = lineTyped.filterKeys { id -> ordinaryLines.any { it.id == id } }
    val changedLinePeriods = linePeriods.filter { (id, p) -> ordinaryLines.any { it.id == id && it.period != p } }

    var openCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var openedAtSaves by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(state.saves) {
        if (openCategory != null && state.saves != openedAtSaves) openCategory = null
    }
    val openCat = openCategory?.let { open -> state.categories.firstOrNull { it.equals(open, ignoreCase = true) } }
    LaunchedEffect(openCategory, openCat) {
        if (openCategory != null && openCat == null) openCategory = null
    }

    var addLineCategory by remember { mutableStateOf<String?>(null) }
    var renameLine by remember { mutableStateOf<BudgetLine?>(null) }
    var renameLineInput by remember { mutableStateOf("") }
    var renameLineProblemText by remember { mutableStateOf<String?>(null) }
    var moveTarget by remember { mutableStateOf<LineMoveTarget?>(null) }
    var unsplitCategory by remember { mutableStateOf<String?>(null) }

    var incomeOpen by rememberSaveable { mutableStateOf(false) }
    var incomeText by rememberSaveable { mutableStateOf(state.income?.let { budgetText(it, state.currency) }.orEmpty()) }
    val openIncome: () -> Unit = {
        incomeText = state.income?.let { budgetText(it, state.currency) }.orEmpty()
        incomeOpen = true
    }
    var newGroup by rememberSaveable(state.groups) { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var removeTarget by remember { mutableStateOf<String?>(null) }
    var removeMoveTo by remember(removeTarget) { mutableStateOf("") }

    val summary = budgetSummary(state.income, state.groups, state.categoryGroups, state.plans.mapValues { it.value.monthly })

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding().imePadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
            Text("Budget plan", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Status(state.status) }

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.review.forEach { item ->
                key(item.over.category) {
                    BudgetReviewCard(
                        item = item,
                        left = summary.left,
                        totalPlanned = summary.planned,
                        monthLabels = state.reviewMonthLabels,
                        onSet = { changes -> actions.onReviewSet(item, changes) },
                        onKeep = actions.onReviewKeep,
                    )
                }
            }
            Box(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button, onClickLabel = "Edit income", onClick = openIncome)
                    .testTag("plan-summary"),
            ) {
                SectionCard("Plan summary") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            val income = state.income
                            if (income != null) {
                                Text("Income ${income.money()}", fontSize = 14.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = openIncome, modifier = Modifier.testTag("edit-income")) { Text("Edit income") }
                            } else {
                                Text("Add your income to see what's left to save.", fontSize = 13.sp, color = Muted, modifier = Modifier.weight(1f))
                                TextButton(onClick = openIncome, modifier = Modifier.testTag("edit-income")) { Text("Add income") }
                            }
                        }
                        summary.byGroup.forEach { (name, amount) -> Text("$name ${amount.money()}", fontSize = 14.sp) }
                        Text("Total planned ${summary.planned.money()} a month", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        val left = summary.left
                        when {
                            state.income == null || left == null -> Unit
                            left < 0 ->
                                Text("Planned ${(-left).money()} more than your income.", fontSize = 13.sp, color = Red)
                            else -> {
                                Text(
                                    "Left to save ${left.money()} (${((summary.leftShare ?: 0.0) * 100).roundToInt()}%)",
                                    fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                )
                                if (summary.belowTarget) {
                                    Text("Aim to keep at least 5% for saving.", fontSize = 13.sp, color = Amber)
                                }
                            }
                        }
                        val income = state.income
                        if (income != null && left != null && state.paceOverrun > 0) {
                            val paceLeft = left - state.paceOverrun
                            if (paceLeft >= 0) {
                                val pct = (paceLeft / income * 100).roundToInt()
                                Text("At ${state.paceLabel} spending: ${paceLeft.money()} left ($pct%)", fontSize = 13.sp, color = Amber)
                            } else {
                                Text("At ${state.paceLabel} spending: ${(-paceLeft).money()} short", fontSize = 13.sp, color = Red)
                            }
                            Text("Counts only categories that went over their budget.", fontSize = 12.sp, color = Muted)
                        }
                    }
                }
            }

            state.groups.forEachIndexed { index, group ->
                val groupMonthly = summary.byGroup.firstOrNull { it.first == group }?.second ?: 0.0
                val groupCats = state.categories.filter { c -> state.categoryGroups[c] == group }
                SectionCard(
                    title = group,
                    action = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${groupMonthly.money()} a month", fontSize = 13.sp, color = Muted)
                            var menuOpen by remember { mutableStateOf(false) }
                            Box {
                                TextButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("group-menu-$group")) {
                                    Text("⋮", fontSize = 18.sp)
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Rename") },
                                        onClick = { menuOpen = false; renameInput = group; renameTarget = group },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Move up") },
                                        enabled = index > 0,
                                        onClick = { menuOpen = false; actions.onGroupEdit(GroupEdit.Move(group, -1)) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Move down") },
                                        enabled = index < state.groups.lastIndex,
                                        onClick = { menuOpen = false; actions.onGroupEdit(GroupEdit.Move(group, 1)) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Remove") },
                                        enabled = state.groups.size > 1,
                                        onClick = {
                                            menuOpen = false
                                            removeMoveTo = state.groups.firstOrNull { it != group }.orEmpty()
                                            removeTarget = group
                                        },
                                    )
                                }
                            }
                        }
                    },
                ) {
                    if (groupCats.isEmpty()) {
                        Text("No categories yet. Move one here from its sheet.", fontSize = 13.sp, color = Muted)
                    } else {
                        val ordered = budgetedFirst(groupCats, state.plans)
                        ordered.forEachIndexed { rowIndex, c ->
                            key(c) {
                                PlanCategoryRow(
                                    category = c,
                                    plan = savedPlan(c),
                                    lines = linesOf(c, state.lines),
                                    progress = state.progress[c],
                                    lastMonth = state.lastMonth[c],
                                    lastMonthLabel = state.lastMonthLabel,
                                    onOpen = {
                                        openedAtSaves = state.saves
                                        openCategory = c
                                        actions.onClearStatus()
                                    },
                                )
                            }
                            if (rowIndex < ordered.lastIndex) HorizontalDivider()
                        }
                    }
                }
            }

            Text("Total: ${summary.planned.money()} a month", fontSize = 14.sp, fontWeight = FontWeight.Medium)

            val unassignedLines = state.lines.filter { it.category.isEmpty() }
            if (unassignedLines.isNotEmpty()) {
                SectionCard("Needs a category") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        unassignedLines.groupBy { it.removedFrom }.forEach { (removedFrom, groupLines) ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "You removed ${categoryEmoji(removedFrom)} $removedFrom. Its items aren't counted until you move them. Your $removedFrom expenses are unchanged.",
                                    fontSize = 13.sp,
                                )
                                groupLines.sortedBy { it.position }.forEach { l ->
                                    Text(
                                        "${l.name} · ${l.amount.money()} ${if (l.period == BudgetPeriod.YEARLY) "a year" else "a month"}",
                                        fontSize = 13.sp, color = Muted,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = { moveTarget = LineMoveTarget.Removed(removedFrom) },
                                        modifier = Modifier.testTag("assign-$removedFrom"),
                                    ) { Text("Move to…") }
                                    TextButton(
                                        onClick = { actions.onLineEdit(LineEdit.DeleteRemoved(removedFrom)) },
                                        modifier = Modifier.testTag("delete-unassigned-$removedFrom"),
                                    ) { Text("Delete items") }
                                }
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    newGroup,
                    { newGroup = it },
                    placeholder = { Text("Group name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("new-group"),
                )
                Button(
                    enabled = newGroup.isNotBlank() && !state.busy,
                    onClick = { actions.onGroupEdit(GroupEdit.Add(newGroup)); newGroup = "" },
                    modifier = Modifier.testTag("add-group"),
                ) { Text("Add group") }
            }

            if (state.starters.isNotEmpty()) {
                var selected by remember(state.starters) { mutableStateOf(emptySet<String>()) }
                val count = state.starters.count { it.name in selected }
                SectionCard("Household categories") {
                    Text(
                        "From the household budget template. New categories are also offered to Gemini when it reads receipts.",
                        fontSize = 12.sp, color = Muted,
                    )
                    Spacer(Modifier.height(6.dp))
                    state.starters.forEach { s ->
                        val checked = s.name in selected
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { selected = if (checked) selected - s.name else selected + s.name },
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { on -> selected = if (on) selected + s.name else selected - s.name })
                            Column {
                                Text("${s.emoji} ${s.name} · ${s.group}", fontSize = 14.sp)
                                Text(s.hint, fontSize = 12.sp, color = Muted)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        enabled = count > 0 && !state.busy,
                        onClick = {
                            actions.onAddStarters(state.starters.map { it.name }.filter { it in selected })
                            selected = emptySet()
                        },
                    ) { Text("Add selected ($count)") }
                }
            }
            SectionCard("Budget review") { ReviewThresholdContent(state.reviewThreshold, actions.onPickThreshold) }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (openCat != null) {
        val c = openCat
        val catLines = linesOf(c, state.lines)
        val ids = catLines.map { it.id }.toSet()
        // Read and write the delegated maps directly so back-to-back calls always see the latest drafts.
        val closeSheet: () -> Unit = {
            typed = typed - c
            periods = periods - c
            lineTyped = lineTyped - ids
            linePeriods = linePeriods - ids
            openCategory = null
        }
        CategorySheet(
            state = CategorySheetState(
                category = c,
                group = state.categoryGroups[c] ?: if (state.groups.isEmpty()) "" else fallbackGroup(state.groups),
                groups = state.groups,
                plan = savedPlan(c),
                lines = catLines,
                spending = progressLine(state.progress[c], state.lastMonth[c], state.lastMonthLabel),
                examples = state.itemExamples[c].orEmpty(),
                currency = state.currency,
                status = state.status,
                busy = state.busy,
                typed = typed[c],
                period = periods[c],
                lineTyped = lineTyped.filterKeys { it in ids },
                linePeriods = linePeriods.filterKeys { it in ids },
            ),
            actions = CategorySheetActions(
                onTyped = { text -> typed = if (text == null) typed - c else typed + (c to text) },
                onPeriod = { p -> periods = if (p == null) periods - c else periods + (c to p) },
                onLineTyped = { id, text -> lineTyped = if (text == null) lineTyped - id else lineTyped + (id to text) },
                onLinePeriod = { id, p -> linePeriods = if (p == null) linePeriods - id else linePeriods + (id to p) },
                onSave = {
                    actions.onSaveBudgets(
                        changedTyped.filterKeys { it == c },
                        changedPeriods.filterKeys { it == c },
                        changedLineTyped.filterKeys { it in ids },
                        changedLinePeriods.filterKeys { it in ids },
                    )
                },
                onMoveToGroup = { g -> actions.onMoveCategory(c, g) },
                onBreakDown = { actions.onLineEdit(LineEdit.Split(c, List(5) { UUID.randomUUID().toString() })) },
                onAddItem = { addLineCategory = c },
                onBackToOneAmount = { unsplitCategory = c },
                onRenameItem = { line -> renameLineInput = line.name; renameLineProblemText = null; renameLine = line },
                onMoveItem = { line -> moveTarget = LineMoveTarget.Single(line) },
                onReorderItem = { id, by -> actions.onLineEdit(LineEdit.Reorder(id, by)) },
                onRemoveItem = { id -> actions.onLineEdit(LineEdit.Remove(id)) },
                onRemoveAdjustment = { actions.onLineEdit(LineEdit.RemoveAdjustment(c)) },
            ),
            onClose = closeSheet,
        )
    }

    if (incomeOpen) {
        IncomeDialog(
            text = incomeText,
            currency = state.currency,
            busy = state.busy,
            onText = { incomeText = it },
            onSave = actions.onSaveIncome,
            onDismiss = { incomeOpen = false },
        )
    }

    // Dialogs are composed after the sheet so they draw above it.
    renameTarget?.let { from ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename group") },
            text = {
                OutlinedTextField(renameInput, { renameInput = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = {
                    actions.onGroupEdit(GroupEdit.Rename(from, renameInput))
                    renameTarget = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } },
        )
    }

    removeTarget?.let { name ->
        val others = state.groups.filterNot { it == name }
        val n = state.categories.count { state.categoryGroups[it] == name }
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("Remove $name?") },
            text = {
                Column {
                    Text(if (n > 0) "Its $n categories move to:" else "It has no categories.")
                    if (n > 0) {
                        others.forEach { g ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { removeMoveTo = g },
                            ) {
                                RadioButton(selected = removeMoveTo == g, onClick = { removeMoveTo = g })
                                Text(g)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = others.isNotEmpty(),
                    onClick = {
                        val target = others.firstOrNull { it == removeMoveTo } ?: others.first()
                        actions.onGroupEdit(GroupEdit.Remove(name, target))
                        removeTarget = null
                    },
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removeTarget = null }) { Text("Cancel") } },
        )
    }

    addLineCategory?.let { cat ->
        AddLineDialog(
            category = cat,
            busy = state.busy,
            check = { n, a -> addLineProblem(state.categories, state.lines, cat, n, a, state.currency) },
            onAdd = { name, amount, period ->
                actions.onLineEdit(LineEdit.Add(cat, UUID.randomUUID().toString(), name, amount, period))
            },
            onDismiss = { addLineCategory = null },
        )
    }

    renameLine?.let { line ->
        AlertDialog(
            onDismissRequest = { renameLine = null },
            title = { Text("Rename item") },
            text = {
                Column {
                    OutlinedTextField(
                        renameLineInput,
                        { renameLineInput = it; renameLineProblemText = null },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("rename-line-input"),
                    )
                    renameLineProblemText?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.testTag("rename-line-problem"))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !state.busy,
                    onClick = {
                        val problem = renameLineProblem(state.categories, state.lines, line.id, renameLineInput)
                        if (problem != null) {
                            renameLineProblemText = problem
                        } else {
                            actions.onLineEdit(LineEdit.Rename(line.id, renameLineInput))
                            renameLine = null
                        }
                    },
                ) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameLine = null }) { Text("Cancel") } },
        )
    }

    moveTarget?.let { target ->
        val options = target.options(state.categories)
        MoveToDialog(
            title = target.title,
            options = options,
            onMove = { chosen ->
                actions.onLineEdit(target.edit(chosen, UUID.randomUUID().toString()))
                moveTarget = null
            },
            onDismiss = { moveTarget = null },
        )
    }

    unsplitCategory?.let { name ->
        val catLines = linesOf(name, state.lines)
        val derived = derivedPlan(catLines)
        val totalText = derived?.let { "${it.amount.money()} ${if (it.period == BudgetPeriod.YEARLY) "a year" else "a month"}" }
            ?: "$0.00 a month"
        AlertDialog(
            onDismissRequest = { unsplitCategory = null },
            title = { Text("Back to one amount for $name?") },
            text = { Text("Its ${catLines.size} items are deleted. The budget stays $totalText.") },
            confirmButton = {
                TextButton(onClick = {
                    actions.onLineEdit(LineEdit.UseOneAmount(name))
                    unsplitCategory = null
                }) { Text("Back to one amount") }
            },
            dismissButton = { TextButton(onClick = { unsplitCategory = null }) { Text("Cancel") } },
        )
    }
}

/** The short label for a window of [months] ("Dec" or "Jan–Dec"), using the Planner's month format. */
internal fun monthSpan(months: List<YearMonth>): String {
    val format = DateTimeFormatter.ofPattern("MMM", Locale.CANADA)
    val first = months.firstOrNull()?.format(format).orEmpty()
    return if (months.size <= 1) first else "$first–${months.last().format(format)}"
}

/** A plan's amount with its period, such as "$650.00 a month" or "$2,400.00 a year". */
internal fun amountText(p: BudgetPlan): String =
    "${p.amount.money()} ${if (p.period == BudgetPeriod.YEARLY) "a year" else "a month"}"

/** The one-line spending summary for a category, or null when there is nothing to show. */
internal fun progressLine(p: PlanProgress?, lastMonth: Double?, label: String): String? {
    if (p != null) {
        val span = monthSpan(p.months)
        if (p.full) {
            val diff = if (p.isOver) "${p.over.money()} over" else "${p.left.money()} left"
            return if (p.months.size == 1) "Spent ${p.spent.money()} in $span · $diff" else "$span ${p.spent.money()} · $diff"
        }
        return "$span ${p.spent.money()} · ${p.months.size} of $YEARLY_REVIEW_MONTHS months"
    }
    return lastMonth?.let { "Spent ${it.money()} in $label" }
}

/** One read-only Planner row: category name, budget amount, progress and items; tapping opens its sheet. */
@Composable
internal fun PlanCategoryRow(
    category: String,
    plan: BudgetPlan?,
    lines: List<BudgetLine>,
    progress: PlanProgress?,
    lastMonth: Double?,
    lastMonthLabel: String,
    onOpen: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Edit $category", onClick = onOpen)
            .testTag("plan-row-$category").padding(vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${categoryEmoji(category)}  $category", fontSize = 15.sp, modifier = Modifier.weight(1f))
            if (plan == null || plan.amount <= 0) {
                Text("Set a budget", fontSize = 14.sp, color = Indigo)
            } else {
                Column(horizontalAlignment = Alignment.End) {
                    Text(amountText(plan), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    if (plan.period == BudgetPeriod.YEARLY) {
                        Text("≈ ${(plan.amount / 12).money()} a month", fontSize = 12.sp, color = Muted)
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            Text("›", fontSize = 18.sp, color = Muted, modifier = Modifier.clearAndSetSemantics {})
        }
        if (progress != null && progress.full) {
            Box(
                Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .testTag("bar-$category"),
            ) {
                Box(
                    Modifier.fillMaxWidth(progress.fraction).fillMaxHeight()
                        .background(if (progress.isOver) Red else Green),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text("${monthSpan(progress.months)} ${progress.spent.money()}", fontSize = 12.sp, color = Muted, modifier = Modifier.weight(1f))
                if (progress.isOver) {
                    Text("${progress.over.money()} over", fontSize = 12.sp, color = Red)
                } else {
                    Text("${progress.left.money()} left", fontSize = 12.sp, color = Muted)
                }
            }
        } else {
            progressLine(progress, lastMonth, lastMonthLabel)?.let {
                Text(it, fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
            }
        }
        if (lines.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 6.dp).height(IntrinsicSize.Min)) {
                Box(Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primaryContainer))
                Column(Modifier.weight(1f).padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    lines.forEach { line ->
                        val adjustment = line.kind == LineKind.ADJUSTMENT
                        val suffix = if (line.period == BudgetPeriod.YEARLY) " a year" else ""
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (adjustment) "Adjustment" else line.name,
                                fontSize = 12.sp,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (adjustment) line.amount.money().replace("-", "−") + suffix else line.amount.money() + suffix,
                                fontSize = 12.sp,
                                color = if (adjustment) Amber else Muted,
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed interface LineMoveTarget {
    val title: String
    fun options(categories: List<String>): List<String>
    fun edit(target: String, splitId: String): LineEdit

    data class Single(val line: BudgetLine) : LineMoveTarget {
        override val title: String get() = "Move ${line.name} to"
        override fun options(categories: List<String>) = categories.filterNot { it.equals(line.category, ignoreCase = true) }
        override fun edit(target: String, splitId: String) = LineEdit.MoveTo(line.id, target, splitId)
    }

    data class Removed(val removedFrom: String) : LineMoveTarget {
        override val title: String get() = "Move $removedFrom's items to"
        override fun options(categories: List<String>) = categories
        override fun edit(target: String, splitId: String) = LineEdit.AssignRemoved(removedFrom, target, splitId)
    }
}

@Composable
private fun MoveToDialog(
    title: String,
    options: List<String>,
    onMove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember(options) { mutableStateOf(options.firstOrNull().orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { c ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { selected = c },
                    ) {
                        RadioButton(selected = selected == c, onClick = { selected = c })
                        Text(c)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = options.isNotEmpty(),
                onClick = { onMove(selected) },
            ) { Text("Move") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddLineDialog(
    category: String,
    busy: Boolean,
    check: (name: String, amount: String) -> String?,
    onAdd: (String, String, BudgetPeriod) -> Unit,
    onDismiss: () -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onDismiss) {
        AddLineForm(category, busy, check, onAdd, onDismiss)
    }
}

/** The Add-a-line card, drawn inside [AddLineDialog] or alone in previews and screenshot tests. */
@Composable
internal fun AddLineForm(
    category: String,
    busy: Boolean,
    check: (name: String, amount: String) -> String?,
    onAdd: (String, String, BudgetPeriod) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(category) { mutableStateOf("") }
    var amount by remember(category) { mutableStateOf("") }
    var period by remember(category) { mutableStateOf(BudgetPeriod.MONTHLY) }
    var problem by remember(category) { mutableStateOf<String?>(null) }
    Surface(
        shape = AlertDialogDefaults.shape,
        color = AlertDialogDefaults.containerColor,
        tonalElevation = AlertDialogDefaults.TonalElevation,
    ) {
        Column(Modifier.padding(24.dp)) {
            Text(
                "Add an item to $category",
                style = MaterialTheme.typography.titleLarge,
                color = AlertDialogDefaults.titleContentColor,
            )
            Spacer(Modifier.height(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name,
                    { name = it; problem = null },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new-line-name"),
                )
                OutlinedTextField(
                    amount,
                    { amount = it; problem = null },
                    label = { Text("Amount (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("new-line-amount"),
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = period == BudgetPeriod.MONTHLY,
                        onClick = { period = BudgetPeriod.MONTHLY },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        icon = {}, // no ✓: it leaves too little room for "Monthly"
                        modifier = Modifier.testTag("new-line-period-monthly"),
                    ) { Text("Monthly", fontSize = 12.sp) }
                    SegmentedButton(
                        selected = period == BudgetPeriod.YEARLY,
                        onClick = { period = BudgetPeriod.YEARLY },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        icon = {}, // no ✓: it leaves too little room for "Monthly"
                        modifier = Modifier.testTag("new-line-period-yearly"),
                    ) { Text("Yearly", fontSize = 12.sp) }
                }
                problem?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.testTag("new-line-problem"))
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(
                    enabled = name.isNotBlank() && !busy,
                    onClick = {
                        val err = check(name, amount)
                        if (err != null) {
                            problem = err
                        } else {
                            onAdd(name, amount, period)
                            onDismiss()
                        }
                    },
                ) { Text("Add") }
            }
        }
    }
}

/** The monthly income dialog drawn inside a [BasicAlertDialog]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IncomeDialog(
    text: String,
    currency: String,
    busy: Boolean,
    onText: (String) -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onDismiss) {
        // The dialog is its own window, so its tags need their own testTagsAsResourceId for Maestro.
        Box(Modifier.semantics { testTagsAsResourceId = true }) {
            IncomeForm(text, currency, busy, onText, onSave, onDismiss)
        }
    }
}

/** The monthly income form, drawn inside [IncomeDialog] or alone in previews and screenshot tests. */
@Composable
internal fun IncomeForm(
    text: String,
    currency: String,
    busy: Boolean,
    onText: (String) -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var problem by remember { mutableStateOf<String?>(null) }
    Surface(
        shape = AlertDialogDefaults.shape,
        color = AlertDialogDefaults.containerColor,
        tonalElevation = AlertDialogDefaults.TonalElevation,
    ) {
        Column(Modifier.padding(24.dp)) {
            Text(
                "Monthly income",
                style = MaterialTheme.typography.titleLarge,
                color = AlertDialogDefaults.titleContentColor,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                text,
                { onText(it); problem = null },
                label = { Text("Monthly take-home income") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().testTag("income"),
            )
            Spacer(Modifier.height(6.dp))
            Text("After tax, in $currency. Used to show what's left to save.", fontSize = 12.sp, color = Muted)
            problem?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.testTag("income-problem"))
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(
                    enabled = !busy,
                    onClick = {
                        parseIncome(text, currency).fold(
                            onSuccess = { onSave(text); onDismiss() },
                            onFailure = { problem = it.message },
                        )
                    },
                ) { Text("Save income") }
            }
        }
    }
}

/** The Budget plan page backed by the app; the rules and writes live in :core and [ExpenseRepo]. */
@Composable
fun BudgetPlanScreen(app: ExpenseApp) {
    val scope = rememberCoroutineScope()
    val data by app.data.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val phone by app.reviewPhone.collectAsStateWithLifecycle()
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var saves by rememberSaveable { mutableStateOf(0) }

    val today = LocalDate.now()
    val core = remember(data) { data.expenses.map { it.toCore() } }
    val review = remember(data, phone, settings.currency) {
        budgetReview(
            data.categories, data.budgetPlans, data.categoryGroups, core, settings.currency, today,
            data.reviewThreshold, hiddenCategories(phone.hidden, today),
        )
    }
    val lastMonth = remember(data, settings.currency) { lastMonthSpend(core, data.categories, settings.currency, today) }
    val progress = remember(data, settings.currency) {
        planProgress(data.categories, data.budgetPlans, core, settings.currency, today)
    }
    val itemExamples = remember(data.categories, settings.region) {
        data.categories.associateWith { c -> starterLines(c, settings.region).map { it.first }.take(2) }
    }
    val pace = remember(data, settings.currency) {
        if (data.reviewThreshold == null) 0.0
        else paceOverrun(data.categories, data.budgetPlans, core, settings.currency, today)
    }
    val monthFormat = DateTimeFormatter.ofPattern("MMM", Locale.CANADA)
    val reviewMonthLabels = fullMonthsBefore(today, REVIEW_MONTHS).map { it.format(monthFormat) }
    val lastMonthLabel = fullMonthsBefore(today, 1).single().format(monthFormat)
    val paceMonths = fullMonthsBefore(today, REVIEW_MONTHS)
    val paceLabel = "${paceMonths.first().format(monthFormat)}–${paceMonths.last().format(monthFormat)}"

    fun run(then: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            val result = runCatching { then() }
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            status = result.fold({ it }, { "⚠ ${it.message}" })
            busy = false
        }
    }

    BudgetPlanContent(
        BudgetPlanState(
            categories = data.categories,
            groups = data.groups,
            categoryGroups = data.categoryGroups,
            plans = data.budgetPlans,
            income = data.income,
            currency = settings.currency,
            starters = missingStarters(data.categories),
            status = status,
            busy = busy,
            saves = saves,
            review = review,
            reviewMonthLabels = reviewMonthLabels,
            lastMonth = lastMonth,
            lastMonthLabel = lastMonthLabel,
            paceOverrun = pace,
            paceLabel = paceLabel,
            lines = data.budgetLines,
            reviewThreshold = data.reviewThreshold,
            progress = progress,
            itemExamples = itemExamples,
        ),
        BudgetPlanActions(
            onClearStatus = { status = null },
            onPickThreshold = { t -> run { app.saveReviewThreshold(t); "✓ Saved" } },
            onSaveIncome = { text -> run { app.saveIncome(text); "✓ Saved" } },
            onSaveBudgets = { typed, periods, lineTyped, linePeriods ->
                if (!busy) {
                    busy = true
                    scope.launch {
                        val result = runCatching { app.saveBudgetPlans(typed, periods, lineTyped, linePeriods) }
                        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                        status = result.fold({ saves++; "✓ Saved" }, { "⚠ ${it.message}" })
                        busy = false
                    }
                }
            },
            onLineEdit = { edit ->
                val before = data.budgetLines
                run {
                    val result = app.editLines(edit)
                    when (edit) {
                        is LineEdit.Split -> "✓ Broke ${edit.category} down into items"
                        is LineEdit.UseOneAmount -> "✓ ${edit.category} uses one amount"
                        is LineEdit.Add -> "✓ Added ${edit.name}"
                        is LineEdit.Rename -> "✓ Renamed"
                        is LineEdit.Remove -> {
                            val name = before.firstOrNull { it.id == edit.id }?.name.orEmpty()
                            "✓ Removed $name"
                        }
                        is LineEdit.MoveTo -> {
                            val line = before.firstOrNull { it.id == edit.id }
                            val target = result.plans.keys.firstOrNull { it.equals(edit.category, ignoreCase = true) } ?: edit.category
                            val source = line?.category.orEmpty()
                            val noBudget = source.isNotEmpty() &&
                                result.plans.keys.none { it.equals(source, ignoreCase = true) }
                            "✓ Moved ${line?.name.orEmpty()} to $target" +
                                if (noBudget) "; $source has no budget now" else ""
                        }
                        is LineEdit.Reorder -> "✓ Moved"
                        is LineEdit.AssignRemoved -> "✓ Moved ${edit.removedFrom}'s items to ${edit.category}"
                        is LineEdit.DeleteRemoved -> "✓ Deleted ${edit.removedFrom}'s items"
                        is LineEdit.RemoveAdjustment -> "✓ Adjustment removed"
                    }
                }
            },
            onReviewSet = { item, changes ->
                if (!busy) {
                    busy = true
                    scope.launch {
                        val result = runCatching { app.applyBudgetChanges(changes) }
                        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                        val yearSuffix = if (item.over.plan.period == BudgetPeriod.YEARLY) " a year" else ""
                        status = result.fold(
                            { saves++; "✓ ${item.over.category} set to ${item.over.suggested.money()}$yearSuffix" },
                            { "⚠ ${it.message}" },
                        )
                        busy = false
                    }
                }
            },
            onReviewKeep = { c ->
                app.keepBudget(c)
                status = "✓ $c hidden from the review until ${keepUntil(today).format(DateTimeFormatter.ofPattern("MMM d", Locale.CANADA))}"
            },
            onMoveCategory = { category, group -> run { app.setCategoryGroup(category, group); "✓ Saved" } },
            onGroupEdit = { edit ->
                run {
                    val groups = app.editGroups(edit)
                    when (edit) {
                        is GroupEdit.Add -> "✓ Group added"
                        is GroupEdit.Rename -> "✓ Renamed"
                        is GroupEdit.Remove -> {
                            val target = groups.firstOrNull { it.equals(edit.moveTo, ignoreCase = true) } ?: edit.moveTo
                            "✓ Removed: its categories moved to $target"
                        }
                        is GroupEdit.Move -> "✓ Saved"
                    }
                }
            },
            onAddStarters = { picked ->
                run {
                    val added = app.addHouseholdCategories(picked)
                    "✓ Added ${added.joinToString(", ")}"
                }
            },
        ),
    )
}
