package io.github.buildinprogresstech.expenses

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface Loaded {
    data object Loading : Loaded
    data class Pages(val pages: List<Bitmap>) : Loaded
    data class Error(val message: String) : Loaded
}

/**
 * The receipt behind an expense: from the gallery. Receipts logged before this app, cleaned up or saved before a
 * reinstall aren't there. Pinch to zoom; PDFs show every page.
 */
@Composable
fun ReceiptScreen(app: ExpenseApp, expense: Expense, onBack: () -> Unit) {
    val settings by app.settings.collectAsStateWithLifecycle()
    val missing = if (expense.hasReceipt) {
        "The receipt photo isn't on this phone. " + (if (settings.photoDays > 0) "Photos are deleted after ${settings.photoDays} days, " else "It may have been deleted, ") +
            "or it was logged before this app (no file to find), or saved before the app was reinstalled (then Receipts → Find older receipts, and pick it). The expense and its split stay."
    } else "No receipt file for this expense."
    ReceiptViewer(
        key = expense.fileId,
        title = "${expense.merchant} · ${expense.amountText(settings.currency)}",
        subtitle = expense.date.toString(),
        missing = missing,
        load = { app.receiptFile(expense.fileId) },
        onBack = onBack,
    )
}

/** A receipt file full screen, with a header and optional [actions] along the bottom. */
@Composable
fun ReceiptViewer(
    key: Any,
    title: String,
    subtitle: String,
    missing: String,
    load: suspend () -> Pair<File, String>?,
    onBack: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    var state by remember { mutableStateOf<Loaded>(Loaded.Loading) }
    LaunchedEffect(key) {
        state = runCatching {
            val (file, type) = load() ?: return@runCatching Loaded.Error(missing)
            withContext(Dispatchers.IO) { Loaded.Pages(if (type == "application/pdf") pdfPages(file, 1600) else listOf(decodeLarge(file))) }
        }.getOrElse { Loaded.Error("Couldn't load the receipt: ${it.message}") }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val zoom = rememberTransformableState { z, pan, _ ->
        scale = (scale * z).coerceIn(1f, 6f)
        offset = if (scale == 1f) Offset.Zero else offset + pan
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val s = state) {
            Loaded.Loading -> CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            is Loaded.Error -> Text(s.message, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(32.dp))
            is Loaded.Pages -> if (s.pages.size == 1) {
                Image(
                    s.pages[0].asImageBitmap(), contentDescription = "Receipt", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().transformable(zoom)
                        .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize().transformable(zoom).graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Spacer(Modifier.padding(top = 70.dp)) }
                    items(s.pages) { p -> Image(p.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth()) }
                    item { Spacer(Modifier.padding(top = 80.dp)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = onBack, shape = CircleShape, color = Color.White.copy(alpha = 0.93f)) {
                Text("←", modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp), fontSize = 20.sp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 14.dp, vertical = 6.dp)) {
                Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                Text(subtitle, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1)
            }
        }
        if (actions != null) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically, content = actions,
            )
        }
    }
}

/** Decodes a photo at most ~2400 px on the long side (Drive receipts can be 12 MP). */
private fun decodeLarge(file: File): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2400) sample *= 2
    val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: throw java.io.IOException("not an image")
    // Phone photos in Drive keep their EXIF orientation; app uploads are already upright.
    val rotation = when (runCatching { androidx.exifinterface.media.ExifInterface(file.path).getAttributeInt(
        androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) {
        6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
    }
    if (rotation == 0f) return bmp
    val m = android.graphics.Matrix().apply { postRotate(rotation) }
    return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true).also { if (it !== bmp) bmp.recycle() }
}
