package com.tacresq.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared TACResQ geometry: the authentication surface is the reference for
 * all major cards; controls and compact icon tiles use the tighter radius.
 */
val TACResQCardShape = RoundedCornerShape(28.dp)
val TACResQControlShape = RoundedCornerShape(14.dp)

@Composable
fun tacResQCardStroke(): BorderStroke =
    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f))

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

// TACResQ's mobile palette follows the existing web identity: deep ink,
// warm ember, and restrained sage. Paired foregrounds are selected for AA contrast.
private val TacruLightColors = lightColorScheme(
    primary = Color(0xFFB83E1F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFCE7DF),
    onPrimaryContainer = Color(0xFF702816),
    secondary = Color(0xFF276B55),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3F1E9),
    onSecondaryContainer = Color(0xFF174B39),
    tertiary = Color(0xFF865000),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFF1D9),
    onTertiaryContainer = Color(0xFF633900),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFCE8E6),
    onErrorContainer = Color(0xFF7A211B),
    background = Color(0xFFF3F6F7),
    onBackground = Color(0xFF142A31),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF172B33),
    surfaceVariant = Color(0xFFE7EEF0),
    onSurfaceVariant = Color(0xFF435860),
    outline = Color(0xFF61777F),
    outlineVariant = Color(0xFFC9D5D9),
)

private val TacruDarkColors = darkColorScheme(
    primary = Color(0xFFFF9A7C),
    onPrimary = Color(0xFF3A0D03),
    primaryContainer = Color(0xFF6D2D1F),
    onPrimaryContainer = Color(0xFFFFDAD0),
    secondary = Color(0xFF91B7A2),
    onSecondary = Color(0xFF0E3024),
    secondaryContainer = Color(0xFF244C3B),
    onSecondaryContainer = Color(0xFFC9E7D4),
    tertiary = Color(0xFFF1BC76),
    onTertiary = Color(0xFF3F2600),
    tertiaryContainer = Color(0xFF5B3A13),
    onTertiaryContainer = Color(0xFFFFE2B7),
    error = Color(0xFFFFB4A8),
    onError = Color(0xFF5F1006),
    errorContainer = Color(0xFF76271C),
    onErrorContainer = Color(0xFFFFDAD2),
    background = Color(0xFF142A31),
    onBackground = Color(0xFFF3F4ED),
    surface = Color(0xFF1C3035),
    onSurface = Color(0xFFF3F4ED),
    surfaceVariant = Color(0xFF294249),
    onSurfaceVariant = Color(0xFFB7C9C2),
    outline = Color(0xFF829A90),
    outlineVariant = Color(0xFF3A5555),
)

private val TacruTypography = Typography().let { base ->
    base.copy(
        headlineSmall = base.headlineSmall.copy(
            fontSize = 26.sp,
            lineHeight = 32.sp,
            letterSpacing = (-0.5).sp,
            fontWeight = FontWeight.Bold,
        ),
        titleLarge = base.titleLarge.copy(
            fontSize = 21.sp,
            lineHeight = 27.sp,
            letterSpacing = (-0.35).sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleMedium = base.titleMedium.copy(
            fontSize = 17.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        bodyLarge = base.bodyLarge.copy(
            fontSize = 16.sp,
            lineHeight = 23.sp,
        ),
        bodyMedium = base.bodyMedium.copy(
            fontSize = 14.sp,
            lineHeight = 20.sp,
        ),
        bodySmall = base.bodySmall.copy(
            fontSize = 12.sp,
            lineHeight = 17.sp,
        ),
        labelLarge = base.labelLarge.copy(
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        labelMedium = base.labelMedium.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}

private val TacruShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = TACResQCardShape,
)

@Composable
fun TACResQTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> darkTheme
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (isDark) TacruDarkColors else TacruLightColors,
        typography = TacruTypography,
        shapes = TacruShapes,
        content = content,
    )
}
