package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.buildinprogresstech.expenses.core.GeminiModelInfo
import io.github.buildinprogresstech.expenses.core.GeminiModels
import io.github.buildinprogresstech.expenses.core.UsageRow
import io.github.buildinprogresstech.expenses.core.UsageSummary
import io.github.buildinprogresstech.expenses.core.summarizeUsage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Where Google shows the user's own limits (they depend on the Google project and its billing tier). */
const val AI_STUDIO_LIMITS_URL = "https://aistudio.google.com/rate-limit"

/** Where the user creates a free Gemini key. */
const val AI_STUDIO_KEY_URL = "https://aistudio.google.com/apikey"

/** What the model picker shows. [options] is empty until the list has loaded; [loadFailed]: it couldn't be loaded. */
data class ModelPickerUi(
    val saved: String,
    val options: List<GeminiModelInfo> = emptyList(),
    val loadFailed: Boolean = false,
    val status: String? = null,
)

/** The choices: Gemini's list, plus the saved model and the default when the list doesn't have them. */
internal fun modelChoices(ui: ModelPickerUi): List<Pair<GeminiModelInfo, String?>> {
    val listed = ui.options.map { it.id }.toSet()
    val loaded = ui.options.isNotEmpty() && !ui.loadFailed
    val extra = buildList {
        if (ui.saved !in listed) add(GeminiModelInfo(ui.saved, ui.saved) to if (loaded) "⚠ not offered any more" else null)
        if (GeminiModels.DEFAULT !in listed && GeminiModels.DEFAULT != ui.saved) add(GeminiModelInfo(GeminiModels.DEFAULT, GeminiModels.DEFAULT) to null)
    }
    return ui.options.map { it to null } + extra
}

internal fun modelLabel(m: GeminiModelInfo, note: String?): String =
    (if (m.displayName == m.id) m.id else "${m.displayName} (${m.id})") +
        (if (m.id == GeminiModels.DEFAULT) " · recommended" else "") + (if (note != null) " · $note" else "")

/** The model picker without the app behind it, so it can be previewed and tested. */
@Composable
fun ModelPickerContent(ui: ModelPickerUi, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val choices = modelChoices(ui)
    val current = choices.firstOrNull { it.first.id == ui.saved }
    Text("Model", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text((current?.let { modelLabel(it.first, it.second) } ?: ui.saved) + "  ▾", fontSize = 14.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { (m, note) ->
                DropdownMenuItem(text = { Text(modelLabel(m, note)) }, onClick = { open = false; onPick(m.id) })
            }
        }
    }
    Text(
        "Reads your receipts and their line items. Cheaper models cost less per receipt; Gemini's Pro models aren't offered because they cost much more and don't read receipts better.",
        fontSize = 12.sp, color = Muted,
    )
    if (ui.loadFailed) Text("Couldn't load the list of models; showing the saved one and the recommended one.", fontSize = 12.sp, color = Muted)
    Status(ui.status)
}

/** Picks the Gemini model: the list comes from the saved key, and picking one saves it and wakes the reader. */
@Composable
fun ModelPicker(app: ExpenseApp, keyVersion: Int = 0) {
    val scope = rememberCoroutineScope()
    val settings by app.settings.collectAsStateWithLifecycle()
    var options by remember { mutableStateOf<List<GeminiModelInfo>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    // Loads again when the key is saved or removed: another key can have other models.
    LaunchedEffect(keyVersion) {
        options = emptyList()
        failed = false
        val list = runCatching { withContext(Dispatchers.IO) { app.gemini.models() } }.getOrNull()
        if (list is GeminiClient.ModelList.Ok && list.models.isNotEmpty()) options = list.models else failed = true
    }
    ModelPickerContent(ModelPickerUi(settings.geminiModel, options, failed, status)) { id ->
        scope.launch {
            status = runCatching { app.saveSettings(settings.copy(geminiModel = id)) }.fold(
                { ReadWorker.enqueue(app); "✓ Model saved" },
                { "⚠ ${it.message}" },
            )
        }
    }
}

/** What the usage block shows: this phone's counts for today and this month, and when Google's day ends in the user's time. */
data class GeminiUsageUi(val summary: UsageSummary, val resetLocal: String)

private fun count(n: Long) = "%,d".format(n)

private fun line(r: UsageRow): String {
    val limited = if (r.limited > 0) " · limit hit ${r.limited}×" else ""
    val reqs = if (r.requests == 1L) "1 request" else "${count(r.requests)} requests"
    return "${r.model} · $reqs · ${count(r.promptTokens)} input tokens · ${count(r.outputTokens)} output tokens$limited"
}

/** This phone's Gemini usage, so the user can compare it with their own limits. */
@Composable
fun GeminiUsageContent(ui: GeminiUsageUi, onOpenLimits: () -> Unit) {
    Text("This phone's Gemini usage", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    val s = ui.summary
    s.today.filter { it.dailyLimitHit }.forEach { r ->
        val limit = if (r.dailyLimit > 0) " (${count(r.dailyLimit)} requests a day)" else ""
        Text(
            "⚠ Daily limit reached for ${r.model}$limit. Receipts will be read after ${ui.resetLocal}, or choose another model.",
            fontSize = 13.sp, color = Red,
        )
    }
    if (s.month.isEmpty()) {
        Text("Nothing sent to Gemini yet this month.", fontSize = 13.sp, color = Muted)
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Today (Google's day ends at ${ui.resetLocal}, midnight Pacific)", fontSize = 12.sp, color = Muted)
            if (s.today.isEmpty()) Text("Nothing yet.", fontSize = 13.sp)
            s.today.forEach { Text(line(it), fontSize = 13.sp) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("This month", fontSize = 12.sp, color = Muted)
            s.month.forEach { Text(line(it), fontSize = 13.sp) }
        }
    }
    Text(
        "Counts only this phone. Google's limits apply to your whole Google project, including use outside this app, and depend on its billing tier. " +
            "Input tokens are what the per-minute token limit counts.",
        fontSize = 12.sp, color = Muted,
    )
    TextButton(onClick = onOpenLimits) { Text("See your limits in AI Studio") }
}

@Composable
fun GeminiUsage(app: ExpenseApp) {
    val rows by remember { app.expenses.usage() }.collectAsStateWithLifecycle(emptyList())
    val uri = LocalUriHandler.current
    val now = Instant.now()
    val summary = summarizeUsage(rows, now)
    val resetLocal = summary.resetAt.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
    GeminiUsageContent(GeminiUsageUi(summary, resetLocal)) {
        // With no browser installed Compose's handler throws; the link just does nothing then.
        try { uri.openUri(AI_STUDIO_LIMITS_URL) } catch (_: IllegalArgumentException) {} catch (_: android.content.ActivityNotFoundException) {}
    }
}

/** The Gemini section's model and usage parts, under the key editor. Only here (not in first-run setup). */
@Composable
fun GeminiModelAndUsage(app: ExpenseApp, keyVersion: Int = 0) {
    HorizontalDivider()
    ModelPicker(app, keyVersion)
    HorizontalDivider()
    GeminiUsage(app)
}
