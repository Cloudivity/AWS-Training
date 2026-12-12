package fr.mycopilot.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF1F4E79),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E4F5),
    onPrimaryContainer = Color(0xFF0B2740),
    secondary = Color(0xFF2A7F72),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDEDE6),
    onSecondaryContainer = Color(0xFF0D3A33),
    tertiary = Color(0xFF8A5A12),
    tertiaryContainer = Color(0xFFFBE3BF),
    onTertiaryContainer = Color(0xFF3B2600),
    background = Color(0xFFF7F9FB),
    surface = Color(0xFFF7F9FB),
    surfaceVariant = Color(0xFFE2E8EF),
    onSurfaceVariant = Color(0xFF3F4A55),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9CC7EE),
    onPrimary = Color(0xFF0B2740),
    primaryContainer = Color(0xFF1F4E79),
    onPrimaryContainer = Color(0xFFD3E4F5),
    secondary = Color(0xFF8ED3C6),
    onSecondary = Color(0xFF0D3A33),
    secondaryContainer = Color(0xFF1E5D54),
    onSecondaryContainer = Color(0xFFCDEDE6),
    tertiary = Color(0xFFF2C27A),
    tertiaryContainer = Color(0xFF5E3F07),
    onTertiaryContainer = Color(0xFFFBE3BF),
    background = Color(0xFF111418),
    surface = Color(0xFF111418),
    surfaceVariant = Color(0xFF2B323A),
    onSurfaceVariant = Color(0xFFC2CAD3),
)

@Composable
fun MyCopilotTheme(theme: String = "SYSTEME", content: @Composable () -> Unit) {
    val dark = when (theme) {
        "CLAIR" -> false
        "SOMBRE" -> true
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
