package io.github.buildinprogresstech.expenses

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Indigo = Color(0xFF3949AB)
val Green = Color(0xFF2E7D32)
val Amber = Color(0xFFEF6C00)
val Red = Color(0xFFC62828)
val Muted = Color(0xFF6B6B6B)

/** The app's look. Material's defaults tint surfaces purple; keep them neutral grey with indigo accents. */
@Composable
fun ExpenseTheme(content: @Composable () -> Unit) {
    val bg = Color(0xFFF5F6F9)
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Indigo,
            primaryContainer = Color(0xFFC5CAE9),
            onPrimaryContainer = Color(0xFF1A237E),
            secondaryContainer = Color(0xFFDDE1F3),
            onSecondaryContainer = Color(0xFF1A237E),
            background = bg,
            surface = bg,
            surfaceVariant = Color(0xFFE8EAF0),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFF9F9FB),
            surfaceContainer = Color(0xFFF1F2F6),
            surfaceContainerHigh = Color(0xFFEBECF1),
            surfaceContainerHighest = Color(0xFFE5E7EC),
        ),
        content = content,
    )
}
