package io.github.buildinprogresstech.expenses.core

/** The page that lists the ways to support Sumslip. One URL in the app, so the options can change without a release (ADR 0023). */
const val SUPPORT_URL = "https://buildinprogress.ca/expense-tracker/support"

/** The package name of the Google Play Store app, which is the installer of apps installed from Play. */
const val PLAY_INSTALLER = "com.android.vending"

/**
 * Whether the app may show its "Support" link. Google Play's Payments policy asks for Play Billing for payments to
 * the developer from within an app, so the link is hidden when Play installed the app. An unknown installer
 * (adb, a file manager, `null`) shows it (ADR 0023).
 */
fun showSupportLink(installer: String?): Boolean = installer != PLAY_INSTALLER
