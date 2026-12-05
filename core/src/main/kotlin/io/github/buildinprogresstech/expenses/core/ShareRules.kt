package io.github.buildinprogresstech.expenses.core

/** The authority without a leading `userId@` (Android accepts `content://0@authority/...`). */
fun bareAuthority(authority: String?): String? = authority?.substringAfterLast('@')

/**
 * Whether a shared or picked URI may be copied: only `content://` from another app. A `file://` URI or this app's own
 * provider would let a share read the app's private files. [ownerPackage] is who owns the authority, when known.
 */
fun isShareableSource(scheme: String?, authority: String?, ownerPackage: String?, ownPackage: String): Boolean {
    if (scheme != "content") return false
    val auth = bareAuthority(authority) ?: return false
    if (ownerPackage == ownPackage) return false
    return auth != ownPackage && !auth.startsWith("$ownPackage.")
}
