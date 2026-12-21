package com.wifivault.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The Wi-Fi Vault theme: the app's own colours (the blue of the launcher icon) on every phone,
 * in light and dark. The same look as the redesign: a soft blue-white page, white rounded cards,
 * blue buttons and teal accents. No wallpaper colours are used, so every phone looks the same.
 */

private val LightColors = lightColorScheme(
    primary = Color(0xFF1565C0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD9E5FF),
    onPrimaryContainer = Color(0xFF001B3F),
    secondary = Color(0xFF00796B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFB8E6DF),
    onSecondaryContainer = Color(0xFF00201C),
    tertiary = Color(0xFF0077B6),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCDE5FF),
    onTertiaryContainer = Color(0xFF001D34),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF3F6FB),
    onBackground = Color(0xFF161A20),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF161A20),
    surfaceVariant = Color(0xFFE3E8F2),
    onSurfaceVariant = Color(0xFF525863),
    outline = Color(0xFF7A808B),
    outlineVariant = Color(0xFFC7CDD9),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF2B3038),
    inverseOnSurface = Color(0xFFEFF1F7),
    inversePrimary = Color(0xFFAAC7FF),
    surfaceDim = Color(0xFFE0E4EC),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFFFFFFF)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFAAC7FF),
    onPrimary = Color(0xFF003063),
    primaryContainer = Color(0xFF0E4A8F),
    onPrimaryContainer = Color(0xFFD9E5FF),
    secondary = Color(0xFF7FD6C8),
    onSecondary = Color(0xFF003730),
    secondaryContainer = Color(0xFF005046),
    onSecondaryContainer = Color(0xFF9DF3E4),
    tertiary = Color(0xFF93CCFF),
    onTertiary = Color(0xFF003354),
    tertiaryContainer = Color(0xFF004B79),
    onTertiaryContainer = Color(0xFFCDE5FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0E1318),
    onBackground = Color(0xFFE2E6EE),
    surface = Color(0xFF0E1318),
    onSurface = Color(0xFFE2E6EE),
    surfaceVariant = Color(0xFF3F4754),
    onSurfaceVariant = Color(0xFFC2C9D6),
    outline = Color(0xFF8C94A2),
    outlineVariant = Color(0xFF414956),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFE2E6EE),
    inverseOnSurface = Color(0xFF2B3038),
    inversePrimary = Color(0xFF1565C0),
    surfaceDim = Color(0xFF0E1318),
    surfaceBright = Color(0xFF343C46),
    surfaceContainerLowest = Color(0xFF0B1015),
    surfaceContainerLow = Color(0xFF161C23),
    surfaceContainer = Color(0xFF1A2128),
    surfaceContainerHigh = Color(0xFF212831),
    surfaceContainerHighest = Color(0xFF28303A)
)

private val VaultShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/* Slightly tighter titles and calmer body text than the Material defaults. */
private val VaultTypography = Typography(
    headlineLarge = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 38.sp, letterSpacing = (-0.3).sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 34.sp, letterSpacing = (-0.25).sp
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 30.sp, letterSpacing = (-0.1).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp, letterSpacing = (-0.1).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.1.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = 0.15.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp
    )
)

@Composable
fun WifiVaultTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        shapes = VaultShapes,
        typography = VaultTypography,
        content = content
    )
}
