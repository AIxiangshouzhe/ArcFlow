package com.shishifanyi.classroom.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

val LocalArcFlowColors = staticCompositionLocalOf { ArcFlowDarkPalette }

object ArcFlowTheme {
    val colors: ArcFlowColorPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalArcFlowColors.current
}

private val MinimalDarkColorScheme = darkColorScheme(
    primary = DarkCtaBg,
    onPrimary = DarkCtaText,
    primaryContainer = DarkSurfaceElevated,
    onPrimaryContainer = DarkText,
    secondary = DarkAccent,
    onSecondary = DarkCtaText,
    secondaryContainer = DarkAccentSoft,
    onSecondaryContainer = DarkAccent,
    tertiary = DarkWarn,
    onTertiary = DarkCtaText,
    background = DarkBg,
    onBackground = DarkText,
    surface = DarkSurface,
    onSurface = DarkText,
    surfaceVariant = DarkSurfaceElevated,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = DarkBg,
    surfaceContainerLow = DarkSidebarBg,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurfaceElevated,
    surfaceContainerHighest = DarkSurfaceElevated,
    outline = DarkBorderStrong,
    outlineVariant = DarkBorder,
    error = DarkDanger,
    onError = DarkCtaText
)

private val MinimalLightColorScheme = lightColorScheme(
    primary = LightCtaBg,
    onPrimary = LightCtaText,
    primaryContainer = LightSurface,
    onPrimaryContainer = LightText,
    secondary = LightAccent,
    onSecondary = LightCtaText,
    secondaryContainer = LightAccentSoft,
    onSecondaryContainer = LightAccent,
    tertiary = LightWarn,
    onTertiary = LightCtaText,
    background = LightBg,
    onBackground = LightText,
    surface = LightSurfaceElevated,
    onSurface = LightText,
    surfaceVariant = LightSurface,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightBg,
    surfaceContainerLow = LightSidebarBg,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurfaceElevated,
    surfaceContainerHighest = LightSurfaceElevated,
    outline = LightBorderStrong,
    outlineVariant = LightBorder,
    error = LightDanger,
    onError = LightCtaText
)

@Composable
fun VoltCaptionTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) ArcFlowDarkPalette else ArcFlowLightPalette
    val colorScheme = if (darkTheme) MinimalDarkColorScheme else MinimalLightColorScheme
    CompositionLocalProvider(LocalArcFlowColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
