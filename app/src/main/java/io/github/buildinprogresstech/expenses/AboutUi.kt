package io.github.buildinprogresstech.expenses

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.buildinprogresstech.expenses.core.SUPPORT_EMAIL
import io.github.buildinprogresstech.expenses.core.feedbackEmail

const val TESTER_GUIDE_URL = "https://buildinprogress.ca/expense-tracker/testers"
const val PRIVACY_URL = "https://buildinprogress.ca/expense-tracker/privacy"

/** What About shows: [version] like "Sumslip 0.11.0 (1100)", [source] the install line, and [noEmailApp] after a failed Send feedback. */
data class AboutUi(val version: String, val source: String, val noEmailApp: Boolean = false)

class AboutActions(
    val onFeedback: () -> Unit = {},
    val onGuide: () -> Unit = {},
    val onPrivacy: () -> Unit = {},
)

/** The version, a Send feedback button and two links. The app and the email are behind [on]. */
@Composable
fun AboutContent(ui: AboutUi, on: AboutActions) {
    Text(ui.version, fontWeight = FontWeight.Medium, fontSize = 14.sp, modifier = Modifier.testTag("about-version"))
    Text(ui.source, fontSize = 12.sp, color = Muted, modifier = Modifier.testTag("about-source"))
    Button(onClick = on.onFeedback, modifier = Modifier.fillMaxWidth().testTag("about-feedback")) { Text("Send feedback") }
    if (ui.noEmailApp) {
        SelectionContainer {
            Text("No email app found. Write to $SUPPORT_EMAIL", fontSize = 13.sp, color = Red, modifier = Modifier.testTag("about-no-email"))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = on.onGuide, modifier = Modifier.testTag("about-guide")) { Text("Tester guide") }
        TextButton(onClick = on.onPrivacy, modifier = Modifier.testTag("about-privacy")) { Text("Privacy policy") }
    }
}

@Composable
internal fun AboutSection() {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var noEmailApp by remember { mutableStateOf(false) }
    val facts = remember {
        val pm = context.packageManager
        val info = pm.getPackageInfo(context.packageName, 0)
        val fromPlay = try {
            pm.getInstallSourceInfo(context.packageName).installingPackageName?.let { it == "com.android.vending" }
        } catch (_: Exception) {
            null
        }
        Triple(info.versionName ?: "?", info.longVersionCode, fromPlay)
    }
    val (name, code, fromPlay) = facts
    val ui = AboutUi(
        version = "Sumslip $name ($code)",
        source = if (fromPlay == true) "Installed from Google Play" else "Installed from GitHub or another source",
        noEmailApp = noEmailApp,
    )
    AboutContent(
        ui,
        AboutActions(
            onFeedback = {
                val mail = feedbackEmail("Sumslip", name, code, fromPlay, Build.VERSION.RELEASE, Build.VERSION.SDK_INT, Build.MANUFACTURER, Build.MODEL)
                val intent = Intent(Intent.ACTION_SENDTO, "mailto:".toUri())
                    .putExtra(Intent.EXTRA_EMAIL, arrayOf(mail.to))
                    .putExtra(Intent.EXTRA_SUBJECT, mail.subject)
                    .putExtra(Intent.EXTRA_TEXT, mail.body)
                try {
                    context.startActivity(intent)
                    noEmailApp = false
                } catch (_: ActivityNotFoundException) {
                    noEmailApp = true
                }
            },
            onGuide = { uri.openUri(TESTER_GUIDE_URL) },
            onPrivacy = { uri.openUri(PRIVACY_URL) },
        ),
    )
}
