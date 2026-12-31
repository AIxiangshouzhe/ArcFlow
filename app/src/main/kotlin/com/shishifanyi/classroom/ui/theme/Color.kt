package com.shishifanyi.classroom.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// ============================================================================
// Minimalist Gemini / ChatGPT / WebUI Exact Palette Tokens
// ============================================================================

// Dark Theme (Default — #131314 Gemini Canvas)
val DarkBg = Color(0xFF131314)
val DarkSidebarBg = Color(0xFF18181A)
val DarkSurface = Color(0xFF1E1F22)
val DarkSurfaceElevated = Color(0xFF26272B)
val DarkSurfaceSubtle = Color(0xFF19191B)
val DarkSurfaceHover = Color(0x0FFFFFFF)
val DarkSurfaceActive = Color(0x18FFFFFF)
val DarkBorder = Color(0x14FFFFFF)
val DarkBorderStrong = Color(0x24FFFFFF)
val DarkText = Color(0xFFECECEC)
val DarkTextSecondary = Color(0xFFA1A1AA)
val DarkTextMuted = Color(0xFF71717A)
val DarkCtaBg = Color(0xFFF4F4F5)
val DarkCtaText = Color(0xFF0F0F11)
val DarkAccent = Color(0xFF60A5FA)
val DarkAccentSoft = Color(0x2160A5FA)
val DarkLive = Color(0xFF22C55E)
val DarkLiveSoft = Color(0x2422C55E)
val DarkWarn = Color(0xFFEAB308)
val DarkWarnSoft = Color(0x21EAB308)
val DarkDanger = Color(0xFFF87171)
val DarkDangerSoft = Color(0x21F87171)

// Light Theme (#FFFFFF Porcelain Minimalist Canvas)
val LightBg = Color(0xFFFFFFFF)
val LightSidebarBg = Color(0xFFF8F8FA)
val LightSurface = Color(0xFFF4F4F6)
val LightSurfaceElevated = Color(0xFFFFFFFF)
val LightSurfaceSubtle = Color(0x08000000)
val LightSurfaceHover = Color(0x0B000000)
val LightSurfaceActive = Color(0x14000000)
val LightBorder = Color(0x14000000)
val LightBorderStrong = Color(0x24000000)
val LightText = Color(0xFF171717)
val LightTextSecondary = Color(0xFF52525B)
val LightTextMuted = Color(0xFF8E8E93)
val LightCtaBg = Color(0xFF171717)
val LightCtaText = Color(0xFFFFFFFF)
val LightAccent = Color(0xFF2563EB)
val LightAccentSoft = Color(0x172563EB)
val LightLive = Color(0xFF16A34A)
val LightLiveSoft = Color(0x1C16A34A)
val LightWarn = Color(0xFFCA8A04)
val LightWarnSoft = Color(0x1CCA8A04)
val LightDanger = Color(0xFFDC2626)
val LightDangerSoft = Color(0x1ADC2626)

@Immutable
data class ArcFlowColorPalette(
    val isDark: Boolean,
    val bg: Color,
    val sidebarBg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceSubtle: Color,
    val surfaceHover: Color,
    val surfaceActive: Color,
    val border: Color,
    val borderStrong: Color,
    val text: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val ctaBg: Color,
    val ctaText: Color,
    val accent: Color,
    val accentSoft: Color,
    val live: Color,
    val liveSoft: Color,
    val warn: Color,
    val warnSoft: Color,
    val danger: Color,
    val dangerSoft: Color
)

val ArcFlowDarkPalette = ArcFlowColorPalette(
    isDark = true,
    bg = DarkBg,
    sidebarBg = DarkSidebarBg,
    surface = DarkSurface,
    surfaceElevated = DarkSurfaceElevated,
    surfaceSubtle = DarkSurfaceSubtle,
    surfaceHover = DarkSurfaceHover,
    surfaceActive = DarkSurfaceActive,
    border = DarkBorder,
    borderStrong = DarkBorderStrong,
    text = DarkText,
    textSecondary = DarkTextSecondary,
    textMuted = DarkTextMuted,
    ctaBg = DarkCtaBg,
    ctaText = DarkCtaText,
    accent = DarkAccent,
    accentSoft = DarkAccentSoft,
    live = DarkLive,
    liveSoft = DarkLiveSoft,
    warn = DarkWarn,
    warnSoft = DarkWarnSoft,
    danger = DarkDanger,
    dangerSoft = DarkDangerSoft
)

val ArcFlowLightPalette = ArcFlowColorPalette(
    isDark = false,
    bg = LightBg,
    sidebarBg = LightSidebarBg,
    surface = LightSurface,
    surfaceElevated = LightSurfaceElevated,
    surfaceSubtle = LightSurfaceSubtle,
    surfaceHover = LightSurfaceHover,
    surfaceActive = LightSurfaceActive,
    border = LightBorder,
    borderStrong = LightBorderStrong,
    text = LightText,
    textSecondary = LightTextSecondary,
    textMuted = LightTextMuted,
    ctaBg = LightCtaBg,
    ctaText = LightCtaText,
    accent = LightAccent,
    accentSoft = LightAccentSoft,
    live = LightLive,
    liveSoft = LightLiveSoft,
    warn = LightWarn,
    warnSoft = LightWarnSoft,
    danger = LightDanger,
    dangerSoft = LightDangerSoft
)
