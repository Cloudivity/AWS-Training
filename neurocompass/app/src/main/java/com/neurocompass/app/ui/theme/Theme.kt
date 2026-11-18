package com.neurocompass.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.neurocompass.app.core.DayMode

private val Navy = Color(0xFF13263F)
private val Teal = Color(0xFF1A7F7A)
private val TealLight = Color(0xFF7FD1CB)

private val LightColors = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEBE8),
    onPrimaryContainer = Color(0xFF00201E),
    secondary = Navy,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE4F0),
    onSecondaryContainer = Navy,
    tertiary = Color(0xFF6B5B95),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE9E1F5),
    onTertiaryContainer = Color(0xFF251A3D),
    background = Color(0xFFF6F8F9),
    onBackground = Color(0xFF15202B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF15202B),
    surfaceVariant = Color(0xFFE6EEF0),
    onSurfaceVariant = Color(0xFF3E4A52),
    surfaceContainerLow = Color(0xFFF2F6F7),
    surfaceContainer = Color(0xFFECF2F3),
    outline = Color(0xFF6E7C84),
    outlineVariant = Color(0xFFC6D2D6),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = TealLight,
    onPrimary = Color(0xFF003734),
    primaryContainer = Color(0xFF00504C),
    onPrimaryContainer = Color(0xFFA2F1EA),
    secondary = Color(0xFFB8C8E0),
    onSecondary = Color(0xFF22324A),
    secondaryContainer = Color(0xFF394962),
    onSecondaryContainer = Color(0xFFD6E3FA),
    tertiary = Color(0xFFCFBDF0),
    onTertiary = Color(0xFF372A55),
    tertiaryContainer = Color(0xFF4E416D),
    onTertiaryContainer = Color(0xFFEADDFF),
    background = Color(0xFF0F1418),
    onBackground = Color(0xFFDDE3E6),
    surface = Color(0xFF151B20),
    onSurface = Color(0xFFDDE3E6),
    surfaceVariant = Color(0xFF2A3439),
    onSurfaceVariant = Color(0xFFBEC9CE),
    surfaceContainerLow = Color(0xFF1A2126),
    surfaceContainer = Color(0xFF1E262B),
    outline = Color(0xFF88949A),
    outlineVariant = Color(0xFF3E4A50),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 24.sp),
    )
}

@Composable
fun NeuroCompassTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}

/** Couleur d'accent douce par mode (jamais rouge : aucun mode n'est un échec). */
@Composable
@ReadOnlyComposable
fun modeContainer(mode: DayMode): Color {
    val dark = isSystemInDarkTheme()
    return when (mode) {
        DayMode.PRESERVATION -> if (dark) Color(0xFF3F3757) else Color(0xFFEDE7F6)
        DayMode.PROGRESSION_DOUCE -> if (dark) Color(0xFF1F4A3F) else Color(0xFFDFF2EA)
        DayMode.CONSOLIDATION -> if (dark) Color(0xFF243E5C) else Color(0xFFDDEAF7)
        DayMode.PAUSE -> if (dark) Color(0xFF4A4231) else Color(0xFFF5EEDC)
    }
}
