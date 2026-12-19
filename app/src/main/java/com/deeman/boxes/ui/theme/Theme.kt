package com.deeman.boxes.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Pure black for AMOLED panels; every surface stays close to #000 to save power. */
object BoxesColors {
    val Black = Color(0xFF000000)
    val Surface = Color(0xFF0C0D0F)
    val SurfaceHigh = Color(0xFF15171A)
    val Primary = Color(0xFF7FE3C4)
    val OnPrimary = Color(0xFF00251C)
    val PrimaryDim = Color(0xFF12362C)
    val Secondary = Color(0xFF9FBFD6)
    val TextPrimary = Color(0xFFECEDEE)
    val TextSecondary = Color(0xFFB6BCC2)
    val Outline = Color(0xFF3A3F45)
    val OutlineSoft = Color(0xFF23272B)
    val Error = Color(0xFFFF8A80)
    val ErrorContainer = Color(0xFF3F1A17)
    val Warning = Color(0xFFFFD38A)
}

private val DarkScheme = darkColorScheme(
    primary = BoxesColors.Primary,
    onPrimary = BoxesColors.OnPrimary,
    primaryContainer = BoxesColors.PrimaryDim,
    onPrimaryContainer = Color(0xFFB8F5E2),
    secondary = BoxesColors.Secondary,
    onSecondary = Color(0xFF10222B),
    background = BoxesColors.Black,
    onBackground = BoxesColors.TextPrimary,
    surface = BoxesColors.Black,
    onSurface = BoxesColors.TextPrimary,
    surfaceVariant = BoxesColors.SurfaceHigh,
    onSurfaceVariant = BoxesColors.TextSecondary,
    outline = BoxesColors.Outline,
    outlineVariant = BoxesColors.OutlineSoft,
    error = BoxesColors.Error,
    onError = Color(0xFF3A0906),
    errorContainer = BoxesColors.ErrorContainer,
    onErrorContainer = Color(0xFFFFDAD6),
)

/**
 * Slightly larger than the Material defaults: the app is used one-handed, often with a torch in
 * the other hand. All sizes are in `sp`, so the system font scale works as expected.
 */
private val BoxesTypography = Typography(
    headlineMedium = TextStyle(fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun BoxesTheme(content: @Composable () -> Unit) {
    // The app is dark-only on purpose: AMOLED theme was an explicit requirement.
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = BoxesTypography,
        content = content,
    )
}
