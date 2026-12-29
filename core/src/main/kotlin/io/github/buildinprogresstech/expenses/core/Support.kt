package io.github.buildinprogresstech.expenses.core

/** The page that lists the ways to support Sumslip. One URL in the app, so the options can change without a release (ADR 0023). */
const val SUPPORT_URL = "https://buildinprogress.ca/expense-tracker/support"

/** The source code, the privacy policy and the tester guide, linked from Settings → About. */
const val SOURCE_URL = "https://github.com/buildinprogresstech/expense-tracker"
const val PRIVACY_URL = "https://buildinprogress.ca/expense-tracker/privacy"
const val TESTER_GUIDE_URL = "https://buildinprogress.ca/expense-tracker/testers"

/** Package names that mean Google Play was involved in an install: the Play Store, Play services and the older Play package. */
val PLAY_PACKAGES = setOf("com.android.vending", "com.google.android.gms", "com.google.android.vending")

/**
 * Whether the app may show its "Support" link. Google Play's Payments policy asks for Play Billing for payments to
 * the developer from within an app, so the link is hidden when Google Play is the installing, initiating or
 * originating package of the install. Unknown sources (adb, a file manager, `null`) show it.
 *
 * This covers Google Play only. Other stores (Galaxy Store, AppGallery, Amazon) would need their own decision (ADR 0023).
 */
fun showSupportLink(installing: String?, initiating: String?, originating: String?): Boolean =
    listOf(installing, initiating, originating).none { it in PLAY_PACKAGES }
