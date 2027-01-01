package io.github.buildinprogresstech.expenses

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.buildinprogresstech.expenses.core.bareAuthority
import io.github.buildinprogresstech.expenses.core.isShareableSource
import java.io.File
import java.time.OffsetDateTime
import java.time.YearMonth

class MainActivity : ComponentActivity() {
    /** The theme changed (the phone's, or the Appearance setting): Compose recomposes in place; the bars need their icons flipped. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as ExpenseApp
        setContent {
            val styles by remember { app.data.map { it.categoryStyles }.distinctUntilChanged() }.collectAsStateWithLifecycle(emptyMap())
            ExpenseTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalCategoryStyles provides styles) {
                    // Expose testTags as Android resource ids so Maestro can address tagged fields by id.
                    Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                        AppRoot(app)
                    }
                }
            }
        }
    }
}

/** Copies a picked/shared photo or PDF and queues it. Returns a message for the user. */
suspend fun importUri(context: Context, app: ExpenseApp, uri: Uri): String = withContext(Dispatchers.IO) {
    runCatching {
        // Only content from other apps: a file:// or this app's own provider would let a share read the app's private files.
        // The owner lookup only matters for this app's own providers (always visible to it); another app's may come back null.
        val owner = bareAuthority(uri.authority)?.let { context.packageManager.resolveContentProvider(it, 0)?.packageName }
        if (!isShareableSource(uri.scheme, uri.authority, owner, context.packageName)) return@runCatching "Only photos and PDFs can be added"
        val type = context.contentResolver.getType(uri) ?: return@runCatching "Only photos and PDFs can be added"
        val pdf = type == "application/pdf"
        if (!pdf && !type.startsWith("image/")) return@runCatching "Only photos and PDFs can be added"
        val tmp = File(context.cacheDir, "import-${System.currentTimeMillis()}." + if (pdf) "pdf" else "jpg")
        context.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        if (pdf && tmp.length() > 15L * 1024 * 1024) { tmp.delete(); return@runCatching "That PDF is over 15 MB" }
        try {
            app.queueReceipt(tmp, if (pdf) "application/pdf" else "image/jpeg", OffsetDateTime.now().toString())
        } finally { tmp.delete() }
        if (pdf) "PDF receipt added, reading it" else "Receipt added, reading it"
    }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; "Couldn't add it: ${it.message}" }
}

private sealed interface Screen {
    data object Tabs : Screen
    data object Camera : Screen
    data class All(val month: YearMonth?, val category: String?) : Screen
    data class Receipt(val expense: Expense) : Screen
    data object Settings : Screen
    data class SettingsDetail(val page: SettingsPage) : Screen
    data object Receipts : Screen
    data class GalleryFile(val file: ReceiptFile) : Screen
}

/** Home and Planner tabs at the root, with ＋ Add opening the Add sheet (ADR 0032); the camera, lists, receipts and Settings open on top, and Back returns to where you came from. */
@Composable
fun AppRoot(app: ExpenseApp) {
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Tabs)) }
    var detail by remember { mutableStateOf<Expense?>(null) }
    // The editor's row and whether it's adding are saved with the screen (the row by its File ID), so the editor and its
    // typed form come back after the activity is recreated or the app is killed in the background.
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingRow by remember { mutableStateOf<Expense?>(null) }
    var splitting by remember { mutableStateOf<Expense?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    val tabStates = rememberSaveableStateHolder()
    var addOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { toast = importUri(context, app, uri) }
    }
    val data by app.data.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val setUp by app.setUp.collectAsStateWithLifecycle()
    when (setUp) {
        null -> return            // still asking the database
        false -> { SetupScreen(app); return }
        true -> {}
    }
    fun push(s: Screen) { stack = stack + s }
    fun pop() { if (stack.size > 1) stack = stack.dropLast(1) }
    BackHandler(enabled = stack.size > 1 || tab == MainTab.PLANNER) { if (stack.size > 1) pop() else tab = MainTab.HOME }

    val openExpense: (Expense) -> Unit = { detail = it }
    when (val screen = stack.last()) {
        Screen.Tabs -> MainTabsContent(
            tab,
            { tab = it },
            { addOpen = true },
            tabStates,
            home = {
                DashboardScreen(
                    app,
                    onOpenList = { m, c -> push(Screen.All(m, c)) },
                    onOpenExpense = openExpense,
                    onSettings = { push(Screen.Settings) },
                    onReceipts = { push(Screen.Receipts) },
                    onBudgetPlan = { tab = MainTab.PLANNER },
                    onSetRates = { push(Screen.SettingsDetail(SettingsPage.CURRENCY)) },
                )
            },
            planner = { BudgetPlanScreen(app) },
        )
        Screen.Camera -> CaptureScreen(app, onBack = { pop() })
        is Screen.All -> ExpenseListScreen(app, screen.month, screen.category, onBack = { pop() }, onOpenExpense = openExpense)
        is Screen.Receipt -> ReceiptScreen(app, screen.expense, onBack = { pop() })
        Screen.Settings -> SettingsScreen(app, onBack = { pop() }, onOpen = { push(Screen.SettingsDetail(it)) })
        is Screen.SettingsDetail -> SettingsPageScreen(app, screen.page, onBack = { pop() })
        Screen.Receipts -> ReceiptsScreen(app, onBack = { pop() }, onOpenFile = { push(Screen.GalleryFile(it)) })
        is Screen.GalleryFile -> GalleryFileScreen(app, screen.file, onBack = { pop() }, onOpenExpense = openExpense)
    }

    if (addOpen) {
        AddSheet(
            onScan = { addOpen = false; push(Screen.Camera) },
            onPick = { addOpen = false; pickFile.launch(arrayOf("image/*", "application/pdf")) },
            onType = { addOpen = false; adding = true },
            onDismiss = { addOpen = false },
        )
    }
    detail?.let { e ->
        // Show the latest version of the row (after an edit the history is reloaded).
        val cur = data.expenses.firstOrNull { e.fileId.isNotBlank() && it.fileId == e.fileId } ?: e
        ExpenseDetailSheet(
            cur,
            home = settings.currency,
            onViewReceipt = { detail = null; push(Screen.Receipt(cur)) },
            onEdit = { detail = null; editingRow = cur; editingId = cur.fileId },
            onSplit = { detail = null; splitting = cur },
            onDismiss = { detail = null },
        )
    }
    splitting?.let { e ->
        ItemsSplitDialog(app, e) { msg ->
            splitting = null
            if (msg != null) toast = msg
        }
    }
    // After a restore only the ID is left; find the row again once the data is loaded, then keep it (a delete removes it).
    val editing = editingRow ?: editingId?.let { id -> data.expenses.firstOrNull { it.fileId == id } }
    SideEffect { if (editingRow == null && editing != null) editingRow = editing }
    if (adding || editing != null) {
        EditExpenseDialog(app, editing, onDone = { msg ->
            adding = false
            editingId = null
            editingRow = null
            if (msg != null) toast = msg
        })
    }
    toast?.let { msg ->
        AlertDialog(onDismissRequest = { toast = null }, confirmButton = { TextButton(onClick = { toast = null }) { Text("OK") } }, text = { Text(msg) })
    }
}

@Composable
fun CaptureScreen(app: ExpenseApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val queue by app.queueState.collectAsStateWithLifecycle()

    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var cameraOk by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cameraOk = it }
    LaunchedEffect(Unit) { if (!cameraOk) permission.launch(Manifest.permission.CAMERA) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { message = importUri(context, app, uri) }
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { message = importUri(context, app, uri) }
    }

    val controller = remember {
        LifecycleCameraController(context).apply { setEnabledUseCases(CameraController.IMAGE_CAPTURE) }
    }
    LaunchedEffect(cameraOk) { if (cameraOk) controller.bindToLifecycle(lifecycleOwner) }

    fun capture() {
        busy = true
        val tmp = File(context.cacheDir, "capture-${System.currentTimeMillis()}.jpg")
        val takenAt = OffsetDateTime.now().toString()
        controller.takePicture(
            ImageCapture.OutputFileOptions.Builder(tmp).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    scope.launch {
                        val saved = runCatching { app.queueReceipt(tmp, "image/jpeg", takenAt) }
                        withContext(Dispatchers.IO) { tmp.delete() }
                        busy = false
                        message = saved.fold({ "Receipt saved, reading it" }, { "Couldn't save the photo: ${it.message}" })
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    busy = false
                    tmp.delete()
                    message = "Camera error: ${exception.message}"
                }
            },
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (cameraOk) {
            AndroidView(
                factory = { PreviewView(it).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; this.controller = controller } },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text("Camera permission is needed to photograph receipts. You can still pick a photo or PDF below.",
                color = Color.White, modifier = Modifier.align(Alignment.Center).padding(32.dp))
        }

        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(onClick = onBack, shape = CircleShape, color = Color.White.copy(alpha = 0.93f)) {
                    Text("←", modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp), fontSize = 20.sp)
                }
                Spacer(Modifier.width(8.dp))
                Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.93f)) {
                    Text("Fit the whole receipt in the frame", modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp), fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            StatusPill(queue, onRetry = { ReadWorker.enqueue(context) })
        }

        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.padding(horizontal = 16.dp)) { RecentScans(app, max = 3, dark = true) }
            Spacer(Modifier.height(12.dp))
            message?.let { text ->
                Text(text, color = Color.White, modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp))
                LaunchedEffect(text) { delay(2500); message = null }
                Spacer(Modifier.height(12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                RoundButton("🖼", "Photo") { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                Spacer(Modifier.width(28.dp))
                Box(
                    Modifier.size(84.dp).clip(CircleShape)
                        .background(Color.White.copy(alpha = if (cameraOk && !busy) 1f else 0.4f))
                        .border(5.dp, Indigo, CircleShape)
                        .clickable(enabled = cameraOk && !busy) { capture() },
                )
                Spacer(Modifier.width(28.dp))
                RoundButton("📄", "PDF") { pickPdf.launch(arrayOf("application/pdf")) }
            }
        }
    }
}

@Composable
private fun RoundButton(icon: String, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick = onClick, shape = CircleShape, color = Color.White.copy(alpha = 0.93f), modifier = Modifier.size(56.dp)) {
            Box(contentAlignment = Alignment.Center) { Text(icon, fontSize = 22.sp) }
        }
        Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
