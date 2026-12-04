package io.github.buildinprogresstech.expenses.core

/**
 * The tax answer for one receipt item: the full rate (key "hst"), the reduced GST-only rate ("gst") or none.
 * The rates and names come from the user's [TaxRegion]; the keys are what's stored.
 */
enum class Tax(val key: String) {
    HST("hst"),
    GST("gst"),
    NONE("none");

    companion object {
        fun of(key: String?): Tax? = entries.firstOrNull { it.key == key?.trim()?.lowercase() }

        /** Older data stored a plain taxed flag: true = HST, false = none. */
        fun fromLegacy(taxed: Boolean?): Tax? = when (taxed) {
            true -> HST
            false -> NONE
            null -> null
        }
    }
}
