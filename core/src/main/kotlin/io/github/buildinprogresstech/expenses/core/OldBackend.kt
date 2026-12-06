package io.github.buildinprogresstech.expenses.core

/**
 * The old n8n bridge is gone, so the history it cached on the phone (files/expenses.json) can only be deleted once it
 * is safely in the database. [importedAt] is the `legacy_imported_at` meta row the import left behind: with it the
 * cached file is a leftover, without it the import never finished and the file is the only copy on the phone, so it is kept.
 */
fun mayDeleteCachedHistory(importedAt: String?): Boolean = !importedAt.isNullOrBlank()
