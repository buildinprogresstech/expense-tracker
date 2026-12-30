package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.buildinprogresstech.expenses.core.CategoryStyle
import io.github.buildinprogresstech.expenses.core.GroupTotal
import io.github.buildinprogresstech.expenses.core.emojiFor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.YearMonth
import java.time.format.TextStyle as JTextStyle
import java.util.Locale


private val CategoryColors = mapOf(
    "Groceries" to Color(0xFF43A047),
    "Dining" to Color(0xFFFB8C00),
    "Transport" to Color(0xFF1E88E5),
    "Utilities" to Color(0xFF00897B),
    "Shopping" to Color(0xFF8E24AA),
    "Home Improvement" to Color(0xFF6D4C41),
    "Travel" to Color(0xFF039BE5),
    "Health" to Color(0xFFE53935),
    "Entertainment" to Color(0xFFD81B60),
    "Other" to Color(0xFF757575),
)
private val Extra = listOf(Color(0xFF5E35B1), Color(0xFFC0CA33), Color(0xFF00ACC1), Color(0xFFF4511E))

fun categoryColor(c: String): Color = CategoryColors[c] ?: Extra[(c.hashCode() and 0x7fffffff) % Extra.size]

/** What the user set per category, by lower-case name; provided once at the top of the app. Empty = every default. */
val LocalCategoryStyles = staticCompositionLocalOf { emptyMap<String, CategoryStyle>() }

/** The emoji of a category: the user's pick, else the built-in one (🧾 for others). */
@Composable
fun categoryEmoji(c: String): String = emojiFor(c, LocalCategoryStyles.current)

/** green under 75 % of budget, amber 75–99 %, red at or over. */
@Composable
fun budgetColor(pct: Double): Color = when {
    pct >= 1.0 -> Red
    pct >= 0.75 -> Amber
    else -> Green
}

/** Spending split by category as a donut, total in the middle, legend with share and amount beside it. */
@Composable
fun CategoryPie(spend: List<CategorySpend>, onCategory: (String) -> Unit) {
    val parts = spend.filter { it.spent > 0 }
    val total = parts.sumOf { it.spent }
    if (total <= 0) {
        Text("No spending this month yet.", color = Muted, modifier = Modifier.padding(vertical = 24.dp))
        return
    }
    val measurer = rememberTextMeasurer()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(150.dp)) {
            val stroke = size.minDimension * 0.22f
            val inset = stroke / 2
            var start = -90f
            for (p in parts) {
                val sweep = (p.spent / total * 360).toFloat()
                drawArc(categoryColor(p.category), start, sweep - 0.8f, false, Offset(inset, inset),
                    Size(size.width - stroke, size.height - stroke), style = Stroke(stroke))
                start += sweep
            }
            val label = measurer.measure(total.moneyShort(), TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold))
            drawText(label, topLeft = Offset((size.width - label.size.width) / 2, (size.height - label.size.height) / 2))
        }
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            parts.take(8).forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.pointerInput(p.category) { detectTapGestures { onCategory(p.category) } }) {
                    Box(Modifier.size(10.dp).background(categoryColor(p.category), CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(p.category, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("${(p.spent / total * 100).toInt()}%", fontSize = 12.sp, color = Muted)
                    Spacer(Modifier.width(6.dp))
                    Text(p.spent.moneyShort(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (parts.size > 8) Text("+ ${parts.size - 8} more", fontSize = 12.sp, color = Muted)
        }
    }
}

/** One line per category: spent / budget, a bar coloured by how much of the budget is used, and $ left or over. */
@Composable
fun BudgetBars(spend: List<CategorySpend>, onCategory: (String) -> Unit) {
    if (spend.isEmpty()) {
        Text("No spending or budgets for this month.", color = Muted, modifier = Modifier.padding(vertical = 24.dp))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        spend.forEach { c -> BudgetBarRow(c, onCategory) }
    }
}

/** One category's budget bar (or spent-only bar when it has no budget); tap opens the category. */
@Composable
fun BudgetBarRow(c: CategorySpend, onCategory: (String) -> Unit) {
    Column(Modifier.pointerInput(c.category) { detectTapGestures { onCategory(c.category) } }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(categoryEmoji(c.category) + "  " + c.category, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(
                if (c.budget > 0) "${c.spent.money()} / ${c.budget.moneyShort()}" else c.spent.money(),
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(4.dp))
        if (c.budget > 0) {
            val color = budgetColor(c.pct)
            Box(Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp))) {
                Box(Modifier.fillMaxWidth(c.pct.coerceIn(0.0, 1.0).toFloat()).height(8.dp).background(color, RoundedCornerShape(4.dp)))
            }
            Spacer(Modifier.height(2.dp))
            val left = c.budget - c.spent
            Text(
                "${(c.pct * 100).toInt()}% · " + if (left >= 0) "${left.money()} left" else "${(-left).money()} over",
                fontSize = 11.sp, color = if (left >= 0) Muted else Red,
            )
        } else {
            Box(Modifier.fillMaxWidth().height(8.dp).background(categoryColor(c.category).copy(alpha = 0.35f), RoundedCornerShape(4.dp)))
            Spacer(Modifier.height(2.dp))
            Text("no budget", fontSize = 11.sp, color = Muted)
        }
    }
}

/** Budget bars grouped by budget group, with an uppercase subtotal header per group. */
@Composable
fun GroupedBudgetBars(groups: List<GroupTotal>, spend: List<CategorySpend>, onCategory: (String) -> Unit) {
    if (groups.isEmpty()) {
        Text("No spending or budgets for this month.", color = Muted, modifier = Modifier.padding(vertical = 24.dp))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        groups.forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(group.group.uppercase(), color = Indigo, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(
                        if (group.budget > 0) "${group.spent.money()} / ${group.budget.moneyShort()}" else group.spent.money(),
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
                group.categories.forEach { cat ->
                    val c = spend.firstOrNull { it.category == cat }
                    if (c != null) BudgetBarRow(c, onCategory)
                }
            }
        }
    }
}

/**
 * Spending per month, stacked by category, the month total on top of each bar (red over the total budget,
 * green at or under), and the total monthly budget as a dashed line. Tap a bar to pick that month.
 */
@Composable
fun TrendChart(data: ExpenseData, months: List<YearMonth>, selected: YearMonth, home: String, onSelect: (YearMonth) -> Unit) {
    val measurer = rememberTextMeasurer()
    // Read here: the canvas drawing below isn't composable.
    val indigo = Indigo; val muted = Muted; val red = Red; val green = Green
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    val budget = data.budgets.values.sum()
    val stacks = months.map { m ->
        data.expenses.filter { it.month == m }.groupBy { it.category }
            .mapValues { (_, l) -> l.sumOf { it.spend(home) ?: 0.0 } }.filterValues { it > 0 }
            .entries.sortedByDescending { it.value }
    }
    val totals = stacks.map { s -> s.sumOf { it.value } }
    val max = maxOf(totals.maxOrNull() ?: 0.0, budget, 1.0) * 1.15
    Canvas(
        Modifier.fillMaxWidth().height(190.dp).pointerInput(months) {
            detectTapGestures { pos ->
                val slot = size.width / months.size.toFloat()
                val i = (pos.x / slot).toInt().coerceIn(0, months.size - 1)
                onSelect(months[i])
            }
        },
    ) {
        val labelH = 18.dp.toPx()
        val chartH = size.height - labelH
        val slot = size.width / months.size
        val barW = slot * 0.62f
        months.forEachIndexed { i, m ->
            val x = i * slot + (slot - barW) / 2
            var y = chartH
            if (m == selected) drawRoundRect(indigo.copy(alpha = 0.08f), Offset(i * slot + 1, 0f), Size(slot - 2, size.height), CornerRadius(6f))
            for ((cat, v) in stacks[i]) {
                val h = (v / max * chartH).toFloat()
                drawRect(categoryColor(cat), Offset(x, y - h), Size(barW, h))
                y -= h
            }
            val total = totals[i]
            if (total > 0) {
                val t = measurer.measure(total.moneyShort(), TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Bold,
                    color = if (budget > 0 && total > budget) red else if (budget > 0) green else neutral))
                drawText(t, topLeft = Offset(i * slot + (slot - t.size.width) / 2, (y - t.size.height - 2).coerceAtLeast(0f)))
            }
            val label = measurer.measure(m.month.getDisplayName(JTextStyle.SHORT, Locale.CANADA).take(3),
                TextStyle(fontSize = 10.sp, color = if (m == selected) indigo else muted, fontWeight = if (m == selected) FontWeight.Bold else FontWeight.Normal))
            drawText(label, topLeft = Offset(i * slot + (slot - label.size.width) / 2, chartH + 3))
        }
        if (budget > 0) {
            val by = (chartH - budget / max * chartH).toFloat()
            drawLine(red.copy(alpha = 0.7f), Offset(0f, by), Offset(size.width, by), strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        }
    }
}
