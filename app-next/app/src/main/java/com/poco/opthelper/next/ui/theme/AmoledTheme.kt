package com.poco.opthelper.next.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object AmoledColors {
    val Black = Color(0xFF000000)
    val Card = Color(0xFF0D0D0D)
    val CardElevated = Color(0xFF141414)
    val Border = Color(0xFF222222)
    val BorderAccent = Color(0xFF404045)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB0B0B0)
    val TextMuted = Color(0xFF707075)
    val StatusApplied = Color(0xFFFFFFFF)
    val StatusDrifted = Color(0xFFE0B341)
    val StatusHalOwned = Color(0xFF8AB4F8)
    val StatusUnknown = Color(0xFF707075)
}

// No hardcoded colors inside TextStyle so Material 3 LocalContentColor works properly
// on filled buttons (e.g. black text on White accent button), chips, and cards.
private val AmoledTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        lineHeight = 26.sp,
        fontFeatureSettings = "tnum"
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 19.sp,
        fontFeatureSettings = "tnum"
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.15.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun DocOptimizerTheme(
    accent: AccentOption = AccentOption.WHITE,
    content: @Composable () -> Unit
) {
    val accentColor = Color(accent.argbHex)
    val onAccent = if (accent.onAccentDark) AmoledColors.Black else AmoledColors.TextPrimary
    val scheme = darkColorScheme(
        primary = accentColor,
        onPrimary = onAccent,
        secondary = AmoledColors.TextSecondary,
        onSecondary = AmoledColors.Black,
        background = AmoledColors.Black,
        onBackground = AmoledColors.TextPrimary,
        surface = AmoledColors.Card,
        onSurface = AmoledColors.TextPrimary,
        surfaceVariant = AmoledColors.CardElevated,
        onSurfaceVariant = AmoledColors.TextSecondary,
        outline = AmoledColors.Border,
        outlineVariant = AmoledColors.BorderAccent
    )
    MaterialTheme(
        colorScheme = scheme,
        typography = AmoledTypography,
        content = content
    )
}
