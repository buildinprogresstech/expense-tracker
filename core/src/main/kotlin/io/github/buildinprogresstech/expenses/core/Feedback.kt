package io.github.buildinprogresstech.expenses.core

const val SUPPORT_EMAIL = "support@buildinprogress.ca"

/** A feedback message for the phone's email app to open. The user can edit all of it before sending. */
data class FeedbackEmail(val to: String, val subject: String, val body: String)

/**
 * The feedback email with the app and phone facts filled in, so a report is never about an unknown build.
 * [fromPlay] is null when the install source is unknown.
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
): FeedbackEmail {
    val source = if (fromPlay == true) "Google Play" else "another source"
    val phone = if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model"
    val body = listOf(
        "What happened, or your idea:",
        "",
        "",
        "---",
        "App: $appName $versionName ($versionCode), from $source",
        "Android $androidRelease (API $sdk)",
        "Phone: ${phone.trim()}",
    ).joinToString("\n")
    return FeedbackEmail(SUPPORT_EMAIL, "$appName $versionName feedback", body)
}
