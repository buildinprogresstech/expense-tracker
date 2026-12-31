package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.KEEP_MONTHS
import io.github.buildinprogresstech.expenses.core.REVIEW_MONTHS
import io.github.buildinprogresstech.expenses.core.REVIEW_THRESHOLDS
import io.github.buildinprogresstech.expenses.core.YEARLY_REVIEW_MONTHS
import io.github.buildinprogresstech.expenses.core.ReviewChoice
import io.github.buildinprogresstech.expenses.core.ReviewItem
import io.github.buildinprogresstech.expenses.core.money
import io.github.buildinprogresstech.expenses.core.planRaise
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
private fun NudgeCard(title: String, body: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Text(body, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                content()
            }
        }
    }
}

/** Dashboard card suggesting the budget planner after a month of tracking without budgets. */
@Composable
fun PlanNudgeCard(onOpen: () -> Unit, onNotNow: () -> Unit) {
    NudgeCard(
        title = "🧮 Not sure what to budget?",
        body = "You've tracked a month. The budget plan can help you set budgets from your income, bills and spending.",
    ) {
        Button(
            onClick = onOpen,
            colors = ButtonDefaults.buttonColors(containerColor = Indigo),
            modifier = Modifier.testTag("plan-nudge-open"),
        ) { Text("Open budget plan") }
        TextButton(onClick = onNotNow, modifier = Modifier.testTag("plan-nudge-later")) { Text("Not now") }
    }
}

/** Dashboard card flagging categories that have gone over budget, opening the review on the Budget plan page. */
@Composable
fun ReviewNudgeCard(categories: List<String>, yearlyOnly: Boolean, onReview: () -> Unit, onLater: () -> Unit) {
    val title = if (categories.size == 1) "📊 1 budget looks off" else "📊 ${categories.size} budgets look off"
    val body = when {
        categories.size == 1 && yearlyOnly -> "${categories.first()} is over its yearly budget."
        categories.size == 1 -> "${categories.first()} has been over budget for $REVIEW_MONTHS months."
        else -> {
            val names = when (categories.size) {
                0 -> ""
                2 -> categories.joinToString(" and ")
                else -> categories.dropLast(1).joinToString(", ") + " and " + categories.last()
            }
            "$names are over budget."
        }
    }
    NudgeCard(title = title, body = body) {
        Button(
            onClick = onReview,
            colors = ButtonDefaults.buttonColors(containerColor = Indigo),
            modifier = Modifier.testTag("review-open"),
        ) { Text("Review") }
        TextButton(onClick = onLater, modifier = Modifier.testTag("review-later")) { Text("Later") }
    }
}

/** One flagged category's review card: recent bars, raise options with their funding source, and Set/Keep buttons. */
@Composable
fun BudgetReviewCard(
    item: ReviewItem,
    left: Double?,
    totalPlanned: Double,
    monthLabels: List<String>,
    onSet: (Map<String, Double>) -> Unit,
    onKeep: (String) -> Unit,
    initialChoice: ReviewChoice = item.preselected,
) {
    var choice by remember(item) { mutableStateOf(initialChoice) }
    val over = item.over
    val plan = planRaise(over, choice, left, totalPlanned)
    val c = over.category
    val yearly = over.plan.period == BudgetPeriod.YEARLY
    val yearSuffix = if (yearly) " a year" else ""

    SectionCard(
        title = "${categoryEmoji(c)} $c",
        action = { Text("budget ${over.plan.amount.money()}$yearSuffix", fontSize = 13.sp, color = Muted) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!yearly) {
                val shown = over.spent.take(3)
                val scale = maxOf(over.plan.amount, shown.maxOrNull() ?: 0.0)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    shown.forEachIndexed { i, spent ->
                        val fraction = if (scale > 0.0) (spent / scale).toFloat().coerceIn(0.05f, 1f) else 0f
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.height(40.dp), contentAlignment = Alignment.BottomCenter) {
                                Box(
                                    Modifier.width(28.dp).height((40f * fraction).dp)
                                        .background(Amber, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)),
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(monthLabels.getOrElse(i) { "" }, fontSize = 11.sp, color = Muted)
                        }
                    }
                }
            }

            Text(
                if (yearly) "Last 12 months: ${over.typical.money()} · budget ${over.plan.amount.money()} a year"
                else "Over every month · typical ${over.typical.money()}",
                fontSize = 13.sp,
                color = Amber,
            )
            Text(
                "Raising it to ${over.suggested.money()}$yearSuffix needs ${over.raiseMonthly.money()} a month.",
                fontSize = 14.sp,
            )

            item.slacks.forEach { s ->
                val option: ReviewChoice = ReviewChoice.FromCategory(s)
                val newAmount = planRaise(over, option, left, totalPlanned).changes[s.category] ?: s.budget
                ReviewOptionRow(
                    selected = choice == option,
                    onSelect = { choice = option },
                    tag = "review-source-${s.category}",
                    label = "Take from ${categoryEmoji(s.category)} ${s.category}: ${s.budget.money()} → ${newAmount.money()} (spends about ${s.typical.money()})",
                )
            }
            item.savings.forEach { sv ->
                val option: ReviewChoice = sv
                val newAmount = planRaise(over, option, left, totalPlanned).changes[sv.category] ?: sv.plan.amount
                val svSuffix = if (sv.plan.period == BudgetPeriod.YEARLY) " a year" else ""
                ReviewOptionRow(
                    selected = choice == option,
                    onSelect = { choice = option },
                    tag = "review-source-${sv.category}",
                    label = "Take from ${categoryEmoji(sv.category)} ${sv.category}: ${sv.plan.amount.money()}$svSuffix → ${newAmount.money()}$svSuffix",
                )
            }
            ReviewOptionRow(
                selected = choice == ReviewChoice.OnlyRaise,
                onSelect = { choice = ReviewChoice.OnlyRaise },
                tag = "review-only-$c",
                label = "Only raise $c",
            )

            val leftBefore = plan.leftBefore
            val leftAfter = plan.leftAfter
            if (leftBefore != null && leftAfter != null) {
                if (leftAfter >= 0) {
                    Text("Left to save ${leftBefore.money()} → ${leftAfter.money()} a month", fontSize = 13.sp)
                } else {
                    Text("Short ${(-leftAfter).money()} a month", fontSize = 13.sp, color = Red)
                }
            } else {
                Text("Total budget ${plan.totalBefore.money()} → ${plan.totalAfter.money()} a month", fontSize = 13.sp)
                Text("Add your income below to see what's left to save.", fontSize = 12.sp, color = Muted)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { onSet(plan.changes) },
                    colors = ButtonDefaults.buttonColors(containerColor = Indigo),
                    modifier = Modifier.testTag("review-set-$c"),
                ) { Text("Set ${over.suggested.money()}$yearSuffix") }
                OutlinedButton(
                    onClick = { onKeep(c) },
                    modifier = Modifier.testTag("review-keep-$c"),
                ) { Text("Keep ${over.plan.amount.money()}$yearSuffix") }
            }
            Text("Keep hides $c here for $KEEP_MONTHS months.", fontSize = 12.sp, color = Muted)
        }
    }
}

@Composable
private fun ReviewOptionRow(selected: Boolean, onSelect: () -> Unit, tag: String, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().testTag(tag).clickable(onClick = onSelect),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, fontSize = 14.sp)
    }
}

/** The review threshold picker row and hint; null threshold means Off. */
@Composable
fun ReviewThresholdContent(threshold: Int?, onPick: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Suggest a review when over by", fontSize = 14.sp, modifier = Modifier.weight(1f))
            Box {
                TextButton(onClick = { open = true }, modifier = Modifier.testTag("review-threshold")) {
                    Text(if (threshold == null) "Off ▾" else "$threshold% ▾", fontSize = 14.sp)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    REVIEW_THRESHOLDS.forEach { t ->
                        DropdownMenuItem(
                            text = { Text("$t%") },
                            onClick = { open = false; onPick(t) },
                            modifier = Modifier.testTag("review-threshold-$t"),
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Off") },
                        onClick = { open = false; onPick(null) },
                        modifier = Modifier.testTag("review-threshold-off"),
                    )
                }
            }
        }
        Text(
            "Checks the last $REVIEW_MONTHS full months ($YEARLY_REVIEW_MONTHS for yearly budgets).",
            fontSize = 12.sp,
            color = Muted,
        )
    }
}

/** Review threshold picker backed by the app; saves to meta and reports failures in a Status line. */
@Composable
fun ReviewThresholdEditor(app: ExpenseApp) {
    val data by app.data.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }

    Column {
        ReviewThresholdContent(data.reviewThreshold) { t ->
            scope.launch {
                val result = runCatching { app.saveReviewThreshold(t) }
                result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                status = result.fold({ null }, { "⚠ ${it.message}" })
            }
        }
        Status(status)
    }
}
