package io.github.buildinprogresstech.expenses

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.OffsetDateTime
import java.time.YearMonth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as ExpenseApp
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            // Material's defaults tint surfaces purple; keep them neutral grey with indigo accents.
            val bg = Color(0xFFF5F6F9)
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Indigo,
                    primaryContainer = Color(0xFFC5CAE9),
                    onPrimaryContainer = Color(0xFF1A237E),
                    secondaryContainer = Color(0xFFDDE1F3),
                    onSecondaryContainer = Color(0xFF1A237E),
                    background = bg,
                    surface = bg,
                    surfaceVariant = Color(0xFFE8EAF0),
                    surfaceContainerLowest = Color.White,
                    surfaceContainerLow = Color(0xFFF9F9FB),
                    surfaceContainer = Color(0xFFF1F2F6),
                    surfaceContainerHigh = Color(0xFFEBECF1),
                    surfaceContainerHighest = Color(0xFFE5E7EC),
                ),
            ) {
                AppRoot(app)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** A photo or PDF shared from another app goes straight into the queue to be read. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: return
        val app = application as ExpenseApp
        lifecycleScope.launch {
            val r = importUri(this@MainActivity, app, uri)
            Toast.makeText(this@MainActivity, r, Toast.LENGTH_LONG).show()
        }
    }
}

/** Copies a picked/shared photo or PDF and queues it. Returns a message for the user. */
suspend fun importUri(context: Context, app: ExpenseApp, uri: Uri): String = withContext(Dispatchers.IO) {
    runCatching {
        val type = context.contentResolver.getType(uri) ?: "image/jpeg"
        val pdf = type == "application/pdf"
        if (!pdf && !type.startsWith("image/")) return@runCatching "Only photos and PDFs can be added"
        val tmp = File(context.cacheDir, "import-${System.currentTimeMillis()}." + if (pdf) "pdf" else "jpg")
        context.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        if (pdf && tmp.length() > 15L * 1024 * 1024) { tmp.delete(); return@runCatching "That PDF is over 15 MB" }
        try {
            app.queueReceipt(tmp, if (pdf) "application/pdf" else "image/jpeg", OffsetDateTime.now().toString())
        } finally { tmp.delete() }
        if (pdf) "PDF receipt added, reading it" else "Receipt added, reading it"
    }.getOrElse { "Couldn't add it: ${it.message}" }
}

private sealed interface Screen {
    data object Dashboard : Screen
    data object Camera : Screen
    data class All(val month: YearMonth?, val category: String?) : Screen
    data class Receipt(val expense: Expense) : Screen
}

/** Dashboard first; the camera, the list and receipts open from it, and Back returns to where you came from. */
@Composable
fun AppRoot(app: ExpenseApp) {
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Dashboard)) }
    var showSettings by remember { mutableStateOf(app.geminiKey.get() == null) }
    var detail by remember { mutableStateOf<Expense?>(null) }
    var editing by remember { mutableStateOf<Expense?>(null) }
    var splitting by remember { mutableStateOf<Expense?>(null) }
    var adding by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    val data by app.data.collectAsStateWithLifecycle()
    fun push(s: Screen) { stack = stack + s }
    fun pop() { if (stack.size > 1) stack = stack.dropLast(1) }
    BackHandler(enabled = stack.size > 1) { pop() }

    val openExpense: (Expense) -> Unit = { detail = it }
    when (val screen = stack.last()) {
        Screen.Dashboard -> DashboardScreen(
            app,
            onScan = { push(Screen.Camera) },
            onAdd = { adding = true },
            onOpenList = { m, c -> push(Screen.All(m, c)) },
            onOpenExpense = openExpense,
            onSettings = { showSettings = true },
        )
        Screen.Camera -> CaptureScreen(app, onBack = { pop() })
        is Screen.All -> ExpenseListScreen(app, screen.month, screen.category, onBack = { pop() }, onOpenExpense = openExpense)
        is Screen.Receipt -> ReceiptScreen(app, screen.expense, onBack = { pop() })
    }

    detail?.let { e ->
        // Show the latest version of the row (after an edit the history is reloaded).
        val cur = data.expenses.firstOrNull { e.fileId.isNotBlank() && it.fileId == e.fileId } ?: e
        ExpenseDetailSheet(
            cur,
            onViewReceipt = { detail = null; push(Screen.Receipt(cur)) },
            onEdit = { detail = null; editing = cur },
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
    if (adding || editing != null) {
        EditExpenseDialog(app, editing) { msg ->
            adding = false
            editing = null
            if (msg != null) toast = msg
        }
    }
    toast?.let { msg ->
        AlertDialog(onDismissRequest = { toast = null }, confirmButton = { TextButton(onClick = { toast = null }) { Text("OK") } }, text = { Text(msg) })
    }
    if (showSettings) SettingsDialog(app, onDone = { showSettings = false })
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

@Composable
fun SettingsDialog(app: ExpenseApp, onDone: () -> Unit) {
    val start = remember { app.config.load() }
    var gemini by remember { mutableStateOf(app.geminiKey.get().orEmpty()) }
    var url by remember { mutableStateOf(start.serverUrl) }
    var key by remember { mutableStateOf(start.apiKey) }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun save() {
        app.geminiKey.set(gemini)
        app.config.update { it.copy(serverUrl = url.trim(), apiKey = key.trim()) }
    }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(gemini, { gemini = it }, label = { Text("Gemini API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                Text(
                    if (gemini.isBlank()) "Receipts are read with your own key. Create one for free at aistudio.google.com/apikey."
                    else "Key set (${gemini.trim().length} characters), kept encrypted on this phone.",
                    fontSize = 13.sp, color = Color.Gray,
                )
                Text("Old n8n backend (only to import its history)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                OutlinedTextField(url, { url = it }, label = { Text("n8n address") }, singleLine = true)
                OutlinedTextField(key, { key = it }, label = { Text("n8n app key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                status?.let { Text(it, fontSize = 14.sp) }
            }
        },
        confirmButton = { TextButton(onClick = { save(); ReadWorker.enqueue(app); onDone() }) { Text("Save") } },
        dismissButton = {
            TextButton(enabled = !testing, onClick = {
                save()
                testing = true
                status = "Testing…"
                scope.launch {
                    val lines = mutableListOf<String>()
                    withContext(Dispatchers.IO) {
                        if (gemini.isNotBlank()) {
                            lines += runCatching { app.gemini.check(gemini) }
                                .fold({ f -> if (f == null) "✓ Gemini key works" else "✗ ${f.message}" }, { "✗ Gemini: ${it.message}" })
                        }
                        if (url.isNotBlank() && key.isNotBlank()) {
                            lines += runCatching { if (app.expenses.isImported()) { app.api.data(); 0 } else app.importLegacy() }
                                .fold({ "✓ n8n connected" + if (it > 0) ": imported $it expenses" else "" }, { "✗ n8n: ${it.message}" })
                        }
                    }
                    status = lines.ifEmpty { listOf("Nothing to test yet") }.joinToString("\n")
                    testing = false
                    ReadWorker.enqueue(app)
                }
            }) { Text("Test") }
        },
    )
}
