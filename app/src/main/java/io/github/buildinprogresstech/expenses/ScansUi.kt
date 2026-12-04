package io.github.buildinprogresstech.expenses

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** While the app is open, asks n8n every 15 s what happened to receipts it has (only when some are waiting on it). */
@Composable
fun ScanPoller(app: ExpenseApp) {
    LifecycleResumeEffect(Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope.launch {
            while (true) {
                app.pollScans()
                delay(15_000)
            }
        }
        onPauseOrDispose { scope.cancel() }
    }
}

@Composable
fun StatusPill(q: QueueState, onRetry: () -> Unit) {
    val (text, color) = when {
        q.pending > 0 && q.lastError != null -> "⏳ ${q.pending} waiting · ${q.lastError}" to Color(0xFFFFF3E0)
        q.pending > 0 -> "⬆ Uploading ${q.pending}…" to Color(0xFFE3F2FD)
        q.failed > 0 -> "⚠ ${q.failed} receipt(s) rejected by n8n" to Color(0xFFFFEBEE)
        q.uploadedThisSession > 0 -> "✓ ${q.uploadedThisSession} uploaded" to Color(0xFFE8F5E9)
        else -> return
    }
    Surface(shape = RoundedCornerShape(16.dp), color = color, onClick = onRetry) {
        Text(text, modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp), fontSize = 13.sp, maxLines = 2)
    }
}

/** Receipts sent from this phone in the last 24 h, newest first, at most max. Tap a logged one to open it. */
@Composable
fun RecentScans(app: ExpenseApp, max: Int, dark: Boolean = false, onOpen: (Scan) -> Unit = {}) {
    val scans by app.scans.scans.collectAsStateWithLifecycle()
    val progress by app.progress.collectAsStateWithLifecycle()
    val since = System.currentTimeMillis() - 24 * 3_600_000
    val shown = scans.filter { it.takenAtMs > since }.take(max)
    if (shown.isEmpty()) return
    Column(
        Modifier.fillMaxWidth()
            .background(if (dark) Color.Black.copy(alpha = 0.55f) else Color.White, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        if (!dark) Text("Recent scans", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Indigo, modifier = Modifier.padding(top = 4.dp))
        shown.forEach { s -> ScanRow(app, s, progress[s.clientId], dark, onOpen) }
    }
}

@Composable
private fun ScanRow(app: ExpenseApp, s: Scan, progress: Float?, dark: Boolean, onOpen: (Scan) -> Unit) {
    val text = if (dark) Color.White else Color(0xFF1C1C1C)
    val sub = if (dark) Color.White.copy(alpha = 0.8f) else Muted
    val thumb = remember(s.clientId) {
        runCatching { BitmapFactory.decodeFile(app.scans.thumb(s.clientId).path)?.asImageBitmap() }.getOrNull()
    }
    val what = if (s.kind == "pdf") "PDF receipt" else "Receipt"
    val (title, status, color) = when (s.state) {
        ScanState.WAITING -> Triple(what, "📱 On the phone · ${s.detail.ifBlank { "waiting to upload" }}", Amber)
        ScanState.UPLOADING -> Triple(what, "⬆ Uploading ${((progress ?: 0f) * 100).toInt()}%", Indigo)
        ScanState.SENT -> Triple(what, "⏳ Sent · n8n reads it within 5 min", Indigo)
        ScanState.LOGGED -> Triple(
            "${categoryEmoji(s.category)} ${s.merchant.ifBlank { "Logged" }}",
            "✓ " + listOf(s.amount.toDoubleOrNull()?.money() ?: s.amount, s.category, s.date).filter { it.isNotBlank() }.joinToString(" · "),
            Green,
        )
        ScanState.UNREADABLE -> Triple(what, "⚠ Couldn't read it: retake, or add it by hand", Red)
        ScanState.FAILED -> Triple(what, "⚠ ${s.detail.ifBlank { "Upload rejected" }}", Red)
    }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = s.state == ScanState.LOGGED) { onOpen(s) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFE0E0E0))) {
            thumb?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp)) }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status, color = if (s.state == ScanState.LOGGED) sub else color, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when (s.state) {
                ScanState.UPLOADING -> {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(progress = { progress ?: 0f }, modifier = Modifier.fillMaxWidth(), color = Indigo)
                }
                ScanState.SENT -> {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Indigo.copy(alpha = 0.6f))
                }
                else -> {}
            }
        }
    }
}
