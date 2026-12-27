package io.github.buildinprogresstech.expenses

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import io.github.buildinprogresstech.expenses.core.newReceiptCount
import io.github.buildinprogresstech.expenses.core.newestSavedAt
import io.github.buildinprogresstech.expenses.core.pickedFolderFor
import io.github.buildinprogresstech.expenses.core.receiptGroupKey
import io.github.buildinprogresstech.expenses.core.folderLabel
import io.github.buildinprogresstech.expenses.core.folderCovers
import io.github.buildinprogresstech.expenses.core.FolderGrant
import androidx.compose.runtime.saveable.rememberSaveable
import android.provider.DocumentsContract
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.buildinprogresstech.expenses.core.CLEANUP_WARNING_DAYS
import io.github.buildinprogresstech.expenses.core.daysUntilCleanup
import io.github.buildinprogresstech.expenses.core.linkReceipts
import io.github.buildinprogresstech.expenses.core.photosToClean
import io.github.buildinprogresstech.expenses.core.receiptStemOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MonthChip = DateTimeFormatter.ofPattern("MMM yyyy", Locale.CANADA)
private val TileDate = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.CANADA)

/** A gallery file with the expense it belongs to (null = not linked) and the day it's dated by. */
/** One tile per receipt name (a v0.8.0 Restored/ copy and its original are one tile, the original shown). [cleanSavedAt]: the newest copy's clean-up clock. */
private data class Tile(val file: ReceiptFile, val expense: Expense?, val day: java.time.LocalDate, val month: YearMonth, val label: String, val cleanSavedAt: Instant)

/**
 * Every receipt photo and PDF in the gallery folders, newest first: tap to view, long-press to select several and
 * keep them from the clean-up or delete them.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReceiptsScreen(app: ExpenseApp, onBack: () -> Unit, onOpenFile: (ReceiptFile) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos by app.photos.collectAsStateWithLifecycle()
    val data by app.data.collectAsStateWithLifecycle()
    val kept by app.kept.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    var onlyUnlinked by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf<YearMonth?>(null) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { app.refreshPhotos() }

    val zone = ZoneId.systemDefault()
    val tiles = remember(photos, data) {
        val files = photos.orEmpty()
        val links = linkReceipts(files.map { it.name }, data.expenses.map { it.toCore() })
        val newest = newestSavedAt(files.map { it.info() })
        files.groupBy { receiptGroupKey(it.name, it.uri.toString()) }.values.map { copies ->
            val f = copies.firstOrNull { !it.restoredCopy } ?: copies.first()
            val coreE = links[f.name]
            val e = coreE?.let { c -> data.expenses.firstOrNull { it.fileId == c.fileId } }
            val day = e?.date ?: f.takenAt.atZone(zone).toLocalDate()   // the file's own date, not the clean-up clock
            Tile(f, e, day, YearMonth.from(day), TileDate.format(day), newest.getValue(f.name))
        }.sortedWith(compareByDescending<Tile> { it.day }.thenByDescending { it.file.takenAt })
    }
    val months = remember(tiles) { tiles.map { it.month }.distinct().sortedDescending() }
    val shown = tiles.filter { (!onlyUnlinked || it.expense == null) && (month == null || it.month == month) }
    val chosen = tiles.filter { it.file.name in selected }
    val chosenFiles = photos.orEmpty().count { it.name in selected }   // real files: a name can be on the phone twice

    val confirmDeleteRequest = rememberSystemDelete(app) { ok -> message = if (ok) "Deleted" else "Not deleted" }
    val cleanup = rememberCleanup(app) { message = it }
    val findOlder = rememberFindOlder(app) { message = it }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { TextButton(onClick = { if (selected.isNotEmpty()) selected = emptySet() else onBack() }) { Text(if (selected.isNotEmpty()) "✕" else "←", fontSize = 20.sp) } },
                title = {
                    if (selected.isNotEmpty()) Text("${selected.size} selected", fontWeight = FontWeight.Bold)
                    else Column {
                        Text("Receipts", fontWeight = FontWeight.Bold)
                        val all = photos.orEmpty()
                        Text(if (photos == null) "Looking…" else photoSpace(all), fontSize = 12.sp, color = Muted)
                    }
                },
                actions = {
                    if (selected.isNotEmpty()) {
                        val stems = chosen.mapNotNull { receiptStemOf(it.file.name) }
                        val allKept = stems.isNotEmpty() && stems.all { it in kept }
                        if (stems.isNotEmpty()) TextButton(onClick = {
                            scope.launch { app.keepPhotos(stems, !allKept); selected = emptySet(); message = if (allKept) "No longer kept" else "Kept from the clean-up" }
                        }) { Text(if (allKept) "Unkeep" else "📌 Keep") }
                        TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = Red) }
                    } else {
                        TextButton(onClick = cleanup) { Text("Clean up") }
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = !onlyUnlinked, onClick = { onlyUnlinked = false }, label = { Text("All") }) }
                item { FilterChip(selected = onlyUnlinked, onClick = { onlyUnlinked = true }, label = { Text("Not linked") }) }
                item { FilterChip(selected = month == null, onClick = { month = null }, label = { Text("All months") }) }
                items(months) { m -> FilterChip(selected = month == m, onClick = { month = if (month == m) null else m }, label = { Text(MonthChip.format(m)) }) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Saved before a reinstall or on another phone?", fontSize = 12.sp, color = Muted, modifier = Modifier.weight(1f))
                TextButton(onClick = findOlder) { Text("Find older receipts", fontSize = 13.sp) }
            }
            message?.let {
                Text(it, fontSize = 13.sp, color = Indigo, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                LaunchedEffect(it) { kotlinx.coroutines.delay(3000); message = null }
            }
            if (photos != null && shown.isEmpty()) {
                Text(
                    if (tiles.isEmpty()) "No receipts in the gallery yet. Scanned receipts are saved in Pictures/Expenses, PDFs in Documents/Expenses." +
                        " Receipts saved before a reinstall show up after \"Find older receipts\"."
                    else "Nothing matches these filters.",
                    color = Muted, modifier = Modifier.padding(24.dp),
                )
            }
            val now = Instant.now()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(108.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(shown, key = { it.file.uri.toString() }) { t ->
                    val stem = receiptStemOf(t.file.name)
                    val left = daysUntilCleanup(t.file.name, t.cleanSavedAt, now, settings.photoDays, kept)
                    ReceiptTile(
                        t, home = settings.currency, isKept = stem != null && stem in kept, daysLeft = left?.takeIf { it <= CLEANUP_WARNING_DAYS },
                        isSelected = t.file.name in selected,
                        modifier = Modifier.combinedClickable(
                            onClick = {
                                if (selected.isEmpty()) onOpenFile(t.file)
                                else selected = if (t.file.name in selected) selected - t.file.name else selected + t.file.name
                            },
                            onLongClick = { selected = selected + t.file.name },
                        ),
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete $chosenFiles file${if (chosenFiles == 1) "" else "s"}?") },
            text = { Text("They're removed from the phone's gallery. Expenses, splits and line items already read stay.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        val files = chosen.map { it.file }
                        val out = app.deletePhotos(files)
                        selected = emptySet()
                        val deleted = chosenFiles - out.failed - out.needsConfirm.size
                        message = when {
                            out.failed > 0 -> (if (deleted > 0) "Deleted $deleted, " else "") + "${out.failed} couldn't be deleted"
                            out.needsConfirm.isEmpty() -> "Deleted $chosenFiles"
                            else -> null
                        }
                        if (out.needsConfirm.isNotEmpty()) confirmDeleteRequest(out.needsConfirm)
                    }
                }) { Text("Delete", color = Red) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ReceiptTile(t: Tile, home: String, isKept: Boolean, daysLeft: Long?, isSelected: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(null, t.file.uri) { value = thumbnail(context, t.file, 320) }
    Box(
        Modifier.aspectRatio(0.75f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .then(if (isSelected) Modifier.border(3.dp, Indigo, RoundedCornerShape(10.dp)) else Modifier)
            .then(modifier),
    ) {
        thumb?.let { Image(it.asImageBitmap(), contentDescription = t.file.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            ?: Text(if (t.file.pdf) "📄" else "🧾", fontSize = 30.sp, modifier = Modifier.align(Alignment.Center))
        Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (t.file.pdf) Badge("PDF", Color.Black.copy(alpha = 0.6f))
            if (isKept) Badge("📌", Color.White.copy(alpha = 0.9f), Color.Black)
            else if (daysLeft != null) Badge(if (daysLeft == 0L) "due" else "${daysLeft}d left", Amber)
        }
        if (isSelected) Badge("✓", Indigo, modifier = Modifier.align(Alignment.TopStart).padding(4.dp))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 4.dp)) {
            Text(
                t.expense?.let { "${it.merchant} · ${it.amountText(home)}" } ?: "Not linked",
                color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(t.label, color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp, maxLines = 1)
        }
    }
}

@Composable
private fun Badge(text: String, bg: Color, fg: Color = Color.White, modifier: Modifier = Modifier) {
    Text(text, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.background(bg, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
}

/** One gallery file full screen: open its expense (or read it now when it has none), share, keep or delete it. */
@Composable
fun GalleryFileScreen(app: ExpenseApp, file: ReceiptFile, onBack: () -> Unit, onOpenExpense: (Expense) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by app.data.collectAsStateWithLifecycle()
    val kept by app.kept.collectAsStateWithLifecycle()
    val expense = remember(data, file) {
        linkReceipts(listOf(file.name), data.expenses.map { it.toCore() })[file.name]?.let { c -> data.expenses.firstOrNull { it.fileId == c.fileId } }
    }
    val stem = receiptStemOf(file.name)
    var confirm by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val systemDelete = rememberSystemDelete(app) { ok -> if (ok) onBack() }

    ReceiptViewer(
        key = file.uri,
        title = expense?.let { "${it.merchant} · ${it.amountText(app.settings.value.currency)}" } ?: "Not linked to an expense",
        subtitle = note ?: expense?.date?.toString() ?: file.name,
        missing = "This file can't be opened any more.",
        load = { app.localCopy(file) },
        onBack = onBack,
    ) {
        if (expense != null) ActionButton("Open expense") { onOpenExpense(expense) }
        else ActionButton("Read it now") {
            scope.launch {
                val r = importUri(context, app, file.uri)
                note = "$r. This file stays; the receipt gets its own copy."
            }
        }
        ActionButton("Share") {
            val send = Intent(Intent.ACTION_SEND).setType(file.mime).putExtra(Intent.EXTRA_STREAM, file.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, "Share receipt"))
        }
        if (stem != null) {
            val isKept = stem in kept
            ActionButton(if (isKept) "Unkeep" else "📌 Keep") {
                scope.launch { app.keepPhotos(listOf(stem), !isKept); note = if (isKept) "No longer kept from the clean-up" else "Kept from the clean-up" }
            }
        }
        ActionButton("Delete", Color(0xFFFF8A80)) { confirm = true }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete this file?") },
            text = { Text(if (expense != null) "The expense, its split and any line items already read stay." else "It's removed from the phone's gallery.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch {
                        val out = app.deletePhotos(listOf(file))
                        when {
                            out.failed > 0 -> note = "Couldn't delete this file"
                            out.needsConfirm.isNotEmpty() -> systemDelete(out.needsConfirm)
                            else -> onBack()
                        }
                    }
                }) { Text("Delete", color = Red) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ActionButton(label: String, color: Color = Color.White, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(label, color = color, fontSize = 14.sp) }
}

/**
 * Deletes files the app doesn't own (saved before a reinstall) through Android's own confirmation dialog.
 * [onDone] gets whether the user allowed it.
 */
@Composable
fun rememberSystemDelete(app: ExpenseApp, onDone: (Boolean) -> Unit): (List<ReceiptFile>) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        scope.launch { app.refreshPhotos(); onDone(r.resultCode == Activity.RESULT_OK) }
    }
    return { files ->
        // Android's dialog only works for the gallery's own (MediaStore) files; anything else can't be deleted this way.
        val media = files.filter { it.uri.authority == MediaStore.AUTHORITY }
        if (media.isEmpty()) {
            scope.launch { app.refreshPhotos(); onDone(false) }
        } else {
            val request = MediaStore.createDeleteRequest(context.contentResolver, media.map { it.uri })
            launcher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }
    }
}

/** The "Clean up" action: says what it will delete, asks, deletes, and hands older files to Android's dialog. */
@Composable
fun rememberCleanup(app: ExpenseApp, onMessage: (String) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val settings by app.settings.collectAsStateWithLifecycle()
    val photos by app.photos.collectAsStateWithLifecycle()
    val kept by app.kept.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    val systemDelete = rememberSystemDelete(app) { ok -> onMessage(if (ok) "Older photos deleted" else "Older photos kept") }
    if (asking) {
        val plan = photosToClean(photos.orEmpty().map { it.info() }, Instant.now(), settings.photoDays, kept)
        val dueNames = (plan.delete + plan.needsConfirm).toSet()
        val n = photos.orEmpty().count { it.name in dueNames }   // files, not names
        val needConfirmFiles = photos.orEmpty().count { it.name in plan.needsConfirm && !it.deletable }
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(if (settings.photoDays == 0) "Clean-up is off" else if (n == 0) "Nothing to clean up" else "Delete $n photo${if (n == 1) "" else "s"}?") },
            text = {
                Text(
                    when {
                        settings.photoDays == 0 -> "Choose how long to keep photos in Settings → Receipt photos."
                        n == 0 -> "No receipt photos are older than ${settings.photoDays} days (kept ones never count)."
                        else -> "Receipt photos and PDFs older than ${settings.photoDays} days are removed from the gallery, except kept ones. " +
                            "Expenses, splits and line items already read stay." +
                            if (needConfirmFiles > 0) " $needConfirmFiles saved before a reinstall need Android's confirmation." else ""
                    },
                )
            },
            confirmButton = {
                if (n > 0 && settings.photoDays > 0) TextButton(onClick = {
                    asking = false
                    scope.launch {
                        val r = app.cleanUpPhotos()
                        onMessage("Deleted ${r.deleted}" + if (r.failed > 0) ", ${r.failed} couldn't be deleted" else "")
                        if (r.needsConfirm.isNotEmpty()) systemDelete(r.needsConfirm)
                    }
                }) { Text("Delete", color = Red) }
                else TextButton(onClick = { asking = false }) { Text("OK") }
            },
            dismissButton = { if (n > 0 && settings.photoDays > 0) TextButton(onClick = { asking = false }) { Text("Cancel") } },
        )
    }
    return { scope.launch { app.refreshPhotos(); asking = true } }
}

/**
 * "Find older receipts" (ADR 0018): explains, then asks for the Pictures/Expenses folder and the Documents/Expenses
 * folder, whichever isn't granted yet (Android hides the app's own older files after a reinstall; a granted folder is
 * listed by name, never copied, and needs no photo permission). A folder that isn't the one asked for (or a parent of
 * it) is refused and not kept. Either picker can be cancelled. With both granted it only looks again.
 */
@Composable
fun rememberFindOlder(app: ExpenseApp, onMessage: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var explaining by remember { mutableStateOf(false) }
    // Saved, so a rotation or the app being killed behind the picker neither reopens a cancelled picker nor miscounts.
    var before by rememberSaveable { mutableStateOf(listOf<String>()) }   // receipt names only
    var asked by rememberSaveable { mutableStateOf(listOf<String>()) }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    var refused by rememberSaveable { mutableStateOf<String?>(null) }

    fun finish() {
        scope.launch {
            app.refreshPhotos()
            val nothing = app.store.missingFolders().size == GalleryStore.FOLDER_HINTS.size
            val found = newReceiptCount(before, app.photos.value.orEmpty().map { it.name })
            val result = if (nothing) "No folder chosen" else if (found > 0) "Found $found more" else "No more receipts found"
            onMessage(refused?.let { "That isn't $it. $result" } ?: result)
        }
    }

    lateinit var next: () -> Unit
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val asked1 = asking?.let { DocumentsContract.getDocumentId(Uri.parse(it)) }
        if (uri != null && asked1 != null) {
            val tree = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            val missing = app.store.missingFolders().map { DocumentsContract.getDocumentId(it) }
            val grant = tree?.let { FolderGrant(uri.authority.orEmpty(), it, Instant.now()) }
            // Keep a pick that is, or is above, any receipt folder still missing. Anything else is dropped: OpenDocumentTree only
            // gave a temporary grant, so there is nothing to release (a grant the user already had must stay).
            if (grant != null && pickedFolderFor(grant, missing) != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
            } else {
                refused = folderLabel(asked1)
                onMessage("That isn't ${folderLabel(asked1)}")
            }
        }
        next()
    }
    next = {
        // One picker per folder that isn't granted yet; a cancelled or refused one isn't asked again in this run.
        val hint = app.store.missingFolders().firstOrNull { it.toString() !in asked }
        if (hint == null) { asking = null; finish() }
        else { asked = asked + hint.toString(); asking = hint.toString(); folder.launch(hint) }
    }
    if (explaining) {
        AlertDialog(
            onDismissRequest = { explaining = false },
            title = { Text("Find older receipts") },
            text = {
                Text(
                    "After a reinstall, Android hides the receipts this app saved before.\n\n" +
                        "1. Pick the Pictures/Expenses folder and tap \"Use this folder\", to see older photos.\n" +
                        "2. Pick the Documents/Expenses folder the same way, to see older PDFs.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    explaining = false
                    asked = emptyList()
                    refused = null
                    scope.launch {
                        app.refreshPhotos()   // count from what is visible now
                        before = app.photos.value.orEmpty().map { it.name }.filter { receiptStemOf(it) != null }
                        next()
                    }
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { explaining = false }) { Text("Cancel") } },
        )
    }
    return { explaining = true }
}

private fun megabytes(bytes: Long) = if (bytes < 1_000_000) "%.0f KB".format(bytes / 1000.0) else "%.1f MB".format(bytes / 1_000_000.0)

fun photoSpace(files: List<ReceiptFile>) = "${files.size} file${if (files.size == 1) "" else "s"} · ${megabytes(files.sumOf { it.size })}"

private val thumbs = LruCache<String, Bitmap>(120)

/** A small picture of a receipt for the grid: the photo's thumbnail or a PDF's first page; null if it can't be read. */
suspend fun thumbnail(context: Context, file: ReceiptFile, px: Int): Bitmap? = withContext(Dispatchers.IO) {
    val key = file.uri.toString()
    thumbs.get(key)?.let { return@withContext it }
    runCatching {
        when {
            file.pdf -> context.contentResolver.openFileDescriptor(file.uri, "r")!!.use { fd ->
                PdfRenderer(fd).use { r ->
                    r.openPage(0).use { page ->
                        val h = (px.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                        Bitmap.createBitmap(px, h, Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(android.graphics.Color.WHITE)
                            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
            file.uri.scheme == "file" -> BitmapFactory.decodeFile(file.uri.path, BitmapFactory.Options().apply { inSampleSize = 8 })
            else -> context.contentResolver.loadThumbnail(file.uri, Size(px, px), null)
        }
    }.getOrNull()?.also { thumbs.put(key, it) }
}
