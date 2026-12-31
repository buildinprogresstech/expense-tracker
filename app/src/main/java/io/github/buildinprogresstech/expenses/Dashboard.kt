package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import io.github.buildinprogresstech.expenses.core.BudgetPeriod
import io.github.buildinprogresstech.expenses.core.FX_MANUAL
import io.github.buildinprogresstech.expenses.core.budgetReview
import io.github.buildinprogresstech.expenses.core.hiddenCategories
import io.github.buildinprogresstech.expenses.core.showPlanNudge
import io.github.buildinprogresstech.expenses.core.showReviewCard
import io.github.buildinprogresstech.expenses.core.spendTotal
import io.github.buildinprogresstech.expenses.core.groupTotals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val MonthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.CANADA)
private val ShortDate = DateTimeFormatter.ofPattern("MMM d", Locale.CANADA)

fun friendlyDate(d: LocalDate): String = when (val days = ChronoUnit.DAYS.between(d, LocalDate.now())) {
    0L -> "today"
    1L -> "yesterday"
    in 2..6 -> "$days days ago"
    else -> d.format(ShortDate)
}

fun ago(ms: Long): String = when {
    ms == Long.MAX_VALUE -> "never"
    ms < 60_000 -> "just now"
    ms < 3_600_000 -> "${ms / 60_000} min ago"
    ms < 86_400_000 -> "${ms / 3_600_000} h ago"
    else -> "${ms / 86_400_000} d ago"
}

@Composable
fun SectionCard(title: String, action: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                action?.invoke()
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    app: ExpenseApp,
    onScan: () -> Unit,
    onAdd: () -> Unit,
    onOpenList: (YearMonth?, String?) -> Unit,
    onOpenExpense: (Expense) -> Unit,
    onSettings: () -> Unit,
    onReceipts: () -> Unit,
    onBudgetPlan: () -> Unit = {},
) {
    val data by app.data.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val queue by app.queueState.collectAsStateWithLifecycle()
    val phone by app.reviewPhone.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        app.refreshQueueState()
        onPauseOrDispose { }
    }
    var month by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val ym = YearMonth.parse(month)
    var pie by rememberSaveable { mutableStateOf(false) }

    val home = settings.currency
    val today = LocalDate.now()
    val review = remember(data, phone, home) {
        budgetReview(
            data.categories, data.budgetPlans, data.categoryGroups, data.expenses.map { it.toCore() }, home, today,
            data.reviewThreshold, hiddenCategories(phone.hidden, today),
        )
    }
    val spend = remember(data, ym, home) { monthSpend(data, ym, home) }
    val total = spend.sumOf { it.spent }
    val budget = data.budgets.values.sum()
    val prevTotal = remember(data, ym, home) { spendTotal(data.expenses.filter { it.month == ym.minusMonths(1) }.map { it.toCore() }, home) }
    val waiting = remember(data, home) { data.expenses.count { it.waiting(home) } }
    val monthExpenses = remember(data, ym) { data.expenses.filter { it.month == ym }.sortedByDescending { it.date } }
    // Up to 12 months, starting at the first month with data (at least 6 bars so they don't get too wide).
    val months = remember(data) {
        val now = YearMonth.now()
        val first = data.expenses.minOfOrNull { it.month } ?: now
        val n = (java.time.temporal.ChronoUnit.MONTHS.between(first, now) + 1).coerceIn(6, 12)
        ((n - 1) downTo 0).map { now.minusMonths(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Expenses", fontWeight = FontWeight.Bold)
                        Text(
                            "${data.expenses.size} expenses",
                            fontSize = 12.sp, color = Muted,
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { onOpenList(null, null) }) { Text("🔍", fontSize = 18.sp) }
                    TextButton(onClick = onReceipts) { Text("🧾", fontSize = 18.sp) }
                    IconButton(onClick = onSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
            )
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ExtendedFloatingActionButton(onClick = onAdd, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.primary) {
                    Text("＋  Add without receipt", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                ExtendedFloatingActionButton(onClick = onScan, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                    Text("📷  Scan receipt", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 170.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (queue.pending > 0 || queue.failed > 0 || queue.lastError != null) {
                item { StatusPill(queue, onRetry = { ReadWorker.enqueue(app) }) }
            }
            item { RecentScans(app, max = 4, onOpen = { s -> data.expenses.firstOrNull { it.fileId == s.fileId }?.let(onOpenExpense) }) }

            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { month = ym.minusMonths(1).toString() }) { Text("‹", fontSize = 24.sp) }
                    Text(ym.format(MonthTitle), fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    TextButton(onClick = { month = ym.plusMonths(1).toString() }, enabled = ym < YearMonth.now()) { Text("›", fontSize = 24.sp) }
                }
            }

            if (showPlanNudge(data.expenses.minOfOrNull { it.date }, today, data.budgets.isNotEmpty(), data.income != null, phone.nudgeDismissed)) {
                item { PlanNudgeCard(onOpen = onBudgetPlan, onNotNow = { app.dismissPlanNudge() }) }
            } else if (showReviewCard(review, phone.laterMonth, today)) {
                item {
                    ReviewNudgeCard(
                        review.map { it.over.category },
                        review.size == 1 && review[0].over.plan.period == BudgetPeriod.YEARLY,
                        onReview = onBudgetPlan,
                        onLater = { app.reviewLater() },
                    )
                }
            }

            item { SummaryCard(ym, total, budget, prevTotal, monthExpenses.size, income = data.income) }

            if (waiting > 0) item { WaitingNote(waiting, onSettings) }

            item {
                val budgetGroups = remember(data, spend) {
                    groupTotals(data.groups, data.categoryGroups, spend.associate { it.category to it.spent }, data.budgets)
                }
                SectionCard("By category", action = {
                    SingleChoiceSegmentedButtonRow {
                        SegmentedButton(selected = !pie, onClick = { pie = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Budget", fontSize = 12.sp) }
                        SegmentedButton(selected = pie, onClick = { pie = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Pie", fontSize = 12.sp) }
                    }
                }) {
                    if (pie) CategoryPie(spend) { onOpenList(ym, it) } else {
                        GroupedBudgetBars(budgetGroups, spend) { onOpenList(ym, it) }
                        TextButton(onClick = onBudgetPlan) {
                            Text(if (data.budgets.isEmpty() && data.income == null) "Set up budget plan" else "Edit budget plan", fontSize = 13.sp)
                        }
                    }
                }
            }

            item {
                SectionCard("By month") {
                    TrendChart(data, months, ym, home) { month = it.toString() }
                    if (budget > 0) Text("Dashed line: total monthly budget ${budget.money()}", fontSize = 11.sp, color = Muted)
                }
            }

            item {
                SectionCard("Expenses in ${ym.format(DateTimeFormatter.ofPattern("MMMM", Locale.CANADA))}", action = {
                    TextButton(onClick = { onOpenList(ym, null) }) { Text("See all ›") }
                }) {
                    if (monthExpenses.isEmpty()) Text("Nothing logged this month.", color = Muted)
                    monthExpenses.take(6).forEachIndexed { i, e ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                        ExpenseRow(e, settings.currency) { onOpenExpense(e) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SummaryCard(ym: YearMonth, total: Double, budget: Double, prevTotal: Double, count: Int, income: Double? = null) {
    val isNow = ym == YearMonth.now()
    val on = MaterialTheme.colorScheme.onPrimary
    val dark = LocalExpenseDark.current
    Card(colors = CardDefaults.cardColors(containerColor = Indigo), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Text(if (isNow) "Spent this month" else "Spent", color = on.copy(alpha = 0.8f), fontSize = 13.sp)
            Text(total.money(), color = on, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            val delta = total - prevTotal
            if (prevTotal != 0.0) {
                Text(
                    (if (delta >= 0) "▲ " else "▼ ") + kotlin.math.abs(delta).money() + " vs last month (" + prevTotal.moneyShort() + ")",
                    color = on.copy(alpha = 0.85f), fontSize = 12.sp,
                )
            }
            if (budget > 0) {
                Spacer(Modifier.height(12.dp))
                val pct = total / budget
                Box(Modifier.fillMaxWidth().height(10.dp).background(on.copy(alpha = 0.25f), RoundedCornerShape(5.dp))) {
                    Box(Modifier.fillMaxWidth(pct.coerceIn(0.0, 1.0).toFloat()).height(10.dp)
                        .background(
                            if (dark) { if (pct >= 1) Color(0xFFC62828) else if (pct >= 0.75) Color(0xFFEF6C00) else Color(0xFF2E7D32) }
                            else if (pct >= 1) Color(0xFFFF8A80) else if (pct >= 0.75) Color(0xFFFFCC80) else Color(0xFFB9F6CA),
                            RoundedCornerShape(5.dp)))
                }
                Spacer(Modifier.height(6.dp))
                val left = budget - total
                val daysLeft = if (isNow) ym.lengthOfMonth() - LocalDate.now().dayOfMonth else 0
                Text(
                    "${(pct * 100).toInt()}% of ${budget.money()} budget · " +
                        (if (left >= 0) "${left.money()} left" else "${(-left).money()} over") +
                        (if (isNow) " · $daysLeft day" + (if (daysLeft == 1) "" else "s") + " to go" else ""),
                    color = on, fontSize = 13.sp,
                )
            }
            if (income != null && income > 0) {
                val left = income - total
                Text(
                    if (left >= 0) "Income ${income.money()} · ${left.money()} left (${kotlin.math.round(left / income * 100).toInt()}%)"
                    else "Income ${income.money()} · ${(-left).money()} over income",
                    color = on, fontSize = 13.sp,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text("$count expense" + (if (count == 1) "" else "s"), color = on.copy(alpha = 0.7f), fontSize = 12.sp)
        }
    }
}

/** Foreign expenses that aren't in the totals yet because no exchange rate is known. */
@Composable
fun WaitingNote(count: Int, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onSettings).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            (if (count == 1) "1 expense is" else "$count expenses are") + " waiting for a rate, not counted yet.",
            fontSize = 12.sp, color = Amber, modifier = Modifier.weight(1f),
        )
        Text("Set rates ›", fontSize = 12.sp, color = Indigo, fontWeight = FontWeight.Bold)
    }
}

/** An expense in a list: its own amount, and for another currency what it counts as at home (or that it waits for a rate). */
@Composable
fun ExpenseRow(e: Expense, homeCurrency: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).background(categoryColor(e.category).copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
            Text(categoryEmoji(e.category), fontSize = 18.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(e.merchant.ifBlank { "Unknown" }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(e.category, friendlyDate(e.date), if (e.hasReceipt) "🧾" else "").filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 12.sp, color = Muted, maxLines = 1,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(e.amountText(homeCurrency), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (e.amount < 0) Green else MaterialTheme.colorScheme.onSurface)
            if (!e.currency.equals(homeCurrency, ignoreCase = true)) {
                val home = e.spend(homeCurrency)
                if (home == null) Text("rate pending", fontSize = 11.sp, color = Amber)
                else Text((if (e.fxSource == FX_MANUAL) "" else "≈ ") + home.money(), fontSize = 11.sp, color = Muted)
            }
        }
    }
}

/** Every expense, newest first, with search and category / month filters. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseListScreen(app: ExpenseApp, startMonth: YearMonth?, startCategory: String?, onBack: () -> Unit, onOpenExpense: (Expense) -> Unit) {
    val data by app.data.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(startCategory) }
    var month by rememberSaveable { mutableStateOf(startMonth?.toString()) }
    val q = query.trim()
    val shown = remember(data, q, category, month, settings.currency) {
        data.expenses.filter { e ->
            (category == null || e.category == category) &&
                (month == null || e.month.toString() == month) &&
                (q.isEmpty() || e.merchant.contains(q, true) || e.description.contains(q, true) || e.payment.contains(q, true) ||
                    e.amountText(settings.currency).contains(q) || e.amount.money().contains(q))
        }.sortedByDescending { it.date }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { TextButton(onClick = onBack) { Text("←", fontSize = 20.sp) } },
                title = {
                    Column {
                        Text("All expenses", fontWeight = FontWeight.Bold)
                        val waiting = shown.count { it.waiting(settings.currency) }
                        Text(
                            "${shown.size} shown · ${spendTotal(shown.map { it.toCore() }, settings.currency).money()}" +
                                (if (waiting > 0) " · $waiting waiting for a rate" else ""),
                            fontSize = 12.sp, color = Muted,
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp)) {
            item {
                OutlinedTextField(query, { query = it }, label = { Text("Search merchant, description, amount") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (month != null) FilterChip(selected = true, onClick = { month = null }, label = { Text(YearMonth.parse(month).format(MonthTitle) + "  ✕") })
                    FilterChip(selected = category == null, onClick = { category = null }, label = { Text("All") })
                    data.categories.forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(categoryEmoji(c) + " " + c) })
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            items(shown.size) { i ->
                val e = shown[i]
                if (i == 0 || shown[i - 1].month != e.month) {
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp)) {
                        Text(e.month.format(MonthTitle).uppercase(), color = Indigo, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(spendTotal(shown.filter { it.month == e.month }.map { it.toCore() }, settings.currency).money(), color = Indigo, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                ExpenseRow(e, settings.currency) { onOpenExpense(e) }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
    }
}
