package io.github.buildinprogresstech.expenses.core

/** Where Settings → About → Send feedback writes to (also the contact address on the privacy page). */
const val SUPPORT_EMAIL = "support@buildinprogress.ca"

/** A new email the user's email app opens, filled in; the user sees and can edit all of it before sending. */
data class FeedbackEmail(val to: String, val subject: String, val body: String)

/** "1.2.3 (1203)": the version name and code, as Settings → About and the feedback email show them. */
fun versionText(versionName: String, versionCode: Long): String = "$versionName ($versionCode)"

/** Where the app came from, for the About section and the feedback email. Unknown (null) counts as another source. */
fun installSource(fromPlay: Boolean?): String = if (fromPlay == true) "from Google Play" else "from another source"

/** The phone's name: the model, with the manufacturer in front unless the model already starts with it. */
fun phoneName(manufacturer: String, model: String): String {
    val m = manufacturer.trim()
    val d = model.trim()
    return when {
        m.isEmpty() -> d
        d.isEmpty() -> m
        d.startsWith(m, ignoreCase = true) -> d
        else -> "${m.replaceFirstChar { it.uppercaseChar() }} $d"
    }
}

/**
 * The feedback email: an empty space for the user's words, then the app version and source, the Android version
 * and the phone, so a report is never about an unknown build. Nothing else about the user or their data is added.
 */
fun feedbackEmail(
    appName: String,
    versionName: String,
    versionCode: Long,
    fromPlay: Boolean?,
    androidRelease: String,
    sdk: Int,
    manufacturer: String,
    model: String,
): FeedbackEmail = FeedbackEmail(
    to = SUPPORT_EMAIL,
    subject = "$appName $versionName feedback",
    body = buildString {
        append("What happened, or your idea:\n\n\n")
        append("---\n")
        append("App: $appName ${versionText(versionName, versionCode)}, ${installSource(fromPlay)}\n")
        append("Android $androidRelease (API $sdk)\n")
        append("Phone: ${phoneName(manufacturer, model)}\n")
    },
)
