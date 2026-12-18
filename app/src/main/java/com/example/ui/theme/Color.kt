package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Light Theme Tokens (Strict Monochromatic)
val LrLightPrimaryBackground = Color(0xFFFFFFFF)
val LrLightSecondaryBackground = Color(0xFFF5F5F5)
val LrLightPrimaryText = Color(0xFF000000)
val LrLightSecondaryText = Color(0xFF525252)
val LrLightMutedText = Color(0xFF737373)
val LrLightBorder = Color(0xFFE5E5E5)
val LrLightPrimaryButton = Color(0xFF000000)
val LrLightPrimaryButtonText = Color(0xFFFFFFFF)

// Dark Theme Tokens (Strict Monochromatic)
val LrDarkPrimaryBackground = Color(0xFF000000)
val LrDarkSecondaryBackground = Color(0xFF121212)
val LrDarkElevatedSurface = Color(0xFF171717)
val LrDarkPrimaryText = Color(0xFFFFFFFF)
val LrDarkSecondaryText = Color(0xFFD4D4D4)
val LrDarkMutedText = Color(0xFFA3A3A3)
val LrDarkBorder = Color(0xFF262626)
val LrDarkPrimaryButton = Color(0xFFFFFFFF)
val LrDarkPrimaryButtonText = Color(0xFF000000)

@Immutable
data class LrExtendedColors(
    val primaryBackground: Color,
    val secondaryBackground: Color,
    val elevatedSurface: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val mutedText: Color,
    val border: Color,
    val primaryButton: Color,
    val primaryButtonText: Color,
    val highRiskBg: Color,
    val highRiskFg: Color,
    val highRiskBorder: Color,
    val potentialRiskBg: Color,
    val potentialRiskFg: Color,
    val potentialRiskBorder: Color,
    val lowRiskBg: Color,
    val lowRiskFg: Color,
    val lowRiskBorder: Color,
    val unknownRiskBg: Color,
    val unknownRiskFg: Color,
    val unknownRiskBorder: Color,
    val isDark: Boolean
)

val LightExtendedColors = LrExtendedColors(
    primaryBackground = LrLightPrimaryBackground,
    secondaryBackground = LrLightSecondaryBackground,
    elevatedSurface = LrLightSecondaryBackground,
    primaryText = LrLightPrimaryText,
    secondaryText = LrLightSecondaryText,
    mutedText = LrLightMutedText,
    border = LrLightBorder,
    primaryButton = LrLightPrimaryButton,
    primaryButtonText = LrLightPrimaryButtonText,
    highRiskBg = Color(0xFFFDECEC),
    highRiskFg = Color(0xFF9E1C1C),
    highRiskBorder = Color(0xFFC62828),
    potentialRiskBg = Color(0xFFFFF4E5),
    potentialRiskFg = Color(0xFF8C4A00),
    potentialRiskBorder = Color(0xFFE65100),
    lowRiskBg = Color(0xFFEAF7ED),
    lowRiskFg = Color(0xFF145A28),
    lowRiskBorder = Color(0xFF2E7D32),
    unknownRiskBg = Color(0xFFF2F2F2),
    unknownRiskFg = Color(0xFF424242),
    unknownRiskBorder = Color(0xFF757575),
    isDark = false
)

val DarkExtendedColors = LrExtendedColors(
    primaryBackground = LrDarkPrimaryBackground,
    secondaryBackground = LrDarkSecondaryBackground,
    elevatedSurface = LrDarkElevatedSurface,
    primaryText = LrDarkPrimaryText,
    secondaryText = LrDarkSecondaryText,
    mutedText = LrDarkMutedText,
    border = LrDarkBorder,
    primaryButton = LrDarkPrimaryButton,
    primaryButtonText = LrDarkPrimaryButtonText,
    highRiskBg = Color(0xFF331414),
    highRiskFg = Color(0xFFFFB4AB),
    highRiskBorder = Color(0xFFFF6B6B),
    potentialRiskBg = Color(0xFF33220D),
    potentialRiskFg = Color(0xFFFFCC80),
    potentialRiskBorder = Color(0xFFFFA726),
    lowRiskBg = Color(0xFF122B18),
    lowRiskFg = Color(0xFFA5D6A7),
    lowRiskBorder = Color(0xFF66BB6A),
    unknownRiskBg = Color(0xFF1E1E1E),
    unknownRiskFg = Color(0xFFD4D4D4),
    unknownRiskBorder = Color(0xFF737373),
    isDark = true
)

val LocalLrColors = staticCompositionLocalOf { LightExtendedColors }
