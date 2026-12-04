package io.github.buildinprogresstech.expenses.core

/**
 * Tax on one receipt item. The rates are Ontario's (HST 13 %, GST-only 5 %) for now;
 * they become a user setting (province/region) later.
 */
enum class Tax(val key: String, val rate: Double) {
    HST("hst", 0.13),
    GST("gst", 0.05),
    NONE("none", 0.0);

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
