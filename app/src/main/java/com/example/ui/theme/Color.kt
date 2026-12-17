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
    isDark = true
)

val LocalLrColors = staticCompositionLocalOf { LightExtendedColors }
