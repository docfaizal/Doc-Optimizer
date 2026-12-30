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

private val AmoledTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = AmoledColors.TextPrimary,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        color = AmoledColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.Normal,
        color = AmoledColors.TextSecondary,
        lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = AmoledColors.TextMuted,
        letterSpacing = 0.4.sp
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
