package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

private val LrLightColorScheme = lightColorScheme(
    primary = LrLightPrimaryButton,
    onPrimary = LrLightPrimaryButtonText,
    primaryContainer = LrLightSecondaryBackground,
    onPrimaryContainer = LrLightPrimaryText,
    secondary = LrLightSecondaryText,
    onSecondary = LrLightPrimaryBackground,
    secondaryContainer = LrLightSecondaryBackground,
    onSecondaryContainer = LrLightPrimaryText,
    tertiary = LrLightMutedText,
    onTertiary = LrLightPrimaryBackground,
    background = LrLightPrimaryBackground,
    onBackground = LrLightPrimaryText,
    surface = LrLightPrimaryBackground,
    onSurface = LrLightPrimaryText,
    surfaceVariant = LrLightSecondaryBackground,
    onSurfaceVariant = LrLightSecondaryText,
    surfaceContainerLowest = LrLightPrimaryBackground,
    surfaceContainerLow = LrLightSecondaryBackground,
    surfaceContainer = LrLightSecondaryBackground,
    surfaceContainerHigh = LrLightSecondaryBackground,
    surfaceContainerHighest = LrLightBorder,
    outline = LrLightBorder,
    outlineVariant = LrLightBorder,
    error = LrLightPrimaryText,
    onError = LrLightPrimaryBackground,
    errorContainer = LrLightSecondaryBackground,
    onErrorContainer = LrLightPrimaryText
)

private val LrDarkColorScheme = darkColorScheme(
    primary = LrDarkPrimaryButton,
    onPrimary = LrDarkPrimaryButtonText,
    primaryContainer = LrDarkElevatedSurface,
    onPrimaryContainer = LrDarkPrimaryText,
    secondary = LrDarkSecondaryText,
    onSecondary = LrDarkPrimaryBackground,
    secondaryContainer = LrDarkSecondaryBackground,
    onSecondaryContainer = LrDarkPrimaryText,
    tertiary = LrDarkMutedText,
    onTertiary = LrDarkPrimaryBackground,
    background = LrDarkPrimaryBackground,
    onBackground = LrDarkPrimaryText,
    surface = LrDarkPrimaryBackground,
    onSurface = LrDarkPrimaryText,
    surfaceVariant = LrDarkSecondaryBackground,
    onSurfaceVariant = LrDarkSecondaryText,
    surfaceContainerLowest = LrDarkPrimaryBackground,
    surfaceContainerLow = LrDarkSecondaryBackground,
    surfaceContainer = LrDarkElevatedSurface,
    surfaceContainerHigh = LrDarkElevatedSurface,
    surfaceContainerHighest = LrDarkBorder,
    outline = LrDarkBorder,
    outlineVariant = LrDarkBorder,
    error = LrDarkPrimaryText,
    onError = LrDarkPrimaryBackground,
    errorContainer = LrDarkElevatedSurface,
    onErrorContainer = LrDarkPrimaryText
)

val LrShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(12.dp)
)

@Composable
fun LrTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (isDark) LrDarkColorScheme else LrLightColorScheme
    val extendedColors = if (isDark) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalLrColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = LrTypography,
            shapes = LrShapes,
            content = content
        )
    }
}
