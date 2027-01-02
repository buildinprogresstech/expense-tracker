package io.github.buildinprogresstech.expenses

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.text.selection.SelectionContainer
import io.github.buildinprogresstech.expenses.core.SUPPORT_EMAIL
import io.github.buildinprogresstech.expenses.core.TESTER_GUIDE_URL
import io.github.buildinprogresstech.expenses.core.feedbackEmail
import io.github.buildinprogresstech.expenses.core.versionText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.buildinprogresstech.expenses.core.AppSettings
import io.github.buildinprogresstech.expenses.core.PRIVACY_URL
import io.github.buildinprogresstech.expenses.core.SOURCE_URL
import io.github.buildinprogresstech.expenses.core.SUPPORT_URL
import io.github.buildinprogresstech.expenses.core.ThemeMode
import io.github.buildinprogresstech.expenses.core.showSupportLink
import io.github.buildinprogresstech.expenses.core.CategoryEdit
import io.github.buildinprogresstech.expenses.core.CATEGORY_EMOJIS
import io.github.buildinprogresstech.expenses.core.CategoryStyle
import io.github.buildinprogresstech.expenses.core.FALLBACK_CATEGORY
import io.github.buildinprogresstech.expenses.core.MAX_CATEGORY_HINT_LENGTH
import io.github.buildinprogresstech.expenses.core.emojiFor
import io.github.buildinprogresstech.expenses.core.listedCategory
import io.github.buildinprogresstech.expenses.core.Tax
import io.github.buildinprogresstech.expenses.core.money
import io.github.buildinprogresstech.expenses.core.fxRateLine
import io.github.buildinprogresstech.expenses.core.GeminiFailure
import io.github.buildinprogresstech.expenses.core.PastedKey
import io.github.buildinprogresstech.expenses.core.pastedKey
import io.github.buildinprogresstech.expenses.core.parseFxRate
import io.github.buildinprogresstech.expenses.core.TaxRegion
import io.github.buildinprogresstech.expenses.core.TaxRegions
import io.github.buildinprogresstech.expenses.core.backupSaveName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The Settings list screen; [onOpen] opens a sub-page. */
@Composable
fun SettingsScreen(app: ExpenseApp, onBack: () -> Unit, onOpen: (SettingsPage) -> Unit) {
    val settings by app.settings.collectAsStateWithLifecycle()
    val data by app.data.collectAsStateWithLifecycle()
    val theme by app.themeMode.collectAsStateWithLifecycle()
    val keySaved = remember { app.geminiKey.get() != null }
    val drive = remember { app.driveConnected }
    val version = remember { appVersion(app) }
    SettingsListContent(
        settingsSummary(settings, keySaved, data.categories.size, drive, theme, version, ZoneId.systemDefault().id),
        onBack,
        onOpen,
    )
}

/** A Settings sub-page's frame: back header with [title] and a scrolling body. */
@Composable
private fun SettingsPageFrame(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("←", fontSize = 20.sp) }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            content()
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** One Settings sub-page for [page], with Back returning to the list. */
@Composable
fun SettingsPageScreen(app: ExpenseApp, page: SettingsPage, onBack: () -> Unit) {
    SettingsPageFrame(page.title, onBack) {
        when (page) {
            SettingsPage.GEMINI -> Section("Gemini API key") {
                // The model list comes from the saved key, so it is loaded again whenever the key changes.
                var keyVersion by remember { mutableIntStateOf(0) }
                GeminiKeyEditor(app, onKeyChanged = { keyVersion++ })
                GeminiModelAndUsage(app, keyVersion)
            }
            SettingsPage.PHOTOS -> Section("Receipt photos") { PhotoSettings(app) }
            SettingsPage.CATEGORIES -> Section("Categories") { CategoryEditor(app) }
            SettingsPage.TAX_REGION -> Section("Tax region") { RegionEditor(app) }
            SettingsPage.CURRENCY -> {
                Section("Currency") { CurrencyEditor(app) }
                Section("Exchange rates") { FxEditor(app) }
            }
            SettingsPage.BACKUPS -> BackupEditor(app)
            SettingsPage.APPEARANCE -> Section("Appearance") { ThemeEditor(app) }
            SettingsPage.ABOUT -> Section("About") { About(app) }
        }
    }
}

/** A Settings sub-page opened from the Settings list; [tag] is its row's test tag. */
enum class SettingsPage(val title: String, val tag: String) {
    GEMINI("Gemini", "settings-gemini"),
    PHOTOS("Receipt photos", "settings-photos"),
    CATEGORIES("Categories", "settings-categories"),
    TAX_REGION("Tax region", "settings-tax-region"),
    CURRENCY("Currency & rates", "settings-currency"),
    BACKUPS("Backups", "settings-backups"),
    APPEARANCE("Appearance", "settings-appearance"),
    ABOUT("About", "settings-about"),
}

/** The one-line summary under each row of the Settings list, plus the time-zone footnote. */
data class SettingsSummary(
    val gemini: String,
    val photos: String,
    val categories: String,
    val taxRegion: String,
    val currency: String,
    val backups: String,
    val appearance: String,
    val about: String,
    val timeZone: String,
) {
    /** The summary for [page]. */
    fun of(page: SettingsPage): String = when (page) {
        SettingsPage.GEMINI -> gemini
        SettingsPage.PHOTOS -> photos
        SettingsPage.CATEGORIES -> categories
        SettingsPage.TAX_REGION -> taxRegion
        SettingsPage.CURRENCY -> currency
        SettingsPage.BACKUPS -> backups
        SettingsPage.APPEARANCE -> appearance
        SettingsPage.ABOUT -> about
    }
}

/** Builds the Settings list summaries from the current settings and phone state. */
fun settingsSummary(
    settings: AppSettings,
    keySaved: Boolean,
    categoryCount: Int,
    driveConnected: Boolean,
    theme: ThemeMode,
    version: String,
    timeZone: String,
): SettingsSummary = SettingsSummary(
    gemini = if (keySaved) "Key saved · ${settings.geminiModel}" else "No key yet: receipts wait for one",
    photos = buildString {
        append(
            when (settings.photoDays) {
                0 -> "Kept always"
                1 -> "Kept 1 day"
                else -> "Kept ${settings.photoDays} days"
            },
        )
        if (settings.autoPhotoCleanup) append(" · cleaned up daily")
    },
    categories = if (categoryCount == 1) "1 category" else "$categoryCount categories",
    taxRegion = "${settings.region.name} · ${rateSummary(settings.region)}",
    currency = settings.currency + " · " + if (settings.fxAuto) "rates fetched automatically" else "typed rates only",
    backups = if (driveConnected) "Google Drive · connected" else "Google Drive or a file",
    appearance = theme.label,
    about = if (version.isBlank()) APP_NAME else "$APP_NAME $version",
    timeZone = "Dates use this phone's time zone ($timeZone).",
)

/** The Settings list grouped into sub-page rows; [onOpen] opens the tapped page. */
@Composable
fun SettingsListContent(summary: SettingsSummary, onBack: () -> Unit, onOpen: (SettingsPage) -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("←", fontSize = 20.sp) }
            Text("Settings", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val groups = listOf(
                "Reading receipts" to listOf(SettingsPage.GEMINI, SettingsPage.PHOTOS),
                "Money" to listOf(SettingsPage.CATEGORIES, SettingsPage.TAX_REGION, SettingsPage.CURRENCY),
                "Your data" to listOf(SettingsPage.BACKUPS),
                "App" to listOf(SettingsPage.APPEARANCE, SettingsPage.ABOUT),
            )
            for ((groupName, pages) in groups) {
                Text(groupName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Indigo, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(12.dp))) {
                    pages.forEachIndexed { i, page ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpen(page) }.testTag(page.tag).padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(page.title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Text(summary.of(page), fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("›", fontSize = 20.sp, color = Muted)
                        }
                        if (i < pages.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    }
                }
            }
            Text(summary.timeZone, fontSize = 12.sp, color = Muted, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** The theme picker for this phone: System follows the phone's dark mode. Kept on this phone only (ADR 0019). */
@Composable
fun ThemeContent(mode: ThemeMode, onPick: (ThemeMode) -> Unit) {
    Text("Theme", fontWeight = FontWeight.Medium, fontSize = 14.sp)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        ThemeMode.entries.forEachIndexed { i, m ->
            SegmentedButton(
                selected = m == mode,
                onClick = { onPick(m) },
                shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                modifier = Modifier.testTag("theme-${m.id}"),
            ) { Text(m.label) }
        }
    }
    Text("System follows your phone's dark mode.", fontSize = 12.sp, color = Muted)
}

@Composable
private fun ThemeEditor(app: ExpenseApp) {
    val mode by app.themeMode.collectAsStateWithLifecycle()
    ThemeContent(mode, app::setThemeMode)
}

const val APP_NAME = "Sumslip"

/**
 * What the About section shows: [version] is "1.2.3 (1203)", [source] where the app was installed from, [showSupport]
 * whether the Support row is there (Google Play didn't install the app, ADR 0023), [status] a line under Send feedback.
 */
data class AboutUi(val version: String, val source: String, val showSupport: Boolean, val status: String? = null)

/** [onFeedback] opens a filled-in email in the phone's email app; [onOpen] opens a web page. */
class AboutActions(val onFeedback: () -> Unit = {}, val onOpen: (String) -> Unit = {})

/** The About section: version and install source, Send feedback, then the links (and Support only off Play). */
@Composable
fun AboutContent(ui: AboutUi, on: AboutActions) {
    Text(if (ui.version.isBlank()) APP_NAME else "$APP_NAME ${ui.version}", fontWeight = FontWeight.Medium, modifier = Modifier.testTag("about-version"))
    Text(ui.source, fontSize = 12.sp, color = Muted)
    OutlinedButton(onClick = on.onFeedback, modifier = Modifier.testTag("about-feedback")) { Text("Send feedback") }
    Text("Opens your email app with the version and phone filled in. You can edit it before sending.", fontSize = 12.sp, color = Muted)
    // Selectable, so the address can be copied when no email app opens.
    ui.status?.let { SelectionContainer { Text(it, fontSize = 12.sp, modifier = Modifier.testTag("about-status")) } }
    Text("Tester guide", color = Indigo, modifier = Modifier.fillMaxWidth().testTag("about-guide").clickable { on.onOpen(TESTER_GUIDE_URL) }.padding(vertical = 6.dp))
    Text("Source code on GitHub", color = Indigo, modifier = Modifier.fillMaxWidth().clickable { on.onOpen(SOURCE_URL) }.padding(vertical = 6.dp))
    Text("Privacy", color = Indigo, modifier = Modifier.fillMaxWidth().testTag("about-privacy").clickable { on.onOpen(PRIVACY_URL) }.padding(vertical = 6.dp))
    if (ui.showSupport) {
        HorizontalDivider()
        Text("Support $APP_NAME ♥", color = Indigo, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().clickable { on.onOpen(SUPPORT_URL) }.padding(top = 6.dp))
        Text("$APP_NAME is free and has no ads. If it helps you, you can support its development.", fontSize = 12.sp, color = Muted)
    }
}

@Composable
private fun About(app: ExpenseApp) {
    val uri = LocalUriHandler.current
    // The activity, not the app: starting an activity from the Application context needs a new task.
    val context = LocalContext.current
    val info = remember { runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull() }
    val versionName = info?.versionName ?: ""
    val versionCode = info?.longVersionCode ?: 0L
    // The same rule as the Support link, so the two never disagree.
    val showSupport = showSupportLink(app.installingPackage, app.initiatingPackage, app.originatingPackage)
    val fromPlay = !showSupport
    var status by remember { mutableStateOf<String?>(null) }
    val ui = AboutUi(
        version = appVersion(app),
        source = if (fromPlay) "Installed from Google Play" else "Installed from GitHub or another source",
        showSupport = showSupport,
        status = status,
    )
    AboutContent(ui, AboutActions(
        onFeedback = {
            val mail = feedbackEmail(APP_NAME, versionName, versionCode, fromPlay, Build.VERSION.RELEASE, Build.VERSION.SDK_INT, Build.MANUFACTURER, Build.MODEL)
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                .putExtra(Intent.EXTRA_EMAIL, arrayOf(mail.to))
                .putExtra(Intent.EXTRA_SUBJECT, mail.subject)
                .putExtra(Intent.EXTRA_TEXT, mail.body)
            status = try { context.startActivity(intent); null } catch (_: ActivityNotFoundException) { "No email app found. Write to $SUPPORT_EMAIL" }
        },
        onOpen = { url ->
            // No browser: nothing opens (Compose turns "no app can open it" into IllegalArgumentException).
            try { uri.openUri(url) } catch (_: ActivityNotFoundException) {} catch (_: IllegalArgumentException) {}
        },
    ))
}

/** The app's version as "1.2.3 (1203)", or "" when the package info or version name is missing. */
private fun appVersion(app: ExpenseApp): String {
    val info = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
    val name = info?.versionName ?: ""
    return if (name.isBlank()) "" else versionText(name, info?.longVersionCode ?: 0L)
}

/** First run: the Gemini key, then region and currency, then categories. Each step can be changed later in Settings. */
@Composable
fun SetupScreen(app: ExpenseApp) {
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    // A backup was restored here: everything but the Gemini key came back, so only that is asked for.
    var restored by rememberSaveable { mutableStateOf(false) }
    SetupContent(
        step, restored,
        onBack = { step-- },
        onNext = { step++ },
        onDone = { scope.launch { app.finishSetup() } },
        geminiKey = { GeminiKeyEditor(app) },
        restore = {
            BackupEditor(app, firstRun = true, onRestored = {
                // A key typed earlier in this setup is still there: nothing more to ask.
                scope.launch {
                    if (withContext(Dispatchers.IO) { app.geminiKey.get() } != null) app.finishSetup() else restored = true
                }
            })
        },
        region = { RegionEditor(app) },
        currency = { CurrencyEditor(app) },
        categories = { CategoryEditor(app) },
    )
}

const val SETUP_STEPS = 3

/** The setup frame: which step shows, and Back / Next / Done. The editors are passed in, so it needs no app. */
@Composable
fun SetupContent(
    step: Int,
    restored: Boolean,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onDone: () -> Unit,
    geminiKey: @Composable () -> Unit,
    restore: @Composable () -> Unit,
    region: @Composable () -> Unit,
    currency: @Composable () -> Unit,
    categories: @Composable () -> Unit,
) {
    val last = restored || step >= SETUP_STEPS - 1
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!restored) Text("Step ${step + 1} of $SETUP_STEPS", fontSize = 13.sp, color = Muted)
            if (restored) {
                Text("Backup restored", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Your expenses, budgets, categories and settings are back. Your Gemini key isn't kept in backups, so add it again to read new receipts.", fontSize = 15.sp)
                Section("Your Gemini API key") {
                    Text("You can also add it later in Settings.", fontSize = 13.sp, color = Muted)
                    geminiKey()
                }
            } else when (step) {
                0 -> {
                    Text("Welcome", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("Photograph a receipt and it's read for you: merchant, date, amount and category. Everything stays on this phone.", fontSize = 15.sp)
                    Section("Your Gemini API key") {
                        Text("Receipts are read by Google's Gemini with your own key, so you control the cost (the free tier is plenty for most people). " +
                            "You can also add it later in Settings.", fontSize = 13.sp, color = Muted)
                        geminiKey()
                    }
                    Section("New phone? Restore your backup") {
                        Text("Bring back your expenses from Google Drive, or from a backup file you saved.", fontSize = 13.sp, color = Muted)
                        restore()
                    }
                }
                1 -> {
                    Text("Tax and currency", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Section("Where do you shop?") {
                        Text("Used to work out the tax on each item when you split a receipt by category.", fontSize = 13.sp, color = Muted)
                        region()
                    }
                    Section("Currency") { currency() }
                }
                else -> {
                    Text("Categories", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Section("Your categories") {
                        Text("Receipts are sorted into these. Add your own, remove the ones you don't need, or change the order.", fontSize = 13.sp, color = Muted)
                        categories()
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0 && !restored) TextButton(onClick = onBack) { Text("Back") }
            Spacer(Modifier.weight(1f))
            Button(onClick = if (last) onDone else onNext, colors = ButtonDefaults.buttonColors(containerColor = Indigo)) { Text(if (last) "Done" else "Next") }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
internal fun Status(text: String?) {
    if (text == null) return
    val color = when {
        text.startsWith("✓") -> Green
        text.startsWith("✗") || text.startsWith("⚠") -> Red
        else -> Muted
    }
    Text(text, fontSize = 13.sp, color = color)
}

/** What the Gemini key editor shows. [saved] is the key kept on the phone ("" when none); [key] is what's in the field. */
data class GeminiKeyUi(
    val key: String = "",
    val saved: String = "",
    val show: Boolean = false,
    val status: String? = null,
    val busy: Boolean = false,
)

class GeminiKeyActions(
    val onKeyChange: (String) -> Unit = {},
    val onToggleShow: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onRemove: () -> Unit = {},
    val onPaste: () -> Unit = {},
    val onGetKey: () -> Unit = {},
)

/** The key editor without the app behind it. With no key saved it also explains how to get one. */
@Composable
fun GeminiKeyContent(ui: GeminiKeyUi, on: GeminiKeyActions) {
    if (ui.saved.isEmpty()) {
        Text(
            "It's free and needs no card.\n1. Sign in with your Google account.\n2. Tap Create API key.\n3. Tap Copy, then come back here.",
            fontSize = 13.sp, color = Muted,
        )
        OutlinedButton(onClick = on.onGetKey) { Text("Get a free key") }
    }
    OutlinedTextField(
        ui.key, { on.onKeyChange(it.trim()) },
        label = { Text("Gemini API key") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (ui.show) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { TextButton(onClick = on.onToggleShow) { Text(if (ui.show) "Hide" else "Show", fontSize = 13.sp) } },
    )
    Text(
        when {
            ui.saved.isEmpty() -> "No key saved yet."
            ui.key == ui.saved -> "Key saved (${ui.saved.length} characters), kept encrypted on this phone."
            else -> "Not saved yet."
        },
        fontSize = 12.sp, color = Muted,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(
            enabled = !ui.busy && ui.key.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = Indigo),
            onClick = on.onSave,
        ) { Text("Save key") }
        OutlinedButton(enabled = !ui.busy, onClick = on.onPaste) { Text("Paste") }
        if (ui.saved.isNotEmpty()) {
            OutlinedButton(enabled = !ui.busy, onClick = on.onRemove) { Text("Remove") }
        }
    }
    Status(ui.status)
}

/**
 * Enter, paste, test, save or remove the Gemini key. Saving starts reading receipts waiting for a key.
 * [gemini] and [keys] are the app's own; tests pass fakes.
 */
@Composable
fun GeminiKeyEditor(
    app: ExpenseApp,
    onKeyChanged: () -> Unit = {},
    gemini: GeminiClient = app.gemini,
    keys: SecretStore = app.geminiKey,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val uri = LocalUriHandler.current
    var saved by remember { mutableStateOf(keys.get().orEmpty()) }
    // Deliberately `remember`, not `rememberSaveable`: saving it would put the key in the saved-instance Bundle.
    var key by remember { mutableStateOf(saved) }
    var show by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    suspend fun keep(candidate: String) {
        withContext(Dispatchers.IO) { keys.set(candidate) }
        saved = candidate
        ReadWorker.enqueue(app)
        onKeyChanged()
    }

    /**
     * Checks [candidate] with Gemini and keeps it unless Google refuses it. Used by Save key and Paste.
     * With [keepIfUnreachable] false, a key that couldn't be checked for lack of a connection is left unsaved (a paste must
     * not replace a saved key by one nobody has checked).
     */
    suspend fun save(candidate: String, keepIfUnreachable: Boolean = true) {
        status = "Checking the key…"
        val failure = runCatching { withContext(Dispatchers.IO) { gemini.check(candidate) } }
        status = failure.fold(
            { f ->
                if (f == null || f !is GeminiFailure.Key) {
                    keep(candidate)
                    if (f == null) "✓ Key works and is saved" else "✓ Saved. Couldn't check it right now: ${f.message}"
                } else "✗ ${f.message.trimEnd('.')}. Not saved."
            },
            {
                if (it is kotlinx.coroutines.CancellationException) throw it
                if (keepIfUnreachable) {
                    // No connection: keep the key anyway; receipts wait until they can be read.
                    keep(candidate)
                    "✓ Saved. Couldn't reach Gemini to check it (${it.message})"
                } else "Couldn't reach Gemini to check it. Tap Save key to keep it anyway."
            },
        )
    }

    GeminiKeyContent(
        GeminiKeyUi(key, saved, show, status, busy),
        GeminiKeyActions(
            onKeyChange = { key = it; status = null },
            onToggleShow = { show = !show },
            onSave = {
                if (!busy) {
                    busy = true
                    val candidate = key
                    scope.launch { try { save(candidate) } finally { busy = false } }
                }
            },
            onRemove = {
                keys.set(null)
                saved = ""; key = ""
                onKeyChanged()
                status = "Key removed. New receipts wait until you add one."
            },
            onPaste = {
                if (!busy) {
                    busy = true   // set now, not in the coroutine, so a second tap can't start another
                    status = "Reading the clipboard…"
                    scope.launch {
                        try {
                            // The clipboard is read only now, on the tap, so Android's "pasted from clipboard" notice shows only when asked for.
                            val text = try {
                                clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                                    ?.let { item -> item.text?.toString() ?: item.coerceToText(context).toString() }
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }.orEmpty()
                            when (val pasted = pastedKey(text)) {
                                null -> status = "Nothing to paste: copy the key in AI Studio first."
                                is PastedKey.Maybe -> {
                                    key = pasted.text
                                    status = "This doesn't look like a Gemini key. Check it, then tap Save key."
                                }
                                is PastedKey.Gemini -> {
                                    key = pasted.text
                                    save(pasted.text, keepIfUnreachable = saved.isEmpty())
                                }
                            }
                        } finally {
                            busy = false
                        }
                    }
                }
            },
            onGetKey = {
                try {
                    uri.openUri(AI_STUDIO_KEY_URL)
                } catch (_: ActivityNotFoundException) {
                    status = "Open aistudio.google.com/apikey in a browser."
                } catch (_: IllegalArgumentException) {
                    // Compose's AndroidUriHandler turns "no app can open it" into this.
                    status = "Open aistudio.google.com/apikey in a browser."
                }
            },
        ),
    )
}

/** Pick the province or territory (or custom rates). */
@Composable
fun RegionEditor(app: ExpenseApp) {
    val scope = rememberCoroutineScope()
    val settings by app.settings.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf<String?>(null) }
    RegionContent(settings, status, onStatus = { status = it }) { next ->
        scope.launch { status = runCatching { app.saveSettings(next) }.fold({ null }, { "⚠ ${it.message}" }) }
    }
}

/** The region picker without the app behind it, so it can be previewed. [save] writes the settings. */
@Composable
fun RegionContent(settings: AppSettings, status: String?, onStatus: (String?) -> Unit, save: (AppSettings) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var full by remember(settings.customFullRate) { mutableStateOf(pct(settings.customFullRate)) }
    var reduced by remember(settings.customReducedRate) { mutableStateOf(pct(settings.customReducedRate)) }
    var name by remember(settings.customRegionName) { mutableStateOf(settings.customRegionName) }

    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("${settings.region.name} · ${rateSummary(settings.region)}  ▾", fontSize = 14.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            TaxRegions.all.forEach { r ->
                DropdownMenuItem(
                    text = { Text("${r.name} · ${rateSummary(r)}") },
                    onClick = { open = false; save(settings.copy(regionId = r.id)) },
                )
            }
            HorizontalDivider()
            val other = TaxRegions.custom(settings.customRegionName, settings.customFullRate, settings.customReducedRate)
            DropdownMenuItem(
                text = { Text(if (settings.customRegionName.isBlank()) "Other region…" else "${other.name} · ${rateSummary(other)}") },
                onClick = { open = false; save(settings.copy(regionId = TaxRegions.CUSTOM)) },
            )
        }
    }
    if (settings.regionId == TaxRegions.CUSTOM) {
        OutlinedTextField(
            name, { name = it }, label = { Text("Region (optional, e.g. Washington, USA)") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(full, { full = it }, label = { Text("Tax %") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(reduced, { reduced = it }, label = { Text("Reduced %") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
        val f = full.replace(',', '.').trim().toDoubleOrNull()
        val r = reduced.replace(',', '.').trim().ifEmpty { "0" }.toDoubleOrNull()
        val changed = name.trim() != settings.customRegionName || full.trim() != pct(settings.customFullRate) ||
            reduced.trim() != pct(settings.customReducedRate)
        if (changed) {
            TextButton(onClick = {
                if (f == null || r == null) onStatus("⚠ Type the rates as numbers, e.g. 8.25")
                else save(settings.copy(customRegionName = name, customFullRate = f / 100, customReducedRate = r / 100))
            }) { Text("Save") }
        }
        Text(
            "Used to tell Gemini where the receipt is from. Reduced: a lower rate some items get; leave blank if there is none.",
            fontSize = 12.sp, color = Muted,
        )
    }
    Status(status)
}

private fun pct(rate: Double) = TaxRegion.percent(rate).removeSuffix("%")

private fun rateSummary(r: TaxRegion) = r.choices.filter { it != Tax.NONE }.joinToString(", ") { r.label(it) }

/** The currency new expenses get when the receipt doesn't print another one. */
@Composable
fun CurrencyEditor(app: ExpenseApp) {
    val scope = rememberCoroutineScope()
    val settings by app.settings.collectAsStateWithLifecycle()
    var text by remember(settings.currency) { mutableStateOf(settings.currency) }
    var status by remember { mutableStateOf<String?>(null) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            text, { text = it.uppercase().take(3); status = null }, label = { Text("Currency code") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters), modifier = Modifier.width(160.dp),
        )
        if (text != settings.currency) {
            TextButton(onClick = {
                scope.launch { status = runCatching { app.saveSettings(settings.copy(currency = text)) }.fold({ "✓ Saved" }, { "⚠ ${it.message}" }) }
            }) { Text("Save") }
        }
    }
    Text("New expenses use it unless the receipt shows another currency. Expenses already saved keep theirs.", fontSize = 12.sp, color = Muted)
    Status(status)
}

/** Exchange rates for expenses in other currencies: fetched automatically, or typed per currency. */
@Composable
fun FxEditor(app: ExpenseApp) {
    val scope = rememberCoroutineScope()
    val settings by app.settings.collectAsStateWithLifecycle()
    val data by app.data.collectAsStateWithLifecycle()
    val waiting by app.expenses.waitingForRate.collectAsStateWithLifecycle(0)
    var status by remember { mutableStateOf<String?>(null) }
    val used = data.expenses.map { it.currency }.filter { it != settings.currency }.distinct().sorted()
    FxContent(settings, used, waiting, status, { status = it }) { next ->
        scope.launch {
            status = runCatching { app.saveSettings(next) }.fold({ null }, { "⚠ ${it.message}" })
            if (status == null) {
                // A typed rate needs no network: use it now, and let the worker fetch the rest.
                withContext(Dispatchers.IO) { runCatching { app.expenses.fillRates(null) } }
                FxWorker.enqueue(app)
            }
        }
    }
}

/** The exchange-rate settings without the app behind them, so they can be previewed. [used]: foreign currencies in the expenses. */
@Composable
fun FxContent(settings: AppSettings, used: List<String>, waiting: Int, status: String?, onStatus: (String?) -> Unit, save: (AppSettings) -> Unit) {
    var code by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Fetch exchange rates automatically", modifier = Modifier.weight(1f), fontSize = 14.sp)
        Switch(settings.fxAuto, { save(settings.copy(fxAuto = it)) })
    }
    Text(
        "Expenses in another currency are counted in ${settings.currency} using the day's rate. Only the currency codes and the date " +
            "are sent, to frankfurter.dev (central banks' reference rates).",
        fontSize = 12.sp, color = Muted,
    )
    if (waiting > 0) {
        Text(
            (if (waiting == 1) "1 expense is" else "$waiting expenses are") + " waiting for an exchange rate and not counted yet.",
            fontSize = 13.sp, color = Amber,
        )
    }
    HorizontalDivider()
    Text("Rates you typed", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    Text("Used instead of fetching, for any day. Handy for a currency the service doesn't have, or when fetching is off.", fontSize = 12.sp, color = Muted)
    settings.fxManual.toSortedMap().forEach { (cur, r) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(fxRateLine(cur, r, settings.currency), modifier = Modifier.weight(1f), fontSize = 14.sp)
            TextButton(onClick = { save(settings.copy(fxManual = settings.fxManual - cur)) }) { Text("Remove", color = Red) }
        }
    }
    val suggestions = used.filter { it !in settings.fxManual }
    if (suggestions.isNotEmpty()) {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.Center) {
            Text("In your expenses:", fontSize = 12.sp, color = Muted, modifier = Modifier.align(Alignment.CenterVertically))
            suggestions.forEach { c -> TextButton(onClick = { code = c; onStatus(null) }) { Text(c) } }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            code, { code = it.uppercase().take(3); onStatus(null) }, label = { Text("Currency") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters), modifier = Modifier.width(110.dp),
        )
        OutlinedTextField(
            rate, { rate = it; onStatus(null) }, label = { Text("1 ${code.ifBlank { "…" }} in ${settings.currency}") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f),
        )
    }
    OutlinedButton(
        onClick = {
            val r = parseFxRate(rate)
            when {
                code.length != 3 -> onStatus("⚠ Type the 3-letter currency code, like VND")
                code == settings.currency -> onStatus("⚠ $code is your own currency, it needs no rate")
                r == null -> onStatus("⚠ Type the rate as a number above 0, e.g. 0.000054")
                else -> { save(settings.copy(fxManual = settings.fxManual + (code to r))); code = ""; rate = "" }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Add rate") }
    Status(status)
}

/**
 * How long receipt photos stay in the gallery, the daily clean-up and a button to clean up now. Photos are never
 * backed up; expenses and their line items stay when a photo goes.
 */
@Composable
fun PhotoSettings(app: ExpenseApp) {
    val scope = rememberCoroutineScope()
    val settings by app.settings.collectAsStateWithLifecycle()
    val photos by app.photos.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf<String?>(null) }
    val cleanup = rememberCleanup(app) { status = it }
    fun save(s: AppSettings) = scope.launch { status = runCatching { app.saveSettings(s) }.fold({ null }, { "⚠ ${it.message}" }) }

    Text(
        "Scanned receipts are saved in the phone's gallery (Pictures/Expenses, PDFs in Documents/Expenses). They aren't backed up." +
            (photos?.let { " Now: ${photoSpace(it)}." } ?: ""),
        fontSize = 12.sp, color = Muted,
    )
    Text("Keep photos for", fontSize = 14.sp)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(7, 14, 30, 60, 90, 0).forEach { d ->
            androidx.compose.material3.FilterChip(
                selected = settings.photoDays == d, onClick = { save(settings.copy(photoDays = d)) },
                label = { Text(if (d == 0) "Always" else "$d days") },
            )
        }
    }
    if (settings.photoDays > 0) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Clean up automatically", fontSize = 14.sp)
                Text("Once a day, deletes photos older than ${settings.photoDays} days. Kept (📌) photos stay.", fontSize = 12.sp, color = Muted)
            }
            androidx.compose.material3.Switch(checked = settings.autoPhotoCleanup, onCheckedChange = { save(settings.copy(autoPhotoCleanup = it)) })
        }
        OutlinedButton(onClick = cleanup) { Text("Delete photos older than ${settings.photoDays} days now") }
    }
    Text("Expenses, splits and line items already read stay when a photo is deleted.", fontSize = 12.sp, color = Muted)
    Status(status)
}

/** What the category editor shows. [styles] is keyed by lower-case name; [used] counts expenses by lower-case name. */
data class CategoryEditorState(
    val categories: List<String>,
    val styles: Map<String, CategoryStyle> = emptyMap(),
    val used: Map<String, Int> = emptyMap(),
    val status: String? = null,
    /** The row open for its hint, if any. */
    val expanded: String? = null,
    /** The category whose emoji grid is open, if any. */
    val pickerFor: String? = null,
    /** Counts successful adds: the typed name starts over after each one. */
    val adds: Int = 0,
)

class CategoryEditorActions(
    val onAdd: (String) -> Unit = {},
    val onMove: (String, Int) -> Unit = { _, _ -> },
    val onRemove: (String) -> Unit = {},
    val onPickEmoji: (String, String) -> Unit = { _, _ -> },
    val onSaveHint: (String, String) -> Unit = { _, _ -> },
    val onExpand: (String?) -> Unit = {},
    val onOpenPicker: (String?) -> Unit = {},
    /** The user is typing a new name: an old message goes away. */
    val onEdit: () -> Unit = {},
)

/** Add, remove and reorder categories; pick an emoji and write a Gemini hint for each. Expenses keep their category when it's removed from the list. */
@Composable
fun CategoryEditor(app: ExpenseApp) {
    val scope = rememberCoroutineScope()
    val data by app.data.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var pickerFor by remember { mutableStateOf<String?>(null) }
    var adds by remember { mutableIntStateOf(0) }
    val used = remember(data.expenses) { data.expenses.groupingBy { it.category.lowercase() }.eachCount() }

    fun edit(e: CategoryEdit, done: String? = null, then: (List<String>) -> Unit = {}) = scope.launch {
        status = runCatching { app.editCategories(e) }.fold({ then(it); done }, { "⚠ ${it.message}" })
    }
    fun style(name: String, emoji: String?, hint: String?, done: String? = null) = scope.launch {
        status = runCatching { app.styleCategory(name, emoji, hint) }.fold({ done }, { "⚠ ${it.message}" })
    }

    CategoryEditorContent(
        CategoryEditorState(data.categories, data.categoryStyles, used, status, expanded, pickerFor, adds),
        CategoryEditorActions(
            onAdd = { n -> edit(CategoryEdit.Add(n)) { list -> adds++; pickerFor = listedCategory(list, n) } },
            onMove = { c, d -> edit(CategoryEdit.Move(c, d)) },
            onRemove = { c ->
                val n = used[c.lowercase()] ?: 0
                if (expanded == c) expanded = null
                if (pickerFor == c) pickerFor = null
                edit(CategoryEdit.Remove(c), if (n > 0) "$c removed from the list. Its $n expense${if (n == 1) "" else "s"} keep it." else null)
            },
            onPickEmoji = { c, e -> pickerFor = null; style(c, e, null) },
            onSaveHint = { c, h -> style(c, null, h, if (h.isBlank()) "Hint cleared" else "✓ Hint saved") },
            onExpand = { expanded = it },
            onOpenPicker = { pickerFor = it },
            onEdit = { status = null },
        ),
    )
}

/** The category editor without the app behind it, so it can be previewed and tested. */
@Composable
fun CategoryEditorContent(state: CategoryEditorState, actions: CategoryEditorActions) {
    var name by remember(state.adds) { mutableStateOf("") }
    state.categories.forEach { c ->
        val style = state.styles[c.lowercase()] ?: CategoryStyle()
        val n = state.used[c.lowercase()] ?: 0
        val last = c.equals(FALLBACK_CATEGORY, ignoreCase = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { actions.onOpenPicker(c) }, modifier = Modifier.testTag("emoji-$c")) {
                Text(emojiFor(c, state.styles), fontSize = 20.sp)
            }
            Column(Modifier.weight(1f).clickable { actions.onExpand(if (state.expanded == c) null else c) }) {
                Text(c, fontSize = 15.sp)
                if (style.hint.isNotEmpty()) Text("hint: ${style.hint}", fontSize = 11.sp, color = Muted, maxLines = 1)
            }
            if (n > 0) Text("$n", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(end = 4.dp))
            TextButton(enabled = c != state.categories.first(), onClick = { actions.onMove(c, -1) }) { Text("↑") }
            TextButton(enabled = c != state.categories.last(), onClick = { actions.onMove(c, +1) }) { Text("↓") }
            TextButton(enabled = !last, onClick = { actions.onRemove(c) }) { Text("✕", color = if (last) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f) else Red) }
        }
        if (state.expanded == c) {
            var hint by remember(c, style.hint) { mutableStateOf(style.hint) }
            Column(Modifier.padding(start = 12.dp, bottom = 8.dp)) {
                OutlinedTextField(
                    hint, { hint = it.filterNot { ch -> ch.isISOControl() } }, label = { Text("Hint for Gemini (optional)") },
                    placeholder = { Text("e.g. diapers, formula, baby clothes, daycare", fontSize = 13.sp) },
                    supportingText = { Text("${hint.trim().length}/$MAX_CATEGORY_HINT_LENGTH · helps pick this category when reading a receipt", fontSize = 11.sp) },
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("hint-$c"),
                )
                Row {
                    TextButton(onClick = { actions.onSaveHint(c, hint) }) { Text("Save hint") }
                    TextButton(enabled = hint.isNotEmpty() || style.hint.isNotEmpty(), onClick = { hint = ""; actions.onSaveHint(c, "") }) { Text("Clear") }
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(name, { name = it; actions.onEdit() }, label = { Text("New category") }, singleLine = true, modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
        TextButton(enabled = name.isNotBlank(), onClick = { actions.onAdd(name) }) { Text("Add") }
    }
    Status(state.status)
    state.pickerFor?.let { c ->
        EmojiPickerSheet(selected = state.styles[c.lowercase()]?.emoji.orEmpty(), name = c, onPick = { actions.onPickEmoji(c, it) }, onDismiss = { actions.onOpenPicker(null) })
    }
}

/** The grid of emojis a category can show; the first cell clears the pick. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun EmojiGrid(selected: String, name: String, onPick: (String) -> Unit) {
    Column(Modifier.padding(16.dp)) {
        Text("Emoji for $name", fontWeight = FontWeight.Medium, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Cell("Default", selected.isEmpty(), "emoji-default") { onPick("") }
            CATEGORY_EMOJIS.forEach { e -> Cell(e, e == selected, "pick-$e") { onPick(e) } }
        }
    }
}

@Composable
private fun Cell(text: String, on: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.height(44.dp).then(if (text.length > 2 && text[0].isLetter()) Modifier else Modifier.width(44.dp))
            .background(if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick).padding(horizontal = 8.dp).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = if (text.length > 2 && text[0].isLetter()) 13.sp else 22.sp) }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun EmojiPickerSheet(selected: String, name: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) { EmojiGrid(selected, name, onPick) }
    }
}

private val WHEN: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm").withZone(ZoneId.systemDefault())

/**
 * Back up to and restore from Google Drive (daily backup, the 7 newest kept) or a backup file saved on this phone or
 * elsewhere, which replaces everything on this phone after a confirmation (ADR 0034).
 */
@Composable
fun BackupEditor(app: ExpenseApp, firstRun: Boolean = false, onRestored: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(app.driveConnected) }
    var status by remember { mutableStateOf<String?>(null) }
    var last by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var signInNeeded by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf<Pair<String, io.github.buildinprogresstech.expenses.core.BackupSummary>?>(null) }
    var fileStatus by remember { mutableStateOf<String?>(null) }
    var fileSaved by remember { mutableStateOf(false) }
    var pendingFile by remember { mutableStateOf<PickedBackup?>(null) }

    suspend fun refreshLast() {
        val s = withContext(Dispatchers.IO) { app.backups.status() }
        signInNeeded = s.needsSignIn || signInNeeded   // a restore can also find it out; connected() resets it
        last = when {
            s.lastError != null -> "⚠ Last backup failed: ${s.lastError}"
            s.lastOkAt != null -> "Last backup: ${WHEN.format(s.lastOkAt)}"
            else -> "No backup yet."
        }
    }

    fun backUpNow() = app.scope.launch {
        busy = true; status = "Backing up…"
        status = runCatching { withContext(Dispatchers.IO) { app.backups.backUp() } }.fold(
            {
                when (it) {
                    is BackupOutcome.Done -> "✓ Backed up"
                    BackupOutcome.NotSetUp -> "✗ Google Drive isn't connected"
                    BackupOutcome.PhoneEmpty -> "Nothing backed up yet: this phone isn't set up. Restore a backup, or finish setup first."
                }
            },
            { "✗ ${it.message ?: it.javaClass.simpleName}" },
        )
        refreshLast(); busy = false
    }

    /** Signed in (first time or again): remember it, forget the old problem and back up right away. */
    fun connected() {
        app.connectDrive(); connected = true; signInNeeded = false
        app.scope.launch {
            // Signing in worked: an old "sign in again" mustn't come back if this backup fails for another reason.
            withContext(Dispatchers.IO) { runCatching { app.backups.clearSignInNeeded() } }
            backUpNow()
        }
    }

    val cancelled = "✗ Google sign-in was cancelled."
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        busy = false
        if (result.resultCode != android.app.Activity.RESULT_OK) { status = cancelled; return@rememberLauncherForActivityResult }
        runCatching { app.driveTokens.fromIntent(result.data) }
            .onSuccess { if (app.driveTokens.granted(it)) connected() else status = "✗ Google Drive access wasn't granted. Tick the Drive permission and try again." }
            .onFailure {
                status = if ((it as? com.google.android.gms.common.api.ApiException)?.statusCode == com.google.android.gms.common.api.CommonStatusCodes.CANCELED) cancelled
                else "✗ Not connected (${it.message ?: "cancelled"})"
            }
    }

    /** Asks Google for the Drive permission: a consent screen when needed, otherwise connected at once. */
    fun signIn() {
        busy = true; status = "Opening Google sign-in…"
        scope.launch {
            runCatching { app.awaitRevoke(); app.driveTokens.forgetToken(); app.driveTokens.authorize() }.fold(
                { r ->
                    val pending = r.pendingIntent
                    if (r.hasResolution() && pending != null) { status = null; consent.launch(IntentSenderRequest.Builder(pending.intentSender).build()) }
                    else if (app.driveTokens.granted(r)) connected()
                    else status = "✗ Google Drive access wasn't granted. Tick the Drive permission and try again."
                },
                { status = "✗ ${it.message ?: "Couldn't start Google sign-in"}" },
            )
            busy = false
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gzip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        app.scope.launch {
            busy = true; fileSaved = false; fileStatus = "Saving…"
            val result = runCatching { app.saveBackupFile(uri) }
            result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) { busy = false; fileStatus = null; throw it } }
            fileStatus = result.fold(
                { (name, s) -> fileSaved = true; "✓ Saved $name (${s.expenses} expenses)" },
                { if (it.message == BackupRunner.NOTHING_TO_SAVE) it.message!! else "✗ Couldn't save the file: ${it.message ?: it.javaClass.simpleName}" },
            )
            busy = false
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        app.scope.launch {
            busy = true; fileStatus = "Reading the file…"; fileSaved = false
            val result = runCatching { app.readBackupFile(uri) }
            result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) { busy = false; fileStatus = null; throw it } }
            result.fold(
                { fileStatus = null; restore = null; pendingFile = it },
                { fileStatus = "✗ ${it.message ?: it.javaClass.simpleName}. Nothing was changed." },
            )
            busy = false
        }
    }

    androidx.compose.runtime.LaunchedEffect(connected) { if (connected) refreshLast() }

    BackupEditorContent(
        BackupUi(
            connected, status, last, busy, signInNeeded,
            restore = restore?.second ?: pendingFile?.summary,
            firstRun = firstRun,
            fileStatus = fileStatus,
            fileSaved = fileSaved,
            restoreFile = pendingFile?.name,
        ),
        BackupActions(
            onConnect = { signIn() },
            onReconnect = { signIn() },
            onBackUp = { backUpNow() },
            onRestore = {
                busy = true; status = "Looking for a backup…"
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { app.backups.newest() } }.fold(
                        { n -> if (n == null) status = "No backup found in Google Drive yet." else { status = null; pendingFile = null; restore = n } },
                        { if (it.needsSignIn) signInNeeded = true; status = "✗ ${it.message ?: it.javaClass.simpleName}" },
                    )
                    busy = false
                }
            },
            onDisconnect = {
                val revoked = app.disconnectDrive()
                connected = false; status = "Disconnected. Existing backups stay in your Drive."; last = null; busy = true
                scope.launch {
                    if (!revoked.await()) status = "Disconnected here, but Google may still list this app: remove it under Third-party access in your Google account."
                    busy = false
                }
            },
            onSaveFile = { saveLauncher.launch(backupSaveName(LocalDate.now())) },
            onRestoreFile = { openLauncher.launch(arrayOf("*/*")) },
            onReplace = {
                val p = pendingFile
                if (p != null) {
                    pendingFile = null; busy = true; fileStatus = "Restoring…"
                    app.scope.launch {
                        fileStatus = runCatching { app.restoreBackupFile(p.backup, keepSetup = firstRun) }.fold(
                            { if (firstRun) onRestored(); "✓ Restored ${it.expenses} expenses from ${p.name}" },
                            { "✗ ${it.message ?: it.javaClass.simpleName}. Nothing was changed." },
                        )
                        busy = false
                    }
                } else {
                    val name = restore?.first
                    if (name != null) {
                        restore = null; busy = true; status = "Restoring…"
                        app.scope.launch {
                            status = runCatching { app.restoreBackup(name, keepSetup = firstRun) }.fold(
                                { if (firstRun) onRestored(); "✓ Restored ${it.expenses} expenses" },
                                { if (it.needsSignIn) signInNeeded = true; "✗ ${it.message ?: it.javaClass.simpleName}. Nothing was changed." },
                            )
                            refreshLast(); busy = false
                        }
                    }
                }
            },
            onCancelRestore = { restore = null; pendingFile = null },
        ),
    )
}

/** What the Backups sections show. [restore] is the backup waiting for the user's yes or no; [restoreFile] names a picked file. */
data class BackupUi(
    val connected: Boolean,
    val status: String? = null,
    val last: String? = null,
    val busy: Boolean = false,
    val signInNeeded: Boolean = false,
    val restore: io.github.buildinprogresstech.expenses.core.BackupSummary? = null,
    val firstRun: Boolean = false,
    val fileStatus: String? = null,
    val fileSaved: Boolean = false,
    val restoreFile: String? = null,
)

class BackupActions(
    val onConnect: () -> Unit = {},
    val onReconnect: () -> Unit = {},
    val onBackUp: () -> Unit = {},
    val onRestore: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onSaveFile: () -> Unit = {},
    val onRestoreFile: () -> Unit = {},
    val onReplace: () -> Unit = {},
    val onCancelRestore: () -> Unit = {},
)

@Composable
fun BackupEditorContent(ui: BackupUi, on: BackupActions) {
    if (!ui.firstRun) {
        Section("Google Drive") {
            DriveBackupContent(ui, on)
            Status(ui.status)
        }
        Section("Backup file") {
            Text("Save your expenses, budgets and categories as one file, to keep where you like or move to another phone. Receipt photos and your Gemini key aren't in it.", fontSize = 13.sp, color = Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !ui.busy, colors = ButtonDefaults.buttonColors(containerColor = Indigo), onClick = on.onSaveFile, modifier = Modifier.testTag("backup-save-file")) { Text("Save to a file…") }
                OutlinedButton(enabled = !ui.busy, onClick = on.onRestoreFile, modifier = Modifier.testTag("backup-restore-file")) { Text("Restore from a file…") }
            }
            Status(ui.fileStatus)
            if (ui.fileSaved) Text("This file isn't encrypted: keep it somewhere private.", fontSize = 12.sp, color = Muted)
        }
    } else {
        DriveBackupContent(ui, on)
        Status(ui.status)
        OutlinedButton(enabled = !ui.busy, onClick = on.onRestoreFile, modifier = Modifier.testTag("backup-restore-file")) { Text("Restore from a file…") }
        Status(ui.fileStatus)
    }

    ui.restore?.let { s ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = on.onCancelRestore,
            title = { Text(if (ui.restoreFile != null) "Restore this file?" else "Restore this backup?") },
            text = {
                Text(
                    (if (ui.restoreFile != null) "${ui.restoreFile}\n" else "") +
                        "Made ${WHEN.format(s.createdAt)}: ${s.expenses} expenses" +
                        (if (s.oldest != null && s.newest != null) ", ${s.oldest} to ${s.newest}" else "") +
                        ".\n\nThis replaces everything on this phone (expenses, budgets, categories and settings in the backup).",
                )
            },
            confirmButton = { TextButton(onClick = on.onReplace) { Text("Replace", color = Red) } },
            dismissButton = { TextButton(onClick = on.onCancelRestore) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DriveBackupContent(ui: BackupUi, on: BackupActions) {
    if (!ui.connected) {
        Text("Keeps a daily copy of your expenses, budgets and categories in a folder of your Google Drive. The app can only see that folder. Receipt photos aren't backed up.", fontSize = 13.sp, color = Muted)
        Button(enabled = !ui.busy, colors = ButtonDefaults.buttonColors(containerColor = Indigo), onClick = on.onConnect) { Text("Connect Google Drive") }
    } else {
        Text("Connected. A backup is made daily on Wi-Fi or mobile data; the 7 newest are kept.", fontSize = 13.sp, color = Muted)
        if (ui.signInNeeded) {
            Text("⚠ Google needs you to sign in again before backups can continue.", fontSize = 13.sp, color = Red)
            Button(enabled = !ui.busy, colors = ButtonDefaults.buttonColors(containerColor = Indigo), onClick = on.onReconnect) { Text("Reconnect") }
        } else ui.last?.let { Status(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !ui.busy, colors = ButtonDefaults.buttonColors(containerColor = Indigo), onClick = on.onBackUp) { Text("Back up now") }
            OutlinedButton(enabled = !ui.busy, onClick = on.onRestore) { Text("Restore…") }
        }
        TextButton(enabled = !ui.busy, onClick = on.onDisconnect) { Text("Disconnect", color = Red) }
    }
}
