package io.github.buildinprogresstech.expenses.core

/**
 * The app's theme choice. Kept on this phone only (SharedPreferences), not in settings meta and not in
 * Drive backups (ADR 0019).
 */
enum class ThemeMode(val id: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
}

/** The mode stored under [ThemeMode.id]; anything missing, unknown or differently cased is [ThemeMode.SYSTEM]. */
fun themeModeFrom(stored: String?): ThemeMode = ThemeMode.entries.firstOrNull { it.id == stored } ?: ThemeMode.SYSTEM
