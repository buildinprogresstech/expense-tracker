package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Whether [ExpenseTheme] is showing its dark colours; the semantic colours below pick by it. */
val LocalExpenseDark = staticCompositionLocalOf { false }

val Indigo: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
val Green: Color @Composable @ReadOnlyComposable get() = if (LocalExpenseDark.current) Color(0xFF81C784) else Color(0xFF2E7D32)
val Amber: Color @Composable @ReadOnlyComposable get() = if (LocalExpenseDark.current) Color(0xFFFFB74D) else Color(0xFFEF6C00)
val Red: Color @Composable @ReadOnlyComposable get() = if (LocalExpenseDark.current) Color(0xFFEF9A9A) else Color(0xFFC62828)
val Muted: Color @Composable @ReadOnlyComposable get() = if (LocalExpenseDark.current) Color(0xFFA9ABB3) else Color(0xFF6B6B6B)

private val Light = lightColorScheme(
    primary = Color(0xFF3949AB),
    primaryContainer = Color(0xFFC5CAE9),
    onPrimaryContainer = Color(0xFF1A237E),
    secondaryContainer = Color(0xFFDDE1F3),
    onSecondaryContainer = Color(0xFF1A237E),
    background = Color(0xFFF5F6F9),
    surface = Color(0xFFF5F6F9),
    surfaceVariant = Color(0xFFE8EAF0),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF9F9FB),
    surfaceContainer = Color(0xFFF1F2F6),
    surfaceContainerHigh = Color(0xFFEBECF1),
    surfaceContainerHighest = Color(0xFFE5E7EC),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9FA8DA),
    onPrimary = Color(0xFF1A237E),
    primaryContainer = Color(0xFF303F9F),
    onPrimaryContainer = Color(0xFFE8EAF6),
    secondaryContainer = Color(0xFF2B3150),
    onSecondaryContainer = Color(0xFFDDE1F3),
    background = Color(0xFF121316),
    surface = Color(0xFF121316),
    surfaceVariant = Color(0xFF2A2C33),
    onSurfaceVariant = Color(0xFFA9ABB3),
    surfaceContainerLowest = Color(0xFF1B1C20),
    surfaceContainerLow = Color(0xFF1E1F23),
    surfaceContainer = Color(0xFF222328),
    surfaceContainerHigh = Color(0xFF2A2B30),
    surfaceContainerHighest = Color(0xFF33343A),
)

/**
 * The app's look. Material's defaults tint surfaces purple; keep them neutral grey with indigo accents.
 * [dark] follows the app's night mode, which the Appearance setting sets with UiModeManager (ADR 0019).
 */
@Composable
fun ExpenseTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark) Dark else Light
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalExpenseDark provides dark, LocalContentColor provides scheme.onBackground, content = content)
    }
}
